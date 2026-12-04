"""One CDP capture pass: connect, read scoped cookies and localStorage.

This is the read side of the login-state capture main path. It returns
in-memory candidate entries only — nothing here writes to the ledger or to
storage; registration and replay validation arrive with the LOGIN_CAPTURE
envelope work. The whitelist gate is applied before any entry leaves this
module, so out-of-scope state is never handed onward.
"""
from __future__ import annotations

import asyncio
from urllib.parse import urlsplit

from capture.cdp_client import CaptureError, CdpCaptureClient  # noqa: F401  (re-export: one import surface for callers)
from capture.scope_filter import cookie_matches_scope, parse_scope, storage_origin_matches

_LOCAL_STORAGE_SNAPSHOT = (
    "(() => { const out = {}; for (let i = 0; i < localStorage.length; i++) {"
    " const k = localStorage.key(i); out[k] = localStorage.getItem(k); } return out; })()"
)


def _origin_of_url(url: str) -> str:
    parts = urlsplit(url)
    if not parts.scheme or not parts.hostname:
        return ""
    host = parts.hostname.lower()
    scheme = parts.scheme.lower()
    default_port = 443 if scheme == "https" else 80
    port = parts.port if parts.port is not None else default_port
    if port == default_port:
        return f"{scheme}://{host}"
    return f"{scheme}://{host}:{port}"


def _cookie_entry(cookie: dict) -> dict:
    expires = cookie.get("expires", -1)
    # CDP reports -1 for session cookies; those must not claim an expiry.
    expires_at = float(expires) if isinstance(expires, (int, float)) and expires and expires > 0 else None
    scheme = "https" if cookie.get("secure") else "http"
    return {
        "kind": "cookie",
        "name": cookie.get("name", ""),
        "value": cookie.get("value", ""),
        "origin": f"{scheme}://{(cookie.get('domain') or '').lstrip('.')}",
        "expires_at": expires_at,
        "http_only": bool(cookie.get("httpOnly")),
    }


# Credential-bearing request headers worth replaying. The family stays narrow on
# purpose: CSRF and tracing headers are single-use or noise, and ``Cookie`` is
# already rebuilt from the cookie entries, so none of those belong here.
_AUTH_HEADER_NAMES = frozenset(
    ("authorization", "proxy-authorization", "x-api-key", "api-key", "x-auth-token", "x-access-token")
)
_MANAGED_HEADER_NAMES = frozenset(("cookie", "host", "content-length", "connection", "transfer-encoding"))
_MAX_HEADER_VALUE_CHARS = 8192
_MAX_HEADER_ENTRIES = 8


def auth_header_entries(headers: dict, origin: str, seen: set[str]) -> list[dict]:
    """Candidates for the observed credential headers of one request.

    ``seen`` carries the lower-case header names already admitted across earlier
    requests, so one token observed on a hundred calls yields one entry. Names are
    admitted at most once with the first value seen: the draft card and the commit
    call both address rows by name, so a second value for the same name would be
    silently overwritten on replay. Header names are validated because they travel
    into a replay map; values holding CR/LF are dropped rather than replayed.
    """
    rows: list[dict] = []
    for raw_name, raw_value in (headers or {}).items():
        name = str(raw_name or "").strip()
        value = str(raw_value if raw_value is not None else "")
        lowered = name.lower()
        if not name or len(name) > 64 or not all(c.isalnum() or c == "-" for c in name):
            continue
        if lowered not in _AUTH_HEADER_NAMES or lowered in _MANAGED_HEADER_NAMES:
            continue
        if not value or len(value) > _MAX_HEADER_VALUE_CHARS or "\n" in value or "\r" in value:
            continue
        if lowered in seen:
            continue
        seen.add(lowered)
        rows.append(
            {
                "kind": "header",
                "name": name,
                "value": value,
                "origin": origin,
                "expires_at": None,
                "http_only": False,
            }
        )
        if len(seen) >= _MAX_HEADER_ENTRIES:
            break
    return rows


async def _capture_async(endpoint: str, scope: list[tuple[str, str, int]], timeout_s: float,
                         header_window_s: float) -> list[dict]:
    async with CdpCaptureClient(endpoint, timeout_s) as client:
        cookies = [
            _cookie_entry(c) for c in await client.read_all_cookies() if cookie_matches_scope(c, scope)
        ]
        entries = list(cookies)
        sessions: list[str] = []
        for target in client.page_targets():
            origin = _origin_of_url(target.get("url", ""))
            if not origin or not storage_origin_matches(origin, scope):
                continue
            session_id = await client.attach_page(target["id"])
            sessions.append(session_id)
            snapshot = await client.evaluate_json(_LOCAL_STORAGE_SNAPSHOT, session_id) or {}
            for name, value in snapshot.items():
                entries.append(
                    {
                        "kind": "local_storage",
                        "name": name,
                        "value": value,
                        "origin": origin,
                        "expires_at": None,
                        "http_only": False,
                    }
                )
        if header_window_s > 0 and sessions:
            entries.extend(await _observed_header_entries(client, sessions, scope, header_window_s))
        return entries


async def _observed_header_entries(client: CdpCaptureClient, sessions: list[str],
                                   scope: list[tuple[str, str, int]], window_s: float) -> list[dict]:
    """Credential headers of requests the page makes during a bounded window.

    The page keeps running on the operator's own browser, so this is a passive
    observation: requests already in flight are seen, none are triggered by the
    capture itself. A browser that stays idle therefore yields no header
    candidates, which is honest — cookies and storage are still captured.
    """
    for session_id in sessions:
        try:
            await client.enable_network(session_id)
        except CaptureError:
            continue
    try:
        observed = await client.drain_request_events(min(window_s, 5.0))
    except CaptureError:
        return []
    rows: list[dict] = []
    seen: set[str] = set()
    for params in observed:
        request = params.get("request") or {}
        origin = _origin_of_url(str(request.get("url") or ""))
        if not origin or not storage_origin_matches(origin, scope):
            continue
        rows.extend(auth_header_entries(request.get("headers") or {}, origin, seen))
        if len(seen) >= _MAX_HEADER_ENTRIES:
            break
    return rows


def capture_candidates(endpoint: str, scope_origins: list[str], *,
                       timeout_s: float = 8.0, header_window_s: float = 2.0) -> list[dict]:
    """Read login-state candidates for the declared origins, fail-closed.

    The scope list is validated before any socket opens (an empty or
    malformed list raises ScopeError and the browser is never connected).
    The debug endpoint string stays in memory for the duration of the pass
    only and the session is always closed afterwards.
    """
    scope = parse_scope(scope_origins)
    return asyncio.run(_capture_async(endpoint, scope, timeout_s, header_window_s))
