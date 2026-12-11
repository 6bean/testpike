# -*- coding: utf-8 -*-
"""In-stack mock door contracts (field report: nginx-fronted deploy showed a dead card).

The workbench URL card renders {mock.public-base-url}{mock.traffic.base-path}/
{spaceKey}. Single-host installs must not need the host-published traffic port
(often firewalled): the web container's nginx carries a /mocks/ door to the
in-network mock instance, and the installer reports the card reachability
instead of leaving a dead link on screen. These contracts pin:

1. nginx template: the door exists, rides a request-time variable (a stopped
   mock container answers 502 at that door, never kills web boot), proxies the
   URI unchanged with the standard forwarding headers, and carries no
   error_page / retry tuning that would soften injected faults;
2. compose tp-web: every template input is provided (official nginx entrypoint
   substitutes only DEFINED environment variables — an unset input is a
   silently broken door);
3. .env.example: the optional overrides are documented;
4. prefix alignment: the shipped door prefix equals the factory
   mock.traffic.base-path seed, and MockServingAddressDefaults keeps the
   factory public-base literal (the operator-customized pass-through rule);
5. mock_door ledger classification is bidirectional (selftest embedded).
"""
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
TEMPLATE = REPO / "deploy" / "docker" / "nginx.conf.template"
COMPOSE = REPO / "docker-compose.yml"
ENV_EXAMPLE = REPO / ".env.example"
SCHEMA_INIT = REPO / "db" / "schema-init.sql"


def _tp_web_block():
    text = COMPOSE.read_text(encoding="utf-8")
    start = text.index("  tp-web:")
    end = text.index("\n  # ----", start) if "\n  # ----" in text[start:] else len(text)
    return text[start:end]


def test_web_nginx_carries_the_mock_door():
    t = TEMPLATE.read_text(encoding="utf-8")
    assert "set $tp_mock_upstream \"${TP_MOCK_UPSTREAM}:${TP_MOCK_PORT}\";" in t, \
        "mock door must resolve through a request-time variable (boot-safe when mock is stopped)"
    assert "resolver 127.0.0.11" in t, "variable proxy_pass needs the compose embedded DNS resolver"
    assert "location ${TP_MOCK_BASE_PATH}/ {" in t and "proxy_pass http://$tp_mock_upstream;" in t, \
        "door location must ride the install input and pass the URI unchanged (no URI suffix)"


def test_mock_door_transparent_semantics():
    t = TEMPLATE.read_text(encoding="utf-8")
    block = t[t.index("location ${TP_MOCK_BASE_PATH}/"): t.index("SPA deep links")]
    assert "error_page" not in block and "proxy_next_upstream" not in block, \
        "injected 5xx and aborted connections must reach the caller exactly as produced"
    for header in ("Host $host", "X-Real-IP $remote_addr",
                   "X-Forwarded-For $proxy_add_x_forwarded_for",
                   "X-Forwarded-Proto $scheme"):
        assert header in block, "forwarding header set drifted from the example shape: %s" % header


def test_compose_web_supplies_every_template_input():
    block = _tp_web_block()
    for key in ("TP_ADMIN_UPSTREAM", "TP_API_UPSTREAM", "TP_ADMIN_PORT", "TP_API_PORT",
                "TP_NGINX_MAX_BODY_SIZE", "TP_MOCK_UPSTREAM", "TP_MOCK_PORT", "TP_MOCK_BASE_PATH"):
        assert key in block, "tp-web environment lost template input %s (undefined = door silently breaks)" % key
    assert 'TP_MOCK_UPSTREAM: "${TP_MOCK_UPSTREAM:-tp-mock-server}"' in block, \
        "factory upstream must be the compose service alias (stable under container-name prefixes)"


def test_env_example_documents_the_door_inputs():
    e = ENV_EXAMPLE.read_text(encoding="utf-8")
    assert "#TP_MOCK_UPSTREAM=" in e and "#TP_MOCK_BASE_PATH=" in e, \
        "optional overrides must be listed in .env.example (R48: shipped defaults + visible keys)"


def test_door_prefix_matches_seeded_base_path():
    s = SCHEMA_INIT.read_text(encoding="utf-8", errors="replace")
    assert "('mock.traffic.base-path', '/mocks'" in s, \
        "the shipped door prefix must equal the factory mock.traffic.base-path seed"


def test_ledger_classification_is_bidirectional():
    import sys
    sys.path.insert(0, str(REPO / "installkit"))
    import mock_door
    assert mock_door._selftest() == 0, "mock_door ledger selftest must pass (both directions)"


def test_dev_server_mirrors_the_entry_door_set():
    """The dev/preview server is the entry a developer actually browses.

    Field report: a same-origin mock URL (the port-less shape the web entry
    serves) answered 404 from the dev server while the traffic plane was
    healthy — the proxy map carried only /api and /open, so /mocks fell through
    to the SPA history fallback (HTML) or a bare 404 (JSON client). A door added
    to the production entry must exist here too, otherwise the address shown on
    the mock pages is a dead link in every dev session.
    """
    v = (REPO / "frontend" / "vite.config.ts").read_text(encoding="utf-8")
    map_block = v[v.index("const proxyMap = {"): v.index("export default defineConfig")]
    for door in ("'/api'", "'/open'", "'/mocks'"):
        assert door in map_block, \
            "dev/preview proxy map lost the %s door (production entry still forwards it)" % door
    assert "MOCK_SERVER_TRAFFIC_PORT" in map_block, \
        "the mock door must target the install-time traffic port, never a literal (R48)"


def test_upgrade_converges_the_factory_card_like_the_first_install():
    """Both delivery channels must converge the untouched factory card.

    The first install converges it; an upgrade that ships the web entry door
    must not leave the card advertising the firewalled traffic port (the same
    dead link, just one release later). Only a row still holding the factory
    default is ever moved — that guard lives in write_card_address.
    """
    t = (REPO / "installkit" / "upgrade_recipe.py").read_text(encoding="utf-8")
    call = t[t.index("mock_door.cmd_check("): t.index("mock_door.cmd_check(") + 400]
    assert "converge=True" in call, \
        "upgrade ledger must converge the factory card, not only report it"


def test_card_write_prefers_the_core_config_door():
    """A SQL write leaves core's value cache stale; the door is the only writer
    that refreshes it. Pin the ordering so a refactor cannot silently swap it."""
    t = (REPO / "installkit" / "mock_door.py").read_text(encoding="utf-8")
    body = t[t.index("def write_card_address("):]
    body = body[:body.index("\ndef ")]
    assert body.index("api(value)") < body.index("psql"), \
        "the cache-aware door must be tried before the direct SQL fallback"
    assert "core keeps serving its cached value until it restarts" in body, \
        "the SQL fallback must say out loud that the served value lags"


def test_plane_fail_closed_answer_counts_as_a_working_door():
    """A 503 carrying the traffic plane's own envelope is a REAL answer.

    Field report: after an upgrade the ledger said the web door was not
    serving the mock prefix (503) and refused to converge the card, while the
    door was in fact forwarding perfectly — the plane answers every unpinned
    handle with its fail-closed envelope. The probe must tell a plane answer
    apart from a proxy-generated 5xx, otherwise every fresh install keeps a
    loopback card pointing at a firewalled port.
    """
    import http.server
    import sys
    import threading

    sys.path.insert(0, str(REPO / "installkit"))
    import mock_door

    class _Plane(http.server.BaseHTTPRequestHandler):
        def do_GET(self):  # noqa: N802 - http.server protocol
            body = b'{"mocked":false,"reason_code":"mock.space_snapshot_pending"}'
            self.send_response(503)
            self.send_header("Content-Type", "application/json")
            self.send_header("X-TP-Mock-Space", "probe")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)

        def log_message(self, *args):
            return

    class _ProxyError(http.server.BaseHTTPRequestHandler):
        def do_GET(self):  # noqa: N802 - http.server protocol
            self.send_error(503)

        def log_message(self, *args):
            return

    servers = []
    try:
        for handler, want in ((_Plane, mock_door.PLANE_CLOSED), (_ProxyError, "503")):
            srv = http.server.HTTPServer(("127.0.0.1", 0), handler)
            servers.append(srv)
            threading.Thread(target=srv.serve_forever, daemon=True).start()
            got = mock_door._http_code("http://127.0.0.1:%d/mocks/probe" % srv.server_port)
            assert got == want, "%s classified as %s, want %s" % (handler.__name__, got, want)
    finally:
        for srv in servers:
            srv.shutdown()

    # and the envelope detector refuses the proxy shape on its own
    assert mock_door._is_plane_envelope('{"reason_code":"x"}', {}) is True
    assert mock_door._is_plane_envelope("<html>503</html>", {}) is False
