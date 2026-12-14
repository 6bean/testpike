"""Contracts for the containerized delivery surface (T293a images + compose profiles).

Why these tests exist: the open-source delivery promise is "docker compose up"
brings the whole product stack, and the main dev stack (middleware services in
docker-compose.yml) must keep working untouched. Each assertion below pins one
delivery-critical property that a later refactor could silently break:
  - backend images build from JDK 21 with layered extraction (fast, cacheable),
  - no credentials or .env ever bake into an image,
  - the frontend image serves the SPA and reverse-proxies /api and /open,
  - compose declares the app tier under an opt-in profile so existing
    `docker compose up -d` behavior (middleware only) does not change,
  - every host-facing port/credential is an env key with a shipped default.
"""

import re
from pathlib import Path

import yaml

REPO = Path(__file__).resolve().parents[2]
DOCKERFILE_BACKEND = REPO / "deploy" / "docker" / "Dockerfile.backend"
DOCKERFILE_EXECUTOR = REPO / "deploy" / "docker" / "Dockerfile.executor"
DOCKERFILE_FRONTEND = REPO / "deploy" / "docker" / "Dockerfile.frontend"
NGINX_TEMPLATE = REPO / "deploy" / "docker" / "nginx.conf.template"
DOCKER_IGNORE = REPO / ".dockerignore"
COMPOSE = REPO / "docker-compose.yml"

APP_SERVICES = ["tp-core", "tp-admin", "tp-api", "tp-ai-service", "tp-web"]
MIDDLEWARE_UNTOUCHED = [
    "postgres", "redis", "rabbitmq", "seaweedfs", "seaweedfs-dbinit",
    "seaweedfs-ui-auth",
]


def _compose() -> dict:
    return yaml.safe_load(COMPOSE.read_text(encoding="utf-8"))


def test_backend_dockerfile_exists_and_is_layered():
    assert DOCKERFILE_BACKEND.is_file(), "backend image recipe is missing"
    text = DOCKERFILE_BACKEND.read_text(encoding="utf-8")
    assert re.search(r"^ARG SERVICE", text, re.M), (
        "one recipe parameterized over the four backend modules (single source, "
        "per the no-duplicated-logic rule)")
    for module in ["core", "admin", "api", "ai-service"]:
        assert module in text, f"module {module} must be a selectable build arg"
    assert "eclipse-temurin:21" in text, "builder must run on JDK 21"
    assert text.count("FROM ") >= 2, "multi-stage build is required"
    # Amended 2026-11-21 (MP5 boot finding, shipped in the fat-jar switch): the
    # extract --layers shape produced a thin jar with a broken Class-Path chain
    # in the container, so the runtime contract is now the self-contained boot
    # jar staged under a stable name and launched with java -jar.
    assert "/staged/app.jar" in text and "exec java $JAVA_OPTS -jar /app/app.jar" in text, (
        "self-contained boot jar launch (no extraction: thin-jar Class-Path drift)")
    assert re.search(r"^USER ", text, re.M), "runtime must drop to a non-root user"


def test_backend_dockerfile_exposes_only_the_service_port():
    # One recipe builds five services, so a shared EXPOSE line reported every
    # service port in every image metadata (docker inspect showed six open
    # ports on a container that listens on one). The exposed port is now a
    # build argument supplied per service from compose; compose port mappings
    # and healthchecks address their ports explicitly and never relied on it.
    text = DOCKERFILE_BACKEND.read_text(encoding="utf-8")
    runtime = text.split("FROM eclipse-temurin", 1)[-1]
    assert re.search(r"^ARG SERVICE_PORT$", runtime, re.M), (
        "the runtime stage must declare SERVICE_PORT so EXPOSE can use it")
    assert re.search(r"^EXPOSE \$\{SERVICE_PORT\}$", runtime, re.M), (
        "EXPOSE must publish only the port of the service being built")
    assert "EXPOSE 8081 8082" not in text, (
        "the shared multi-port EXPOSE line must not come back")
    services = _compose()["services"]
    expected = {
        "tp-core": ("core", "8083"),
        "tp-admin": ("admin", "8081"),
        "tp-api": ("api", "8082"),
        "tp-ai-service": ("ai-service", "8084"),
        "tp-mock-server": ("mock-server", "18085"),
    }
    for name, (service, port) in expected.items():
        args = (services[name].get("build") or {}).get("args") or {}
        assert args.get("SERVICE") == service, f"{name}: SERVICE build arg drifted"
        assert str(args.get("SERVICE_PORT")) == port, (
            f"{name}: SERVICE_PORT must be {port} (the in-container port "
            "compose publishes and healthchecks for this service)")


def test_backend_dockerfile_bakes_no_secrets():
    text = DOCKERFILE_BACKEND.read_text(encoding="utf-8")
    assert not re.search(r"^COPY .*\.env", text, re.M), (
        "the install-time .env carries credentials and must never be copied")
    assert "ENV DB_PASSWORD" not in text and "ENV DB_URL" not in text, (
        "credentials reach the container only through compose environment keys")


def test_dockerignore_excludes_credentials_and_build_leftovers():
    assert DOCKER_IGNORE.is_file(), ".dockerignore is missing"
    lines = {
        ln.strip() for ln in DOCKER_IGNORE.read_text(encoding="utf-8").splitlines()
        if ln.strip() and not ln.strip().startswith("#")
    }
    for required in [".env", "**/.env", "node_modules", "**/target", ".git"]:
        assert required in lines, f".dockerignore must exclude {required}"


def test_frontend_dockerfile_builds_and_serves_via_nginx():
    assert DOCKERFILE_FRONTEND.is_file(), "frontend image recipe is missing"
    text = DOCKERFILE_FRONTEND.read_text(encoding="utf-8")
    assert "npm ci" in text, "clean install from the lockfile, not npm install"
    assert "vite build" in text or "npm run build" in text
    assert "nginx" in text, "runtime stage must be nginx (SPA + reverse proxy)"
    assert r"COPY .*\.env" not in text.replace("\\", "") or ".env" not in text


def test_nginx_template_proxies_api_and_open_homes():
    assert NGINX_TEMPLATE.is_file(), "nginx template is missing"
    text = NGINX_TEMPLATE.read_text(encoding="utf-8")
    assert re.search(r"location\s+/\w*api", text), "browser calls /api -> admin"
    assert re.search(r"location\s+/\w*open", text), "share doors ride /open -> api"
    assert "${TP_ADMIN_UPSTREAM}" in text and "${TP_API_UPSTREAM}" in text, (
        "upstream hosts come from env (nginx official image envsubst templates)")
    assert "try_files" in text, "SPA deep links must fall back to index.html"


def test_compose_app_tier_declared_under_opt_in_profile():
    data = _compose()
    services = data["services"]
    for name in APP_SERVICES:
        assert name in services, f"app service {name} missing from compose"
        svc = services[name]
        assert svc.get("profiles") == ["app"], (
            "the app tier must sit behind the `app` profile so the existing "
            "`docker compose up -d` middleware-only behavior is unchanged")
    for name in MIDDLEWARE_UNTOUCHED:
        assert name in services, f"middleware {name} was removed — main chain depends on it"
        assert "profiles" not in services[name], (
            "middleware stays unprofiled; default up must keep starting it")


def test_compose_app_tier_build_wiring_and_image_tags():
    services = _compose()["services"]
    for name in ["tp-core", "tp-admin", "tp-api", "tp-ai-service"]:
        build = services[name].get("build") or {}
        assert build.get("dockerfile", "").endswith("Dockerfile.backend")
        assert build.get("args", {}).get("SERVICE") in {"core", "admin", "api", "ai-service"}
        assert "image" in services[name], "every app service needs an image tag"
    web_build = services["tp-web"].get("build") or {}
    assert web_build.get("dockerfile", "").endswith("Dockerfile.frontend")


def test_compose_app_tier_points_at_in_network_middleware():
    services = _compose()["services"]
    for name in ["tp-core", "tp-admin", "tp-api", "tp-ai-service"]:
        env = services[name].get("environment") or {}
        if isinstance(env, list):
            env = dict(kv.split("=", 1) for kv in env)
        joined = "\n".join(f"{k}={v}" for k, v in env.items())
        assert "localhost" not in joined, (
            "inside the compose network, localhost is the container itself")
        assert "jdbc:postgresql://testpike-postgres" in joined \
            and "${TP_CONTAINER_PREFIX:-testpike}-redis" in joined, (
            "in-network container names are the only reachable hosts; redis "
            "resolves through the instance prefix, PG through the APP_DB_URL "
            "channel (nested defaults are unsupported in compose)")
        deps = (services[name].get("depends_on") or {}).keys()
        assert "postgres" in deps, "startup order must wait for healthy middleware"
    web_env = services["tp-web"].get("environment") or {}
    # The door resolves its backends by compose service alias, not by container
    # name: names carry TP_CONTAINER_PREFIX, so a second instance on the same
    # host would otherwise point at the first stack's admin/api.
    assert "${TP_ADMIN_UPSTREAM:-tp-admin}" in yaml.safe_dump(web_env)
    assert "${TP_API_UPSTREAM:-tp-api}" in yaml.safe_dump(web_env)


def test_compose_app_tier_ports_and_credentials_are_env_keys():
    services = _compose()["services"]
    dumped = yaml.safe_dump({n: services[n] for n in APP_SERVICES})
    assert re.search(r"\$\{TP_WEB_HOST_PORT:-", dumped), "web host port is an env key"
    assert re.search(r"\$\{APP_ADMIN_HOST_PORT:-", dumped)
    assert re.search(r"\$\{APP_API_HOST_PORT:-", dumped)
    assert re.search(r"\$\{APP_CORE_HOST_PORT:-", dumped)
    assert re.search(r"\$\{APP_AISERVICE_HOST_PORT:-", dumped)
    # app tier must not introduce a second literal password path
    for name in APP_SERVICES:
        env = services[name].get("environment") or {}
        if isinstance(env, list):
            env = dict(kv.split("=", 1) for kv in env)
        for key, val in env.items():
            if "PASSWORD" in key.upper():
                assert str(val).startswith("${") or str(val) == "", (
                    f"{name}.{key}: credentials must be env-indirected")
    # The storage gateway provisions its S3 credentials from the compose seed
    # source; the backend tier must consume the same keys or every backend
    # container refuses to start on the core storage door ("S3 credentials
    # missing"). The web tier is nginx static serving and opens no S3 client.
    # Shipped defaults live in the compose file only (single source, R48).
    for name in [n for n in APP_SERVICES if n != "tp-web"]:
        env = services[name].get("environment") or {}
        if isinstance(env, list):
            env = dict(kv.split("=", 1) for kv in env)
        for key in ("S3_ACCESS_KEY", "S3_SECRET_KEY", "S3_BUCKET"):
            val = str(env.get(key) or "")
            assert re.match(r"^\$\{[A-Z0-9_]+:-[^}]+\}$", val), (
                f"{name}.{key}: S3 wiring must be an env key with a shipped default")


def test_compose_app_tier_auth_secrets_are_passed_through():
    # L4 r2 live evidence: the app tier booted core (S3 fix proven) but admin
    # crash-looped because compose never forwarded the SSO secret. The auth
    # family below is read at startup by the backend tier; every one of them
    # must reach the containers as an env-indirected key. Shipped defaults
    # mirror .env.example (single source, R48); empty defaults are legal where
    # the install template ships the key empty (REDIS_PASSWORD). The LLM_*
    # family is optional by design (feature off = honest guidance, R32) and
    # intentionally not required here.
    services = _compose()["services"]
    required = ("SSO_JWT_SECRET", "STORAGE_URL_SIGN_SECRET",
                "REDIS_PASSWORD", "AUTH_MODE", "SSO_MODE")
    for name in [n for n in APP_SERVICES if n != "tp-web"]:
        env = services[name].get("environment") or {}
        if isinstance(env, list):
            env = dict(kv.split("=", 1) for kv in env)
        for key in required:
            val = str(env.get(key) or "")
            assert re.match(r"^\$\{[A-Z0-9_]+:-[^}]*\}$", val), (
                f"{name}.{key}: auth wiring must be an env-indirected key")


def test_compose_app_tier_admin_seed_credential_is_passed_through():
    # Clean-machine r46 evidence: a fresh database boots with an empty tp_user
    # and UserSeedInitializer creates the seed admin only when the env var
    # ADMIN_INIT_PASSWORD reaches the container. compose never forwarded the
    # key, so the first-boot admin account was absent and the demo proof hit
    # HTTP 401 on /api/v1/auth/login. The key ships empty (no credential in
    # the compose file, R1); the real value comes from the install .env.
    services = _compose()["services"]
    for name in [n for n in APP_SERVICES if n != "tp-web"]:
        env = services[name].get("environment") or {}
        if isinstance(env, list):
            env = dict(kv.split("=", 1) for kv in env)
        val = str(env.get("ADMIN_INIT_PASSWORD") or "")
        assert re.match(r"^\$\{ADMIN_INIT_PASSWORD:-[^}]*\}$", val), (
            f"{name}.ADMIN_INIT_PASSWORD: admin seed credential must be "
            "an env-indirected key with an empty shipped default")


def test_compose_app_tier_llm_seed_family_is_passed_through():
    # The startup seed for the default chat-model row
    # (LlmConfigGenerationSeedInitializer) reads these keys from the container
    # environment. Without this pass-through a docker-path install boots with
    # no LLM endpoint, the seed honestly skips, and the doc-extraction gate D5
    # stays red on a clean install. Defaults mirror the Java-side @Value
    # shipped defaults (single source, R48); the API key never bakes a secret.
    services = _compose()["services"]
    expected = {
        "LLM_PROVIDER": "${LLM_PROVIDER:-openai}",
        "LLM_BASE_URL": "${LLM_BASE_URL:-}",
        "LLM_API_KEY": "${LLM_API_KEY:-}",
        "LLM_MODEL": "${LLM_MODEL:-}",
        "LLM_TOKENIZER_FAMILY": "${LLM_TOKENIZER_FAMILY:-}",
    }
    for name in [n for n in APP_SERVICES if n != "tp-web"]:
        env = services[name].get("environment") or {}
        if isinstance(env, list):
            env = dict(kv.split("=", 1) for kv in env)
        for key, want in expected.items():
            assert env.get(key) == want, (
                f"{name}.{key}: LLM seed wiring must mirror the shipped default")


def test_env_template_exposes_tokenizer_family_key():
    # R48②: every key the backend reads at install time must appear in the
    # install template, or a new user cannot discover it. The tokenizer family
    # is optional (empty = derive from the model name), so it ships empty.
    text = (REPO / ".env.example").read_text(encoding="utf-8")
    assert re.search(r"^LLM_TOKENIZER_FAMILY=$", text, re.M), (
        ".env.example must expose LLM_TOKENIZER_FAMILY (empty = auto-derive)")


def test_executor_image_bakes_the_playwright_driver_runtime_library():
    # Field finding 2026-12-02 (executor host in the lab network): the playwright driver
    # node binary needs libatomic, which python:3.11-slim does not carry and
    # `playwright install-deps` does not pull (it only covers browser library
    # deps). Every freshly built container died at driver start with
    # "libatomic.so.1: cannot open shared object file" until the operator
    # patched the running container by hand. The image must ship the library so
    # a new install never hits that step and the self-test can repair instead of
    # only detecting.
    assert DOCKERFILE_EXECUTOR.is_file(), "executor image recipe is missing"
    text = DOCKERFILE_EXECUTOR.read_text(encoding="utf-8")
    compact = re.sub(r"\\\s*\n\s*", " ", text)  # join line continuations
    assert "apt-get install" in compact, (
        "the runtime stage must add the driver's system library via apt-get")
    assert "libatomic1" in compact, (
        "the playwright driver node dies without libatomic.so.1")
    assert "rm -rf /var/lib/apt/lists/*" in compact, (
        "apt lists must not bloat the runtime layer")
    assert re.search(r"^USER ", text, re.M), "runtime must stay non-root"


def test_executor_image_bakes_the_chromium_kernel_and_its_system_libraries():
    # Field finding 2026-12-03 : installing the browser
    # python package alone leaves the kernel unusable inside the image -- the
    # chromium build was never fetched, and once fetched it died with "error
    # while loading shared libraries: libglib-2.0.so.0" because the browser's
    # own library set was absent. The image therefore bakes BOTH at build time
    # (browser + --with-deps), so no runtime download or apt step is required.
    text = DOCKERFILE_EXECUTOR.read_text(encoding="utf-8")
    compact = re.sub(r"\\\s*\n\s*", " ", text)
    assert "playwright install --with-deps chromium" in compact, (
        "the runtime stage must bake chromium together with its system libraries")
    assert "PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers" in compact, (
        "browsers must live at a fixed path the non-root service user can read")
    assert "chmod -R a+rX /opt/pw-browsers" in compact, (
        "the non-root service user must be able to read and execute the browsers")
    user_at = text.index("USER ")
    install_at = text.index("playwright install --with-deps chromium")
    assert install_at < user_at, (
        "the browser install needs root; it must run before the USER switch")


def test_executor_requirements_pin_the_playwright_version():
    # A version range drifts to whatever the index serves: field evidence is the
    # client jumping 1.62.0 -> 1.65.3 on the same mirror while the cached
    # chromium build stayed at 1234, which reads as a "download failure". The
    # pin keeps the client's requested browser build stable and cacheable.
    text = (REPO / "executor" / "requirements.txt").read_text(encoding="utf-8")
    assert re.search(r"^playwright==\d+\.\d+\.\d+$", text, re.M), (
        "playwright must be pinned exactly, not a >= range")


def test_ocr_layer_ships_only_with_the_service_that_runs_it():
    """Document-image transcription shells out to a python worker.

    The jar alone can never OCR: the ai-service image must carry the worker, its
    interpreter and the RapidOCR runtime, while the other four backend services
    stay slim (the layer costs hundreds of megabytes and they never call it).
    """
    services = _compose()["services"]
    ai_args = (services["tp-ai-service"].get("build") or {}).get("args") or {}
    assert str(ai_args.get("WITH_OCR")) == "1", (
        "the ai-service image must build with the OCR layer (WITH_OCR=1)")
    env = services["tp-ai-service"].get("environment") or {}
    if isinstance(env, list):
        env = dict(kv.split("=", 1) for kv in env)
    assert env.get("TP_OCR_WORKER_PATH") == "/app/native/ocr/ocr_worker.py", (
        "the worker path inside the image must be the one the image ships")
    for name in ["tp-core", "tp-admin", "tp-api"]:
        args = (services[name].get("build") or {}).get("args") or {}
        assert "WITH_OCR" not in args, (
            f"{name} must not carry the OCR layer (it never transcribes images)")


def test_backend_dockerfile_wires_the_ocr_layer_behind_the_flag():
    text = DOCKERFILE_BACKEND.read_text(encoding="utf-8")
    assert "ARG WITH_OCR" in text, "the OCR layer must be a build flag, not always-on"
    assert "rapidocr_onnxruntime==" in text, (
        "the layer must pin the RapidOCR runtime the bundled worker imports")
    assert "native/ocr" in text, "the worker script must be copied into the image"


def test_published_ai_service_image_turns_the_ocr_layer_on():
    """A release image built without the flag would ship an OCR leg that cannot run."""
    text = (REPO / ".github" / "workflows" / "images-publish.yml").read_text(encoding="utf-8")
    ai_row = [line for line in text.splitlines() if "SERVICE=ai-service" in line]
    assert ai_row, "the publish matrix must build the ai-service image"
    assert any("WITH_OCR=1" in line for line in ai_row), (
        "the published ai-service image must be built with WITH_OCR=1")
