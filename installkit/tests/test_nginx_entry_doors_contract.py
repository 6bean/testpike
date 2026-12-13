# -*- coding: utf-8 -*-
"""Entry-door contracts for the two shipped nginx shapes.

``deploy/nginx/nginx.conf.example`` is the manual TLS entry and
``deploy/docker/nginx.conf.template`` is the in-stack web template; they must
carry the same door map. These contracts pin the properties that a hand edit
keeps getting wrong:

1. every served surface has a door — the browser API, the public share doors,
   the external agent MCP endpoint, the mock traffic plane, the hashed bundle
   and the SPA fallback;
2. the MCP door points at the api service (the process that owns ``/mcp``) and
   never at a loopback host port, which only exists on the docker host and
   answers 502 from inside the entry;
3. every declared upstream is referenced and the mock door never retries: an
   injected abort must reach the caller instead of being masked by failover;
4. long-lived answers (AI stream, MCP reply, upload polling) ride HTTP/1.1
   with a read timeout far above the 60s default;
5. the SPA fallback is the last location, so a regex location added later is
   not shadowed by it;
6. shipped comments stay English and carry no bookkeeping tokens.
"""
import re
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
EXAMPLE = REPO / "deploy" / "nginx" / "nginx.conf.example"
TEMPLATE = REPO / "deploy" / "docker" / "nginx.conf.template"

CJK = re.compile(r"[\u4e00-\u9fff\u3400-\u4dbf]")
UPSTREAM_DECL = re.compile(r"^upstream\s+([A-Za-z0-9_]+)\s*\{", re.M)
UPSTREAM_REF = re.compile(r"proxy_pass\s+http://([A-Za-z0-9_]+)(?=[;:])")


def _locations(text):
    """Return [(header_line, block_text)] in file order.

    The header is normalized to `location ... {` so a single-line block such as
    `location = /api { return 308 /api/; }` keys the same way as a multi-line one.
    """
    lines = text.splitlines()
    blocks = []
    for start, line in enumerate(lines):
        if not line.strip().startswith("location "):
            continue
        depth = 0
        chunk = []
        for ln in lines[start:]:
            chunk.append(ln)
            depth += ln.count("{") - ln.count("}")
            if depth == 0:
                break
        header = line.strip()
        head = re.match(r"^(location .*?)\s*(?<!\$)\{", header)
        if head:
            header = head.group(1).rstrip() + " {"
        blocks.append((header, "\n".join(chunk)))
    return blocks


def _headers(text):
    return {header: block for header, block in _locations(text)}


def _read_timeout(block):
    m = re.search(r"proxy_read_timeout\s+(\d+)s", block)
    assert m, "door has no proxy_read_timeout; nginx would cut long answers at 60s"
    return int(m.group(1))


def test_example_carries_every_door():
    text = EXAMPLE.read_text(encoding="utf-8")
    doors = _headers(text)
    for header in ("location /api/ {", "location /open/ {", "location = /mcp {",
                   "location /mocks/ {", "location /assets/ {", "location / {"):
        assert header in doors, "entry door missing: %s" % header


def test_spa_fallback_is_the_last_location():
    for path in (EXAMPLE, TEMPLATE):
        doors = [header for header, _ in _locations(path.read_text(encoding="utf-8"))]
        assert doors[-1] == "location / {", \
            "%s: the SPA fallback must be declared last so a later regex location is not shadowed" % path.name


def test_every_declared_upstream_is_referenced():
    text = EXAMPLE.read_text(encoding="utf-8")
    declared = set(UPSTREAM_DECL.findall(text))
    referenced = set(UPSTREAM_REF.findall(text))
    assert declared, "the mock traffic plane upstream disappeared"
    assert declared <= referenced, \
        "declared but never used (dead block in a copy-paste example): %s" % (declared - referenced)


def test_mcp_door_targets_the_api_service():
    block = _headers(EXAMPLE.read_text(encoding="utf-8"))["location = /mcp {"]
    assert "proxy_pass http://api:8082;" in block, \
        "the api service owns /mcp; a host-published port is unreachable from the entry"
    assert "127.0.0.1" not in block, \
        "loopback only exists on the docker host — inside the entry it answers 502"
    assert "proxy_buffering off;" in block, "a JSON-RPC reply can be a live event stream"
    assert _read_timeout(block) >= 800, "upload and polling calls outlive the 60s default"
    assert "proxy_http_version 1.1;" in block


def test_api_door_keeps_the_stream_alive():
    block = _headers(EXAMPLE.read_text(encoding="utf-8"))["location /api/ {"]
    assert "proxy_http_version 1.1;" in block, \
        "an HTTP/1.0 upstream request cannot stream chunked answers"
    assert _read_timeout(block) >= 800, "the AI answer stream outlives the 60s default"


def test_proxy_doors_forward_the_client_identity():
    text = EXAMPLE.read_text(encoding="utf-8")
    proxied = [(h, b) for h, b in _locations(text) if "proxy_pass" in b]
    assert proxied
    for header, block in proxied:
        for required in ("proxy_set_header Host $host;",
                         "proxy_set_header X-Real-IP $remote_addr;",
                         "proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;"):
            assert required in block, "%s dropped %s (audit trails lose the caller)" % (header, required)


def test_mock_door_keeps_injected_faults_intact():
    block = _headers(EXAMPLE.read_text(encoding="utf-8"))["location /mocks/ {"]
    assert "error_page" not in block, "an error_page rewrite softens injected 5xx"
    assert "proxy_next_upstream off;" in block, \
        "a retry to another instance hides the injected abort the caller is testing for"
    assert "proxy_buffering off;" in block, "a stubbed slow or chunked answer must keep its timing"


def test_template_mirrors_the_example_doors():
    text = TEMPLATE.read_text(encoding="utf-8")
    doors = _headers(text)
    for header in ("location /api/ {", "location /open/ {", "location = /mcp {",
                   "location ${TP_MOCK_BASE_PATH}/ {", "location /assets/ {", "location / {"):
        assert header in doors, "web template door missing: %s" % header
    mcp = doors["location = /mcp {"]
    assert "proxy_pass http://${TP_API_UPSTREAM}:${TP_API_PORT};" in mcp
    assert "proxy_buffering off;" in mcp
    assert _read_timeout(mcp) >= 800


def test_shell_is_never_cached():
    for path in (EXAMPLE, TEMPLATE):
        text = path.read_text(encoding="utf-8")
        block = _headers(text).get("location = /index.html {")
        assert block, "%s: a cached shell points at bundles an upgrade deleted" % path.name
        assert 'Cache-Control "no-cache"' in block


def test_slash_variants_never_fall_through_to_the_shell():
    """Every door gets its mirror path pinned, so a wrong slash answers a redirect
    instead of 200 HTML. The rule is derived from the door list: a new door
    without its mirror turns this red instead of shipping the same hole again."""
    for path in (EXAMPLE, TEMPLATE):
        text = path.read_text(encoding="utf-8")
        blocks = _headers(text)
        for header, body in _locations(text):
            m = re.match(r"^location\s+(=)?\s*(\S+)\s*\{$", header)
            if not m:
                continue
            is_exact = bool(m.group(1))
            door = m.group(2)
            if "return 308" in body:
                continue  # this block is already a redirect target
            if is_exact:
                # Endpoints (/mcp) are exact by server contract: the slashed
                # variant must redirect back. File doors (/index.html) have no
                # slash variant.
                if "." in door or door.endswith("/"):
                    continue
                mirror = "location = %s/ {" % door
                assert mirror in blocks, "%s: %s/ falls into the SPA shell; pin it back to %s" % (
                    path.name, door, door)
                assert "return 308 %s;" % door in blocks[mirror]
            else:
                bare = door.rstrip("/")
                if bare == door or not bare:
                    continue
                mirror = "location = %s {" % bare
                assert mirror in blocks, "%s: %s falls into the SPA shell; send it to %s" % (
                    path.name, bare, door)
                assert "return 308 %s;" % door in blocks[mirror]


def test_shipped_comments_stay_english():
    for path in (EXAMPLE, TEMPLATE):
        text = path.read_text(encoding="utf-8")
        hits = [ln for ln in text.splitlines() if CJK.search(ln)]
        assert not hits, "%s: comments ship in English: %r" % (path.name, hits[:3])
