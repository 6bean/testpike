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


def _http_code(url, timeout=4.0):
    """GET status, or a short error token; never raises."""
    try:
        with urllib.request.urlopen(url, timeout=timeout) as resp:
            body = resp.read(256).decode("utf-8", "replace").lower()
            # an SPA shell on the mock prefix means the door never matched and
            # fell through to the history fallback: the proxy location is absent.
            if resp.status == 200 and ("<html" in body or "<!doctype html" in body):
                return "spa-fallthrough"
            return str(resp.status)
    except urllib.error.HTTPError as e:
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
        ({"mock.public-base-url": "http://10.0.0.9:18080", "mock.traffic.base-path": "/mocks",
          "_unreachable": False}, "18080", "18086",
         {"http://127.0.0.1:18080/mocks/probe": "200", "http://127.0.0.1:18086/": "404"}, True),
        # 2) card frozen on the traffic port while the WEB DOOR answers -> red
        ({"mock.public-base-url": "http://10.0.0.9:18086", "mock.traffic.base-path": "/mocks",
          "_unreachable": False}, "18080", "18086",
         {"http://127.0.0.1:18086/": "unreachable",
          "http://127.0.0.1:18080/mocks/probe": "200"}, False),
        # 3) old web image without the in-stack door -> red
        ({"mock.public-base-url": "http://10.0.0.9:18080", "mock.traffic.base-path": "/mocks",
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
        ({"mock.public-base-url": "http://10.0.0.9:18080", "mock.traffic.base-path": "/mocks",
          "_unreachable": False}, "18080", "18086",
         {"http://127.0.0.1:18080/mocks/probe": "502", "http://127.0.0.1:18086/": "unreachable"}, False),
        # 8) card on default port (no port literal) -> judged by the web door
        ({"mock.public-base-url": "http://10.0.0.9", "mock.traffic.base-path": "/mocks",
          "_unreachable": False}, "18080", "18086",
         {"http://127.0.0.1:18080/mocks/probe": "200", "http://127.0.0.1:18086/": "404"}, True),
        # 9) external fleet entry -> reported, never guessed red
        ({"mock.public-base-url": "http://mocks.corp.example", "mock.traffic.base-path": "/mocks",
          "_unreachable": False}, "18080", "18086",
         {"http://127.0.0.1:18080/mocks/probe": "unreachable", "http://127.0.0.1:18086/": "unreachable"}, True),
        # 10) stack simply not up (door AND port silent) -> advisory, no false red
        ({"mock.public-base-url": "http://10.0.0.9:18086", "mock.traffic.base-path": "/mocks",
          "_unreachable": False}, "18080", "18086",
         {"http://127.0.0.1:18086/": "unreachable",
          "http://127.0.0.1:18080/mocks/probe": "unreachable"}, True),
    ]
    passed = failed = 0
    for keys, web, plane, canned, want_ok in probe_map_case:
        probe = lambda url, canned=canned: canned.get(url, "unreachable")  # noqa: E731
        ok, lines = verdict(dict(keys), web, plane, probe=probe, local_hosts=["10.0.0.9"])
        joined = "\n".join(lines)
        cond = (ok == want_ok)
        if not want_ok:
            cond = cond and ("LEDGER RED" in joined or "database unreachable" in joined)
        passed, failed = passed + (1 if cond else 0), failed + (0 if cond else 1)
        if not cond:
            print("SELFTEST CASE FAILED want_ok=%s got_ok=%s\n%s" % (want_ok, ok, joined), file=sys.stderr)
    # every red-class guidance must name the key literal and the settings door
    _, lines = verdict(dict(probe_map_case[1][0]), "18080", "18086",
                       probe=lambda url, canned=probe_map_case[1][3]: canned.get(url, "unreachable"),
                       local_hosts=["10.0.0.9"])
    joined = "\n".join(lines)
    assert "mock.public-base-url" in joined and "system settings page" in joined, \
        "guidance sentence lost its key literal or entry path"
    print("mock_door selftest: passed=%d failed=%d" % (passed, failed))
    return 0 if failed == 0 else 1


def main(argv=None):
    parser = argparse.ArgumentParser(prog="mock_door.py",
                                     description="mock serving-door reachability ledger")
    parser.add_argument("command", choices=["check"], nargs="?", default="check")
    parser.add_argument("--repo-root", default="")
    parser.add_argument("--strict", action="store_true")
    parser.add_argument("--selftest", action="store_true")
    args = parser.parse_args(argv)
    if args.selftest:
        return _selftest()
    return cmd_check(args)


if __name__ == "__main__":
    sys.exit(main())
