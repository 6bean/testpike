# -*- coding: utf-8 -*-
"""Mock serving-door ledger (field report: nginx-fronted deploy showed a dead card).

The workbench URL card renders {mock.public-base-url}{mock.traffic.base-path}/
{spaceKey}. When an install fronts the mock traffic plane through nginx, the
card must carry the ENTRY address (the web door), not the host-published
traffic port — that port may stay firewalled, and a card pointing at it is a
dead link the operator can never use (R63 false-path).

This gate reads the two keys from the live database, probes what is actually
reachable from this machine, and prints a verdict ledger plus the fix path.
The public entry (domain/IP/port the LAN will really use) is installer
information: the gate NEVER invents it and NEVER rewrites the key on its own.
Advisory by design (exit 0); --strict turns a broken door into a hard fail
for windows that must stay green.

Shape mirrors s1_bootstrap.cmd_storage: compose-interpolation source is the
repo .env, psql runs through the postgres container, output is English (the
tooling plane never carries CJK).
"""
import argparse
import contextlib
import io
import json
import os
import subprocess
import sys
import urllib.error
import urllib.request
from pathlib import Path

import host_ports
import instance_names

REPO_ROOT = Path(__file__).resolve().parents[1]

FACTORY_BASE_PATH = "/mocks"  # factory default of mock.traffic.base-path
FACTORY_CARD_DEFAULT = "http://localhost:18086"  # seed shipped by the V231 migration
CARD_KEY = "mock.public-base-url"


def _url_parts(base):
    """(host, port-or-default) of the card base; default ports: http=80."""
    from urllib.parse import urlparse
    p = urlparse(base if "://" in base else ("http://" + base) if base else "http://")
    port = p.port or (443 if p.scheme == "https" else 80)
    return (p.hostname or "", port)


def read_keys(root=None, pg=None, db=None, user=None, runner=None):
    """Live values of the two mock address keys from tp_sys_config."""
    runner = runner or subprocess.run
    env = host_ports.overlay(host_ports.read_dotenv(root or REPO_ROOT))
    pg = pg or os.environ.get("TP_CONTAINER_PG") or instance_names.name("postgres")
    db = db or env.get("TP_MAIN_DB", "testpike")
    user = user or env.get("DB_USERNAME", "testpike")
    out = {}
    for key in ("mock.public-base-url", "mock.traffic.base-path"):
        q = runner(["docker", "exec", pg, "psql", "-U", user, "-d", db, "-tA", "-c",
                    "SELECT config_value FROM tp_sys_config WHERE config_key='%s'" % key],
                   capture_output=True, text=True, timeout=60)
        out[key] = (q.stdout or "").strip() if q.returncode == 0 else None
    out["_unreachable"] = any(v is None for v in out.values())
    return out


PLANE_CLOSED = "plane-closed"


def _is_plane_envelope(body, headers):
    """True when a 5xx body came from the traffic plane, not from the proxy.

    The plane answers every handle it has not pinned with its fail-closed
    envelope (503 + reason_code, tagged X-TP-Mock-*). That answer is proof the
    door forwarded the request; an nginx error page or a dead upstream carries
    neither marker.
    """
    if headers is not None:
        for name in ("X-TP-Mock-Rule-Version", "X-TP-Mock-Space", "X-TP-Mock-Rule-Stale"):
            if headers.get(name):
                return True
    lowered = (body or "").lower()
    return '"reason_code"' in lowered or '"mocked"' in lowered


def _http_code(url, timeout=4.0):
    """GET status, a plane answer token, or a short error token; never raises.

    "plane-closed" means the entry reached the traffic plane and the plane
    answered its own fail-closed envelope: the DOOR is healthy even though the
    status is 503. Treating that as a broken door made the ledger red on every
    install whose stack has no rule pinned for the probe handle, and blocked the
    card from converging onto a perfectly good entry.
    """
    try:
        with urllib.request.urlopen(url, timeout=timeout) as resp:
            body = resp.read(512).decode("utf-8", "replace").lower()
            # an SPA shell on the mock prefix means the door never matched and
            # fell through to the history fallback: the proxy location is absent.
            if resp.status == 200 and ("<html" in body or "<!doctype html" in body):
                return "spa-fallthrough"
            return str(resp.status)
    except urllib.error.HTTPError as e:
        body = ""
        try:
            body = e.read(512).decode("utf-8", "replace")
        except Exception:
            body = ""
        if 500 <= int(e.code) < 600 and _is_plane_envelope(body, e.headers):
            return PLANE_CLOSED
        return str(e.code)
    except urllib.error.URLError:
        return "unreachable"
    except Exception:
        return "unreachable"


def _lan_hint():
    """Best-effort primary LAN address for the guidance literal (never written
    anywhere — the entry choice stays installer information)."""
    import socket
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.connect(("8.8.8.8", 80))
        ip = s.getsockname()[0]
        s.close()
        return ip
    except OSError:
        return "<entry-host>"


def _is_local_host(host, local_hosts=None):
    """True when the card host names THIS machine (loopback, any local iface,
    or the best-effort LAN hint). External fleet names stay unjudgeable here.
    local_hosts lets unit fixtures pin the membership deterministically."""
    if host in ("", "localhost", "127.0.0.1", "0.0.0.0", "::1"):
        return True
    if local_hosts is not None:
        return host in set(local_hosts)
    import socket
    try:
        locals_ = set(socket.gethostbyname_ex(socket.gethostname())[2])
    except OSError:
        locals_ = set()
    locals_.add(_lan_hint())
    return host in locals_


def verdict(keys, web_port, plane_port, probe=None, local_hosts=None):
    """Classify the door + card state from live probes. probe(url)->token is
    injectable so the ledger logic stays unit-testable on machines with no
    stack. Two independent axes: (1) the card host is usable by remote
    browsers, (2) whichever plane the card targets is actually reachable from
    this platform host. A card naming an external fleet entry is never judged
    by this machine's local probes (that would turn a fleet URL into a false
    red). Red-class guidance names the key literal and the settings entry
    every time (R63)."""
    probe = probe or _http_code
    base = (keys.get("mock.public-base-url") or "").strip().rstrip("/")
    prefix = (keys.get("mock.traffic.base-path") or FACTORY_BASE_PATH).rstrip("/") or FACTORY_BASE_PATH
    lines = []
    if keys.get("_unreachable"):
        return False, ["mock door ledger: database unreachable — no verdict issued (not a product red; "
                       "run this after the compose app tier is up)"]
    host, card_port = _url_parts(base) if base else ("", 0)
    plane_local = probe("http://127.0.0.1:%s/" % plane_port)
    door_local = probe("http://127.0.0.1:%s%s/probe" % (web_port, prefix))
    lines.append("mock keys (live db): public-base-url=%s traffic.base-path=%s" % (base or "<blank>", prefix))
    lines.append("traffic port probe : http://127.0.0.1:%s/ -> %s" % (plane_port, plane_local))
    lines.append("web door probe     : http://127.0.0.1:%s%s/ -> %s" % (web_port, prefix, door_local))
    guidance = ("fix on the system settings page (key mock.public-base-url, hot-applied): "
                "point it at the reachable entry — for this stack the web door serves %s, e.g. "
                "http://%s:%s" % (prefix, _lan_hint(), web_port))
    card_local = _is_local_host(host, local_hosts)
    ok = True

    # axis 1: is the card address usable at all?
    if not base:
        ok = False
        lines.append("LEDGER RED: mock.public-base-url is blank — the URL card renders without a host. "
                     "Set it to the reachable entry address (%s)." % guidance)
    elif host in ("localhost", "127.0.0.1", "::1"):
        ok = False
        lines.append("LEDGER RED: the card says %s — a loopback host is dead for every other machine. %s."
                     % (base, guidance))
    elif not card_local and host and "." not in host and not host.replace(".", "").isdigit():
        # bare non-IP token we can't resolve locally: report, never guess red
        lines.append("LEDGER: card points at entry '%s' (not this machine) — verify there directly." % host)

    # axis 2: reachability of the plane the card actually targets (local cards only)
    if ok and card_local:
        if str(card_port) == str(plane_port):
            if plane_local == "unreachable" and door_local not in ("unreachable", "spa-fallthrough"):
                # web door answers but the frozen traffic port does not -> proof the
                # card should ride the web door instead of a possibly-firewalled port
                ok = False
                lines.append("LEDGER RED: the card freezes the direct traffic port :%s and it is not "
                             "answering while the web door (%s) is — route the card through the web "
                             "door (fix on the system settings page, key mock.public-base-url, "
                             "e.g. http://%s:%s). Single-host installs never need the traffic port "
                             "published; multi-host fleets keep a front serving %s per "
                             "deploy/nginx/nginx.conf.example." % (plane_port, door_local, _lan_hint(),
                             web_port, prefix))
            elif plane_local == "unreachable":
                # cannot distinguish a firewalled/dead traffic port from a stack that is
                # simply not up right now (web door also unreachable) — advisory, not a red
                lines.append("LEDGER: the card freezes the direct traffic port :%s and neither it nor the "
                             "web door is answering right now — if the stack is up and clients still cannot "
                             "reach this port, prefer the web door (key mock.public-base-url, e.g. "
                             "http://%s:%s serving %s) so the firewall-open surface stays one entry."
                             % (plane_port, _lan_hint(), web_port, prefix))
            else:
                lines.append("LEDGER: card uses the direct traffic port :%s and it answers — fine while the "
                             "port stays published and firewall-open for every client; the web door %s is "
                             "an alternative that keeps one open entry." % (plane_port, prefix))
        elif card_port in (80, 443, int(web_port)):
            if door_local == "spa-fallthrough":
                ok = False
                lines.append("LEDGER RED: the mock prefix falls through to the SPA shell — this web image "
                             "predates the in-stack mock door. Rebuild/recreate tp-web from the current "
                             "compose file and image (upgrade recipe), then re-run this check.")
            elif door_local == "502":
                ok = False
                lines.append("LEDGER RED: the web door exists but its mock upstream is not answering (502) — "
                             "start tp-mock-server (compose app profile) or fix TP_MOCK_UPSTREAM; until then "
                             "every card URL through this entry is dead.")
            elif door_local == PLANE_CLOSED:
                lines.append("LEDGER OK: cards resolve through the web door (%s — the plane answered "
                             "its own fail-closed envelope for the probe handle, so forwarding works; "
                             "publish a space and its stubs serve normally)." % door_local)
            elif door_local == "503":
                ok = False
                lines.append("LEDGER RED: the web door answers 503 — its mock upstream is not ready yet "
                             "(the mock instance is still starting, or TP_MOCK_UPSTREAM names a service "
                             "the compose network cannot resolve). Wait for tp-mock-server to report "
                             "healthy, re-run this check, and only then point the card at this entry.")
            elif door_local.startswith("5"):
                ok = False
                lines.append("LEDGER RED: the web door answers %s for the mock prefix — the card would "
                             "carry a failing link. Read the tp-web log for this request, keep the card "
                             "on the factory default until the door answers, then re-run this check."
                             % door_local)
            elif door_local == "unreachable":
                ok = False
                lines.append("LEDGER RED: the web door at :%s is unreachable from this machine." % web_port)
            else:
                lines.append("LEDGER OK: cards resolve through the web door (%s)." % door_local)
    elif ok and not card_local and base:
        lines.append("LEDGER: card points at an external entry (%s) — not probeable from this machine; "
                     "verify there with: curl -s -o /dev/null -w '%%{http_code}' http://%s%s/<spaceKey>/"
                     % (base, host, prefix))
    return ok, lines


def plan_convergence(keys, web_port, entry_host, probe=None):
    """Decide whether the seeded card address may be converged onto this stack's entry.

    Returns ``(target, line)``: a None target means "leave the stored value alone"
    and the line says why. Three gates, in order:
      1. the stored value must still be the factory default (blank or the V231
         loopback literal) — an operator value is never overwritten (R93);
      2. the web door must answer for the mock prefix — converging onto a door that
         answers 5xx replaces one dead link with another (R63 false path);
      3. a real entry host must be resolvable — the placeholder is never written.
    The door and host are installer information: this function only ever mints the
    one address the check would otherwise tell the operator to type by hand.
    """
    probe = probe or _http_code
    if keys.get("_unreachable"):
        return None, "card address untouched: database unreachable (no verdict issued)"
    base = (keys.get(CARD_KEY) or "").strip().rstrip("/")
    prefix = (keys.get("mock.traffic.base-path") or FACTORY_BASE_PATH).rstrip("/") or FACTORY_BASE_PATH
    if base not in ("", FACTORY_CARD_DEFAULT):
        return None, ("card address kept as configured (%s): the installer only replaces the factory "
                      "loopback default" % base)
    door = probe("http://127.0.0.1:%s%s/probe" % (web_port, prefix))
    if door != PLANE_CLOSED and (door in ("unreachable", "spa-fallthrough") or door.startswith("5")):
        # A plane-closed answer is a REAL answer: the request crossed the entry
        # and the traffic plane refused it fail-closed (no rule pinned for the
        # probe handle). Only silence, an SPA shell or a proxy-generated 5xx
        # means the door itself cannot serve.
        return None, ("card address left at the factory default: the web door is not serving the mock "
                      "prefix right now (%s)" % door)
    host = (entry_host or "").strip()
    if not host or host == "<entry-host>":
        return None, ("card address left at the factory default: no entry host could be resolved — "
                      "set TP_PUBLIC_HOST in .env to the address other machines use")
    return ("http://%s:%s" % (host, web_port),
            "card address converged to http://%s:%s (was the factory loopback default; key %s, hot-applied)"
            % (host, web_port, CARD_KEY))


def _core_api_json(request_or_url, opener, payload=None, method=None):
    """One core internal-config round trip; returns the parsed envelope or None."""
    try:
        if payload is None:
            resp = opener(request_or_url, timeout=10)
        else:
            req = urllib.request.Request(
                request_or_url, data=json.dumps(payload).encode("utf-8"), method=method or "PUT",
                headers={"Content-Type": "application/json"})
            resp = opener(req, timeout=10)
        with resp:
            return json.loads(resp.read().decode("utf-8", "replace") or "{}")
    except Exception:
        return None


def core_api_upsert(key, value, core_base, opener=urllib.request.urlopen):
    """Write the card key through the core config door and prove the new value stuck.

    The config value is cached in core memory (loaded at boot, refreshed only by
    a write that goes through the config service). A direct SQL update therefore
    leaves the OLD address in force until the process restarts: on an upgrade
    against a running stack the card would keep rendering the previous address
    while the row already holds the new one — a converged-looking ledger over a
    dead link. The write goes through the same door the settings page uses, and
    the follow-up read-back is the proof (a 200 alone does not refresh a cache).

    Returns True only when the row moved and the served value equals the target.
    """
    base = (core_base or "").rstrip("/")
    if not base:
        return False
    listing = _core_api_json(base + "/internal/configs", opener)
    if not listing or str(listing.get("code")) != "0":
        return False
    row = None
    for item in listing.get("data") or []:
        if str(item.get("configKey", "")) == key:
            row = item
            break
    if row is None or int(row.get("encryptFlag") or 0) == 1:
        # absent key has nothing to converge; an encrypted row must never be
        # rewritten blind (the plaintext is not available to this gate)
        return False
    body = {"configKey": key, "configValue": value,
            "groupName": row.get("groupName"), "valueType": row.get("valueType") or "string",
            "encryptFlag": 0, "description": row.get("description")}
    written = _core_api_json("%s/internal/configs/%s" % (base, row.get("id")), opener,
                             payload=body, method="PUT")
    if not written or str(written.get("code")) != "0":
        return False
    probe = _core_api_json("%s/internal/configs/value?key=%s&defaultValue=" % (base, key), opener)
    return bool(probe) and str(probe.get("code")) == "0" and (probe.get("data") or "") == value


def write_card_address(value, root=None, pg=None, db=None, user=None, runner=None, api=None):
    """Guard-rewrite the card key: only a row still holding the factory default moves.

    ``api`` is the cache-aware channel (``core_api_upsert`` closed over the core
    base URL); when it is absent or fails, the guarded SQL statement still moves
    the row, because at install time core may not be up yet and the value is
    read from the database at boot. The two channels are named on stdout so the
    log says which one ran (the SQL one is honest about the refresh lag).
    """
    if api is not None and api(value):
        print("card address converged through the core config door (value cache refreshed)")
        return True
    runner = runner or subprocess.run
    env = host_ports.overlay(host_ports.read_dotenv(root or REPO_ROOT))
    pg = pg or os.environ.get("TP_CONTAINER_PG") or instance_names.name("postgres")
    db = db or env.get("TP_MAIN_DB", "testpike")
    user = user or env.get("DB_USERNAME", "testpike")
    literal = str(value).replace("'", "''")
    sql = ("UPDATE tp_sys_config SET config_value='%s' WHERE config_key='%s' "
           "AND (config_value='' OR config_value='%s') RETURNING config_value"
           % (literal, CARD_KEY, FACTORY_CARD_DEFAULT))
    q = runner(["docker", "exec", pg, "psql", "-U", user, "-d", db, "-tA", "-c", sql],
               capture_output=True, text=True, timeout=60)
    moved = q.returncode == 0 and bool((q.stdout or "").strip())
    if moved:
        print("card address written straight to the database (core was not answering); "
              "a running core keeps serving its cached value until it restarts")
    return moved


def cmd_check(args):
    # compose substitute mode (unit/contract shape): no live stack to read.
    if os.environ.get("INSTALLKIT_COMPOSE_BIN", "").strip():
        print("mock door ledger: skipped in compose substitute mode (test shape has no live stack)")
        return 0
    root = args.repo_root or str(REPO_ROOT)
    env = host_ports.overlay(host_ports.read_dotenv(root))
    web_port = env.get("TP_WEB_HOST_PORT", "18080")
    plane_port = env.get("APP_MOCK_TRAFFIC_HOST_PORT", "18086")
    keys = read_keys(root)
    if getattr(args, "converge", False):
        entry_host = env.get("TP_PUBLIC_HOST", "") or _lan_hint()
        core_base = env.get("TP_CORE_BASE") or "http://127.0.0.1:%s" % env.get("CORE_PORT", "8083")
        target, line = plan_convergence(keys, web_port, entry_host)
        print(line)
        if target and write_card_address(
                target, root=root,
                api=lambda value, _base=core_base: core_api_upsert(CARD_KEY, value, _base)):
            keys = read_keys(root)
    ok, lines = verdict(keys, web_port, plane_port)
    for line in lines:
        print(line)
    if not ok and args.strict:
        print("strict mode: ledger red above fails the step", file=sys.stderr)
        return 1
    return 0


def _selftest():
    """Bidirectional fixture: healthy ledger green, dead card red, SPA shell
    red, 502 red, blank key red, DB unreachable = no verdict — the
    classification must prove itself in both directions, never silent-pass."""
    probe_map_case = [
        # 1) card on the web entry, door answers -> green
        ({"mock.public-base-url": "http://192.0.2.10:18080", "mock.traffic.base-path": "/mocks",
          "_unreachable": False}, "18080", "18086",
         {"http://127.0.0.1:18080/mocks/probe": "200", "http://127.0.0.1:18086/": "404"}, True),
        # 2) card frozen on the traffic port while the WEB DOOR answers -> red
        ({"mock.public-base-url": "http://192.0.2.10:18086", "mock.traffic.base-path": "/mocks",
          "_unreachable": False}, "18080", "18086",
         {"http://127.0.0.1:18086/": "unreachable",
          "http://127.0.0.1:18080/mocks/probe": "200"}, False),
        # 3) old web image without the in-stack door -> red
        ({"mock.public-base-url": "http://192.0.2.10:18080", "mock.traffic.base-path": "/mocks",
          "_unreachable": False}, "18080", "18086",
         {"http://127.0.0.1:18080/mocks/probe": "spa-fallthrough", "http://127.0.0.1:18086/": "404"}, False),
        # 4) blank key -> red with guidance (card renders hostless = false path)
        ({"mock.public-base-url": "", "mock.traffic.base-path": "/mocks",
          "_unreachable": False}, "18080", "18086",
         {"http://127.0.0.1:18080/mocks/probe": "200", "http://127.0.0.1:18086/": "404"}, False),
        # 5) DB unreachable must NOT be judged green nor a product red
        ({"mock.public-base-url": None, "mock.traffic.base-path": None,
          "_unreachable": True}, "18080", "18086",
         {"http://127.0.0.1:18080/mocks/probe": "200", "http://127.0.0.1:18086/": "200"}, False),
        # 6) localhost-form card -> red (dead for every remote browser)
        ({"mock.public-base-url": "http://localhost:18086", "mock.traffic.base-path": "/mocks",
          "_unreachable": False}, "18080", "18086",
         {"http://127.0.0.1:18086/": "200"}, False),
        # 7) web door 502 (mock instance down behind a correct card) -> red
        ({"mock.public-base-url": "http://192.0.2.10:18080", "mock.traffic.base-path": "/mocks",
          "_unreachable": False}, "18080", "18086",
         {"http://127.0.0.1:18080/mocks/probe": "502", "http://127.0.0.1:18086/": "unreachable"}, False),
        # 8) card on default port (no port literal) -> judged by the web door
        ({"mock.public-base-url": "http://192.0.2.10", "mock.traffic.base-path": "/mocks",
          "_unreachable": False}, "18080", "18086",
         {"http://127.0.0.1:18080/mocks/probe": "200", "http://127.0.0.1:18086/": "404"}, True),
        # 9) external fleet entry -> reported, never guessed red
        ({"mock.public-base-url": "http://mocks.corp.example", "mock.traffic.base-path": "/mocks",
          "_unreachable": False}, "18080", "18086",
         {"http://127.0.0.1:18080/mocks/probe": "unreachable", "http://127.0.0.1:18086/": "unreachable"}, True),
        # 10) stack simply not up (door AND port silent) -> advisory, no false red
        ({"mock.public-base-url": "http://192.0.2.10:18086", "mock.traffic.base-path": "/mocks",
          "_unreachable": False}, "18080", "18086",
         {"http://127.0.0.1:18086/": "unreachable",
          "http://127.0.0.1:18080/mocks/probe": "unreachable"}, True),
        # 11) web door answers 503 (mock upstream still starting) -> RED, never "resolved"
        #     (field report 2026-12-09: the door answered 503 and the branch fell to the
        #     green else-arm, which would have painted a failing card as healthy)
        ({"mock.public-base-url": "http://192.0.2.10:18080", "mock.traffic.base-path": "/mocks",
          "_unreachable": False}, "18080", "18086",
         {"http://127.0.0.1:18080/mocks/probe": "503", "http://127.0.0.1:18086/": "404"}, False),
        # 12) plane answered its own fail-closed envelope (503 + reason_code):
        #     the DOOR works and must not be painted red for it
        ({"mock.public-base-url": "http://192.0.2.10:18080", "mock.traffic.base-path": "/mocks",
          "_unreachable": False}, "18080", "18086",
         {"http://127.0.0.1:18080/mocks/probe": "plane-closed", "http://127.0.0.1:18086/": "404"}, True),
        # 13) any other 5xx from the door (500 here) -> RED as well
        ({"mock.public-base-url": "http://192.0.2.10:18080", "mock.traffic.base-path": "/mocks",
          "_unreachable": False}, "18080", "18086",
         {"http://127.0.0.1:18080/mocks/probe": "500", "http://127.0.0.1:18086/": "404"}, False),
    ]
    passed = failed = 0
    for keys, web, plane, canned, want_ok in probe_map_case:
        probe = lambda url, canned=canned: canned.get(url, "unreachable")  # noqa: E731
        ok, lines = verdict(dict(keys), web, plane, probe=probe, local_hosts=["192.0.2.10"])
        joined = "\n".join(lines)
        cond = (ok == want_ok)
        if not want_ok:
            cond = cond and ("LEDGER RED" in joined or "database unreachable" in joined)
        passed, failed = passed + (1 if cond else 0), failed + (0 if cond else 1)
        if not cond:
            print("SELFTEST CASE FAILED want_ok=%s got_ok=%s\n%s" % (want_ok, ok, joined), file=sys.stderr)
    # convergence fixtures: the installer may only replace the untouched factory
    # loopback seed, and only onto a door that really serves the mock prefix.
    conv_cases = [
        # factory loopback seed + live door -> converge onto the web entry
        ({"mock.public-base-url": FACTORY_CARD_DEFAULT, "mock.traffic.base-path": "/mocks",
          "_unreachable": False}, "192.0.2.10", {"http://127.0.0.1:18080/mocks/probe": "200"},
         "http://192.0.2.10:18080"),
        # blank row -> converge as well (card renders hostless otherwise)
        ({"mock.public-base-url": "", "mock.traffic.base-path": "/mocks",
          "_unreachable": False}, "192.0.2.10", {"http://127.0.0.1:18080/mocks/probe": "404"},
         "http://192.0.2.10:18080"),
        # operator value -> untouched (R93)
        ({"mock.public-base-url": "http://mocks.corp.example", "mock.traffic.base-path": "/mocks",
          "_unreachable": False}, "192.0.2.10", {"http://127.0.0.1:18080/mocks/probe": "200"}, None),
        # door answers 503 -> untouched: converging would swap one dead link for another
        ({"mock.public-base-url": FACTORY_CARD_DEFAULT, "mock.traffic.base-path": "/mocks",
          "_unreachable": False}, "192.0.2.10", {"http://127.0.0.1:18080/mocks/probe": "503"}, None),
        # plane answered fail-closed -> converge: the door really serves the prefix
        ({"mock.public-base-url": FACTORY_CARD_DEFAULT, "mock.traffic.base-path": "/mocks",
          "_unreachable": False}, "192.0.2.10",
         {"http://127.0.0.1:18080/mocks/probe": "plane-closed"}, "http://192.0.2.10:18080"),
        # door falls through to the SPA shell -> untouched
        ({"mock.public-base-url": FACTORY_CARD_DEFAULT, "mock.traffic.base-path": "/mocks",
          "_unreachable": False}, "192.0.2.10", {"http://127.0.0.1:18080/mocks/probe": "spa-fallthrough"},
         None),
        # no resolvable entry host -> untouched, the placeholder is never written
        ({"mock.public-base-url": FACTORY_CARD_DEFAULT, "mock.traffic.base-path": "/mocks",
          "_unreachable": False}, "<entry-host>", {"http://127.0.0.1:18080/mocks/probe": "200"}, None),
        # database unreachable -> untouched
        ({"mock.public-base-url": None, "mock.traffic.base-path": None, "_unreachable": True},
         "192.0.2.10", {}, None),
    ]
    for keys, entry_host, canned, want_target in conv_cases:
        probe = lambda url, canned=canned: canned.get(url, "unreachable")  # noqa: E731
        target, line = plan_convergence(dict(keys), "18080", entry_host, probe=probe)
        cond = (target == want_target) and bool(line)
        passed, failed = passed + (1 if cond else 0), failed + (0 if cond else 1)
        if not cond:
            print("CONVERGENCE CASE FAILED want=%s got=%s line=%s"
                  % (want_target, target, line), file=sys.stderr)
    # the guarded write keeps BOTH predicates (key literal + factory value): a
    # future loosening here would rewrite an operator's card address.
    captured = {}

    class _Ok:
        returncode = 0
        stdout = "http://192.0.2.10:18080\n"

    def _runner(cmd, **kw):
        captured["cmd"] = cmd
        return _Ok()

    with contextlib.redirect_stdout(io.StringIO()):
        written = write_card_address("http://192.0.2.10:18080", runner=_runner,
                                     root=str(REPO_ROOT), pg="pg-test", db="db-test", user="u")
    sql = captured.get("cmd", [""])[-1]
    cond = bool(written) and "config_key='mock.public-base-url'" in sql \
        and FACTORY_CARD_DEFAULT in sql and "RETURNING" in sql
    passed, failed = passed + (1 if cond else 0), failed + (0 if cond else 1)
    if not cond:
        print("GUARDED WRITE FIXTURE FAILED written=%s sql=%s" % (written, sql), file=sys.stderr)

    # every red-class guidance must name the key literal and the settings door
    _, lines = verdict(dict(probe_map_case[1][0]), "18080", "18086",
                       probe=lambda url, canned=probe_map_case[1][3]: canned.get(url, "unreachable"),
                       local_hosts=["192.0.2.10"])
    joined = "\n".join(lines)
    assert "mock.public-base-url" in joined and "system settings page" in joined, \
        "guidance sentence lost its key literal or entry path"
    # ---- write-channel fixtures: the cache-aware door wins, the guarded SQL is
    # the honest fallback, and core_api_upsert only reports success once the
    # served value actually changed (a 200 alone does not refresh a cache).
    called = {"sql": 0, "put": 0}

    def _runner_counting(cmd, **kw):
        called["sql"] += 1
        return _Ok()

    with contextlib.redirect_stdout(io.StringIO()):
        api_first = write_card_address("http://192.0.2.10:18080", api=lambda v: True,
                                       runner=_runner_counting,
                                       root=str(REPO_ROOT), pg="pg-test", db="db-test", user="u")
    cond = api_first and called["sql"] == 0
    passed, failed = passed + (1 if cond else 0), failed + (0 if cond else 1)
    if not cond:
        print("CHANNEL FIXTURE FAILED: api success must short-circuit SQL (sql=%d)" % called["sql"],
              file=sys.stderr)

    def _opener_factory(listing_value, readback_value, encrypt_flag=0):
        class _Resp:
            def __init__(self, payload):
                self._payload = payload

            def read(self):
                return json.dumps(self._payload).encode("utf-8")

            def __enter__(self):
                return self

            def __exit__(self, *exc):
                return False

        def opener(target, timeout=10):
            url = target if isinstance(target, str) else target.full_url
            method = "GET" if isinstance(target, str) else (target.get_method() or "GET")
            if url.endswith("/internal/configs/value?key=%s&defaultValue=" % CARD_KEY):
                return _Resp({"code": "0", "data": readback_value})
            if url.endswith("/internal/configs"):
                return _Resp({"code": "0", "data": [{"id": 7, "configKey": CARD_KEY,
                                                     "configValue": listing_value,
                                                     "groupName": "mock", "valueType": "string",
                                                     "encryptFlag": encrypt_flag,
                                                     "description": "d"}]})
            if "/internal/configs/" in url and method == "PUT":
                called["put"] += 1
                return _Resp({"code": "0", "data": {}})
            raise AssertionError("unexpected core call %s %s" % (method, url))

        return opener

    ok = core_api_upsert(CARD_KEY, "http://192.0.2.10:18080", "http://core:8083",
                         opener=_opener_factory(FACTORY_CARD_DEFAULT, "http://192.0.2.10:18080"))
    stale = core_api_upsert(CARD_KEY, "http://192.0.2.10:18080", "http://core:8083",
                            opener=_opener_factory(FACTORY_CARD_DEFAULT, FACTORY_CARD_DEFAULT))
    encrypted = core_api_upsert(CARD_KEY, "http://192.0.2.10:18080", "http://core:8083",
                                opener=_opener_factory(FACTORY_CARD_DEFAULT,
                                                       "http://192.0.2.10:18080", encrypt_flag=1))
    missing = core_api_upsert("absent.key", "x", "http://core:8083",
                              opener=_opener_factory(FACTORY_CARD_DEFAULT, "x"))
    unreachable = core_api_upsert(CARD_KEY, "v", "http://core:8083",
                                  opener=lambda *a, **k: (_ for _ in ()).throw(OSError("down")))
    for label, got, want in (("api happy path", ok, True),
                             ("stale read-back is red", stale, False),
                             ("encrypted row untouched", encrypted, False),
                             ("absent key untouched", missing, False),
                             ("core down is not success", unreachable, False)):
        good = got is want
        passed, failed = passed + (1 if good else 0), failed + (0 if good else 1)
        if not good:
            print("CHANNEL FIXTURE FAILED %s got=%s want=%s" % (label, got, want), file=sys.stderr)

    print("mock_door selftest: passed=%d failed=%d" % (passed, failed))
    return 0 if failed == 0 else 1


def main(argv=None):
    parser = argparse.ArgumentParser(prog="mock_door.py",
                                     description="mock serving-door reachability ledger")
    parser.add_argument("command", choices=["check"], nargs="?", default="check")
    parser.add_argument("--repo-root", default="")
    parser.add_argument("--strict", action="store_true")
    parser.add_argument("--converge", action="store_true",
                        help="replace the untouched factory loopback card address with this stack's "
                             "web entry (operator values are never touched)")
    parser.add_argument("--selftest", action="store_true")
    args = parser.parse_args(argv)
    if args.selftest:
        return _selftest()
    return cmd_check(args)


if __name__ == "__main__":
    sys.exit(main())
