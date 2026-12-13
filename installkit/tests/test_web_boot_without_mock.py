# -*- coding: utf-8 -*-
"""Web entry boot-safety when the mock door is absent (public bug report).

Reported symptom: stopping the mock service (or never installing it) restart-
looped the web container — nginx refused to boot, so every console page went
down, not just the mock route. Two distinct causes sit under that one symptom:

1. The mock door itself is boot-safe: the template resolves it through
   ``set`` + a request-time variable, so an absent mock answers 502 at that
   door only (shape pinned in test_mock_door_contract.py).
2. The REQUIRED doors (admin, api) are static proxy_pass names, which nginx
   resolves at config load. When their factory values were container names,
   any stack with a custom TP_CONTAINER_PREFIX crash-looped the whole entry —
   fixed by shipping the compose service aliases as factory defaults.

These contracts pin both sides so a refactor cannot silently reintroduce the
coupling:

1. static: tp-web factory upstream values must be the prefix-independent
   service aliases, never container-name literals;
2. functional (acceptance window, needs a docker daemon): boot the shipped
   template on a network where only admin/api exist and the mock name is
   absent — nginx must stay up, ``/`` must answer 200 and ``/mocks/x`` must
   answer 502, with no [emerg] line;
3. detection power (the same window, negative control): a statically named
   upstream that does not resolve MUST take the boot down — this proves the
   probe above would actually see the reported failure mode instead of
   passing vacuously.
"""
import re
import subprocess
import time
import uuid
from pathlib import Path

import pytest

REPO = Path(__file__).resolve().parents[2]
TEMPLATE = REPO / "deploy" / "docker" / "nginx.conf.template"
COMPOSE = REPO / "docker-compose.yml"
DOCKERFILE = REPO / "deploy" / "docker" / "Dockerfile.frontend"


def _tp_web_env_defaults():
    """(service default, is-knob) per template input, parsed from compose."""
    text = COMPOSE.read_text(encoding="utf-8")
    start = text.index("  tp-web:")
    stop = text.find("\n  # ----", start)
    block = text[start:stop if stop != -1 else len(text)]
    out = {}
    for key, value in re.findall(r'^\s+(TP_[A-Z_]+):\s*"([^"]+)"', block, re.M):
        knob = re.fullmatch(r"\$\{([A-Z_]+):-(.+)\}", value)
        out[key] = (knob.group(2) if knob else value, bool(knob))
    return out


def test_tp_web_factory_upstreams_are_service_aliases():
    env = _tp_web_env_defaults()
    for key in ("TP_ADMIN_UPSTREAM", "TP_API_UPSTREAM", "TP_MOCK_UPSTREAM"):
        default, is_knob = env[key]
        assert is_knob, "%s lost its install-time override shape" % key
        assert not default.endswith(("-admin", "-api")) or default.startswith("tp-"), \
            "%s must default to the compose service alias (prefix independent), " \
            "never the prefixed container name: %s" % (key, default)
    assert env["TP_ADMIN_UPSTREAM"][0] == "tp-admin"
    assert env["TP_API_UPSTREAM"][0] == "tp-api"
    assert env["TP_MOCK_UPSTREAM"][0] == "tp-mock-server"


def _web_runtime_image():
    text = DOCKERFILE.read_text(encoding="utf-8")
    found = re.search(r"^FROM (\S*nginx\S*) AS runtime", text, re.M)
    assert found, "Dockerfile.frontend no longer has an nginx runtime stage"
    return found.group(1)


def _docker(*args, check=False):
    proc = subprocess.run(["docker"] + list(args), capture_output=True, text=True, timeout=120)
    if check and proc.returncode != 0:
        raise RuntimeError("docker %s failed: %s" % (args[0], proc.stderr.strip()))
    return proc


def _state(name):
    return _docker("inspect", "-f", "{{.State.Status}} {{.RestartCount}}", name,
                   check=True).stdout.strip()


def _ip(name):
    out = _docker("inspect", "-f", "{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}",
                  name, check=True).stdout.strip()
    assert out, "no address on probe network for %s" % name
    return out


def _http(url, timeout=10):
    import urllib.error
    import urllib.request
    try:
        with urllib.request.urlopen(url, timeout=timeout) as resp:
            return resp.status
    except urllib.error.HTTPError as exc:
        return exc.code
    except Exception:
        return 0  # connection refused / timeout — the door does not answer at all


def _boot_probe(monkey_names, network, web_env_overrides):
    """Start nginx on the shipped template over an isolated network; return
    (state, root_code, mock_code, logs). Stub admin/api names exist; the mock
    upstream name exists only if the caller kept the default alias target."""
    tag = uuid.uuid4().hex[:8]
    names = {role: "ikboot-%s-%s" % (role, tag)
             for role in ("admin", "api", "web")}
    monkey_names.extend(names.values())
    stub_alias = _tp_web_env_defaults()
    aliases = {"admin": stub_alias["TP_ADMIN_UPSTREAM"][0],
               "api": stub_alias["TP_API_UPSTREAM"][0]}
    for role in ("admin", "api"):
        _docker("run", "-d", "--name", names[role], "--network", network,
                "--network-alias", aliases[role], _web_runtime_image(),
                check=True)
    web_args = ["docker", "run", "-d", "--name", names["web"], "--network", network]
    for key, value in web_env_overrides.items():
        web_args += ["-e", "%s=%s" % (key, value)]
    web_args += ["-v", "%s:/etc/nginx/templates/default.conf.template:ro" % TEMPLATE,
                 _web_runtime_image()]
    _docker(*web_args[1:], check=True)

    root_code = mock_code = 0
    deadline = time.time() + 20
    while time.time() < deadline:
        state = _state(names["web"]).split()[0]
        if state == "running":
            ip = _ip(names["web"])
            root_code = _http("http://%s/" % ip)
            mock_code = _http("http://%s%s/probe" % (ip, web_env_overrides["TP_MOCK_BASE_PATH"]))
            if root_code:
                break
        elif state != "created":
            break  # exited / restarting — the boot itself failed
        time.sleep(1)
    logs = _docker("logs", names["web"]).stdout + _docker("logs", names["web"]).stderr
    return _state(names["web"]), root_code, mock_code, logs


@pytest.fixture
def _ik_network():
    name = "ikboot-net-%s" % uuid.uuid4().hex[:8]
    _docker("network", "create", name, check=True)
    spawned = [name]
    yield spawned
    for n in spawned:
        _docker("rm", "-f", n)  # container-or-network by name; owner scope only
    _docker("network", "rm", name)


@pytest.mark.acceptance
def test_web_boots_and_serves_with_the_mock_door_absent(_ik_network):
    env = _tp_web_env_defaults()
    web_env = {k: v[0] for k, v in env.items()}
    state, root_code, mock_code, logs = _boot_probe(_ik_network, _ik_network[0], web_env)
    assert state.split()[0] == "running" and int(state.split()[1]) == 0, \
        "web did not stay up with the mock absent: %s" % state
    assert "[emerg]" not in logs, "nginx reported a fatal config error: %s" % logs[-500:]
    assert root_code == 200, "console door / answered %s, want 200" % root_code
    assert mock_code == 502, \
        "mock door with no target must answer 502 at that door, got %s" % mock_code


@pytest.mark.acceptance
def test_absent_static_upstream_still_crashes_the_boot_by_design(_ik_network):
    """Negative control: the mock door stays lazy while admin/api are static,
    so a missing REQUIRED door must still fail config load. If this test ever
    passes with the web container running, the boot probe above is vacuous."""
    env = _tp_web_env_defaults()
    web_env = {k: v[0] for k, v in env.items()}
    web_env["TP_ADMIN_UPSTREAM"] = "ik-ghost-admin-" + uuid.uuid4().hex[:6]
    state, root_code, _mock_code, logs = _boot_probe(_ik_network, _ik_network[0], web_env)
    assert state.split()[0] != "running" or root_code == 0, \
        "a statically named missing admin door must take the boot down, got %s / %s" % (state, root_code)
    assert "host not found in upstream" in logs, \
        "expected the reported [emerg] host-not-found signature, got: %s" % logs[-500:]
