"""Keep-alive journey for the login-state ledger: enroll, expiry stop, replay.

Real chain, zero stubs (R3): enabling a row runs the synchronous double
GET pre-check against the slot fixture station door /api/protected -
the material round answers 200 with a fresh HMAC token, the anonymous
round answers 401, so the row enrolls. A login-exempt address (the
frontend origin, public to both rounds) is refused with nothing half-
written. Later the scheduler round replays the row material against the
same door; once the short-lived token has expired
each scan counts one rejection, and the bound lands the
EXPIRED answer: the verified light flips through the shared door
and the per-row switch parks itself with a stop reason naming the
remedy entry points. A single rejected answer is only counted - the row
parks once the consecutive-rejection streak reaches the live bound
(session.keepalive.max-fail-streak), and every counted round stretches
the next due time by the backoff multiplier, so the journey stretches
the pacing anchor past the whole backoff window instead of waiting out
the production cadence. Every round lands one frame (a plain round records
its verdict), so the run list shows the real cadence; the stop frame
stays replayable through the shared process-history base after the user
leaves and re-enters the page (R67 revisit).

Steps touching the row outside the API are limited to the keep-alive
pacing anchor (last_keepalive_at) - a seed-data time column, never a
service mock. Three zero-tolerance checks (4xx/5xx + console error/
warning + browser Issues) close the journey; --headless=new posture
comes from conftest.
"""
import base64
import hashlib
import hmac
import json
import os
import re
import time

import httpx
import psycopg2
import pytest
from run_replay_tail_support import (
    open_replay_tail_window,
    wait_for_rendered_rows,
)
from conftest import (
    MOUNT_BUDGET_MS,
    API_BASE,
    BASE_URL,
    assert_no_errors,
    seed_project,
    slot_port_offset,
    whitelist_expected_reject,
    click_after_mount,
)
from issues_monitor import assert_no_browser_issues
from dialog_geom import gauge_dialog
from playwright.sync_api import expect

KEEPALIVE_JOB_KIND = "login-state-keepalive"
TOKEN_TTL_S = 40
# One scheduler tick per counted round; the pool keeps the scan at this
# resolution and the row's own window decides the production cadence.
SCHEDULER_TICK_S = 60
# Fallbacks mirror the shipped seeds; the live rows win when readable.
DEFAULT_INTERVAL_MINUTES = 10
DEFAULT_MAX_FAIL_STREAK = 6
# The backoff window caps at 4x the interval, plus the id-phase jitter (<60s).
BACKOFF_CAP_MULTIPLIER = 4
ANCHOR_SLACK_MINUTES = 2


def _fixture_origin() -> str:
    """Slot-aware origin of executor/serve_fixtures.py (8899 + slot offset)."""
    return f"http://127.0.0.1:{8899 + slot_port_offset()}"


def _sign_jwt(exp_epoch: int) -> str:
    """HS256 token the fixture station accepts: same secret derivation as
    executor/serve_fixtures.py so the door answers 200 while unexpired and
    401 'token expired' once the exp claim passes."""
    secret = os.environ.get("FIXTURE_LOGIN_JWT_SECRET", "fixture-insecure-secret")

    def seg(obj):
        raw = json.dumps(obj, separators=(",", ":")).encode()
        return base64.urlsafe_b64encode(raw).decode().rstrip("=")

    header = seg({"alg": "HS256", "typ": "JWT"})
    payload = seg({"sub": "ka-journey", "iat": int(time.time()), "exp": exp_epoch})
    signing = f"{header}.{payload}".encode()
    sig = base64.urlsafe_b64encode(
        hmac.new(secret.encode(), signing, hashlib.sha256).digest()
    ).decode().rstrip("=")
    return f"{header}.{payload}.{sig}"


def _dsn():
    from web_element_ledger_kit import dsn
    return dsn()


def _row(id_value: int):
    with psycopg2.connect(_dsn()) as conn, conn.cursor() as cur:
        cur.execute(
            "SELECT keepalive_enabled, keepalive_url, keepalive_interval_minutes,"
            " last_keepalive_verdict,"
            " keepalive_stop_reason, last_keepalive_at, status"
            " FROM tp_login_state WHERE id = %s",
            (id_value,),
        )
        cols = [d.name for d in cur.description]
        one = cur.fetchone()
        return dict(zip(cols, one)) if one else None


def _governance_int(key: str, fallback: int) -> int:
    """Live governance value, falling back to the shipped seed when the row
    is absent or unreadable; the journey never pins a cadence the product
    can be tuned away from."""
    with psycopg2.connect(_dsn()) as conn, conn.cursor() as cur:
        cur.execute("SELECT config_value FROM tp_sys_config WHERE config_key = %s", (key,))
        one = cur.fetchone()
    if not one or one[0] is None:
        return fallback
    try:
        return int(one[0])
    except (TypeError, ValueError):
        return fallback


def _enable(headers: dict, id_value: int, url: str):
    return httpx.patch(
        f"{API_BASE}/session-states/{id_value}/keepalive",
        headers=headers, json={"enabled": True, "url": url, "intervalMinutes": None},
        timeout=60,
    )


@pytest.mark.timeout(1200)
def test_login_state_keepalive_journey(logged_in, collectors, api_client, uniq):
    """Refusal -> enable pre-check -> scheduled round -> EXPIRED
    consecutive-rejection park -> per-row replay with a continuous cursor."""
    page = logged_in
    headers = api_client.headers
    origin = _fixture_origin()
    protected = f"{origin}/api/protected"

    # The door must protect before anything rides on it: anonymous 401.
    try:
        anon = httpx.get(protected, timeout=10)
    except httpx.ConnectError as exc:
        raise AssertionError(
            "fixture station unreachable - start it with the window recipe "
            "(tools/ops/run_login_state_keepalive_e2e_journey_window.sh owns "
            "tp-ka-fixture-slot*) before running this journey"
        ) from exc
    assert anon.status_code == 401, f"door must answer 401 anonymously, got {anon.status_code}"

    pid = seed_project(api_client, uniq, "KAJ", display_name=f"登录态保活{uniq}")  # no-cjk-keep: user-visible refusal label asserted as rendered
    # Clear stale fixture rows left by earlier aborted window runs so the
    # UI leg reads only this run's ledger rows (owned name prefix only).
    with psycopg2.connect(_dsn()) as conn, conn.cursor() as cur:
        cur.execute("DELETE FROM tp_login_state WHERE state_name LIKE 'kaj-%'")
    main_state = None
    try:
        # --- refusal spectrum: a login-exempt address never enrolls, nothing half-writes.
        body = {
            "projectId": pid,
            "stateName": f"kaj-public-{uniq}",
            "kind": "token",
            "credKey": f"kaj_pub_{uniq[:6]}",
            "secret": _sign_jwt(int(time.time()) + TOKEN_TTL_S),
            "accountLabel": f"kaj-pub-{uniq}",
        }
        r = api_client.post("/session-states", json=body)
        assert r.status_code == 200 and r.json().get("code") == "0", r.text[:300]
        public_state = r.json()["data"]
        # The enable pre-check is issued by the backend, not the browser: the
        # preview server binds the IPv4 loopback, so hand the probe an
        # explicit 127.0.0.1 origin instead of a hostname that may resolve v6.
        r = _enable(headers, public_state, BASE_URL.replace("localhost", "127.0.0.1"))
        # Business refusals ride the framework envelope: HTTP 400 with a
        # non-zero code and the remedy text in `msg` (GlobalExceptionHandler).
        assert r.status_code == 400 and r.json().get("code") != "0", (
            f"login-exempt address must be refused: {r.text[:300]}")
        assert r.json().get("message_key") == "sessionState.keepaliveTargetPublic", (
            r.text[:300])
        row = _row(public_state)
        assert row["keepalive_enabled"] in (0, None), (
            f"refusal must not half-write the switch: {row}")
        api_client.delete(f"/session-states/{public_state}")

        # --- enable spectrum: the protected door passes the double pre-check.
        exp_epoch = int(time.time()) + TOKEN_TTL_S
        body["stateName"] = f"kaj-main-{uniq}"
        body["credKey"] = f"kaj_main_{uniq[:6]}"
        body["secret"] = _sign_jwt(exp_epoch)
        body["accountLabel"] = f"kaj-{uniq}"
        r = api_client.post("/session-states", json=body)
        assert r.status_code == 200 and r.json().get("code") == "0", r.text[:300]
        main_state = r.json()["data"]

        r = _enable(headers, main_state, protected)
        assert r.status_code == 200 and r.json().get("code") == "0", (
            f"protected door must pass the double pre-check: {r.text[:300]}")
        row = _row(main_state)
        assert row["keepalive_enabled"] == 1 and row["last_keepalive_verdict"] == "VALID", row
        assert row["keepalive_stop_reason"] is None, row
        status_after_enable = row["status"]

        # Transition-only ledger (ruling D8): the enable frame exists and no
        # plain round has been fired yet.
        runs = api_client.get(f"/session-states/{main_state}/keepalive-runs",
                              params={"limit": 20}).json().get("data") or []
        assert len(runs) == 1, f"enable must land exactly one transition run: {runs}"

        # --- wait for the material to expire, then make the row due by
        # moving ONLY the pacing anchor (seed column, service untouched).
        # The ledger's own expires_at is pushed far into the future at the
        # same moment: the stored material is dead (idle timeout - exactly
        # the scenario keep-alive exists for) while the row metadata still
        # claims validity, so the absolute-expiry zero-outbound skip (the
        # ruling's section 2.2) cannot silently mask this double-stop leg.
        reject_bound = _governance_int("session.keepalive.max-fail-streak",
                                       DEFAULT_MAX_FAIL_STREAK)
        interval_minutes = _governance_int("session.keepalive.interval-minutes",
                                           DEFAULT_INTERVAL_MINUTES)
        anchor_back = (f"{interval_minutes * BACKOFF_CAP_MULTIPLIER + ANCHOR_SLACK_MINUTES}"
                       f" min")
        stop_wait_s = SCHEDULER_TICK_S * (reject_bound + 2) + SCHEDULER_TICK_S

        deadline_expire = exp_epoch + 3
        while time.time() < deadline_expire:
            time.sleep(2)
        with psycopg2.connect(_dsn()) as conn, conn.cursor() as cur:
            cur.execute(
                "UPDATE tp_login_state SET last_keepalive_at = now() - %s::interval, "
                "expires_at = now() + interval '1 day' WHERE id = %s",
                (anchor_back, main_state))

        parked = None
        deadline = time.time() + stop_wait_s
        while time.time() < deadline:
            parked = _row(main_state)
            if parked and parked["keepalive_enabled"] == 0:
                break
            # Every counted rejection stretches the next due time by the
            # backoff multiplier, so the anchor has to sit behind the whole
            # window (4x the interval plus the id-phase jitter). A fixed
            # "fifteen minutes ago" silently stops being due at the first
            # counted round, and the row then waits out the real cadence.
            if parked and parked["keepalive_enabled"] == 1:
                with psycopg2.connect(_dsn()) as conn, conn.cursor() as cur:
                    cur.execute(
                        "UPDATE tp_login_state SET last_keepalive_at = now() - %s::interval "
                        "WHERE id = %s AND keepalive_enabled = 1", (anchor_back, main_state))
            time.sleep(5)
        assert parked and parked["keepalive_enabled"] == 0, (
            f"scheduled round never parked the row within {stop_wait_s}s: {parked}")
        assert parked["last_keepalive_verdict"] == "EXPIRED", parked
        reason = parked["keepalive_stop_reason"] or ""
        assert "重新采集" in reason and "编辑" in reason and "保活" in reason, (  # no-cjk-keep: user-visible refusal label asserted as rendered
            f"stop reason must name the remedy entry points (R63): {reason}")
        assert parked["status"] != status_after_enable, (
            f"EXPIRED must flip the verified light through the shared door: {parked}")

        # --- absolute-expiry negative spectrum (ruling section 2.2): once
        # expires_at has passed, the selection predicate skips the row with
        # zero outbound and zero frames even when the pacing anchor is stale.
        body["stateName"] = f"kaj-abs-{uniq}"
        body["credKey"] = f"kaj_abs_{uniq[:6]}"
        body["secret"] = _sign_jwt(int(time.time()) + TOKEN_TTL_S)
        body["accountLabel"] = f"kaj-abs-{uniq}"
        r = api_client.post("/session-states", json=body)
        assert r.status_code == 200 and r.json().get("code") == "0", r.text[:300]
        abs_state = r.json()["data"]
        try:
            r = _enable(headers, abs_state, protected)
            assert r.status_code == 200 and r.json().get("code") == "0", (
                f"fresh material must pass the pre-check before the skip leg: {r.text[:300]}")
            with psycopg2.connect(_dsn()) as conn, conn.cursor() as cur:
                cur.execute(
                    "UPDATE tp_login_state SET expires_at = now() - interval '1 min', "
                    "last_keepalive_at = now() - interval '15 min' WHERE id = %s",
                    (abs_state,))
            before = _row(abs_state)
            runs_before_skip = api_client.get(f"/session-states/{abs_state}/keepalive-runs",
                                              params={"limit": 50}).json().get("data") or []
            time.sleep(95)  # spans at least one full scheduler tick window
            after = _row(abs_state)
            assert before and after, "skip-leg row vanished before the pacing check"
            assert after["keepalive_enabled"] == 1, (
                f"absolute expiry skips rounds, it never parks the switch: {after}")
            assert after["last_keepalive_at"] == before["last_keepalive_at"], (
                f"round stamped an absolutely-expired row (zero outbound broken): "
                f"{before} -> {after}")
            runs_abs = api_client.get(f"/session-states/{abs_state}/keepalive-runs",
                                      params={"limit": 50}).json().get("data") or []
            assert len(runs_abs) == len(runs_before_skip), (
                f"skipped rounds must write no frames: {runs_before_skip} -> {runs_abs}")
        finally:
            api_client.delete(f"/session-states/{abs_state}")

        # --- frames: enable transition, one frame per plain round, then the stop
        # transition. The newest run is the stop (its frame carries the cause).
        runs = api_client.get(f"/session-states/{main_state}/keepalive-runs",
                              params={"limit": 50}).json().get("data") or []
        assert len(runs) >= 2, f"enable transition plus the stop run expected: {runs}"
        stop_run = runs[0]
        stop_token = stop_run.get("runToken")
        assert stop_token and stop_run.get("eventCount", 0) >= 1, stop_run
        frames = api_client.get(
            f"/session-states/{main_state}/keepalive-events",
            params={"runToken": stop_token, "cursor": 0}).json().get("data") or []
        assert frames and "熔断" in json.dumps(frames, ensure_ascii=False), frames  # no-cjk-keep: user-visible refusal label asserted as rendered

        # --- UI: stopped cell, reopen affordance, EXPIRED verdict tag.
        ledger_url = f"{BASE_URL}/#/login-states?projectId={pid}"
        page.goto(ledger_url, wait_until="domcontentloaded")
        expect(page.locator('[data-test="login-state-page"]')).to_be_visible(timeout=15000)
        rows_sel = '[data-test="login-state-table"] .el-table__row'
        expect(page.locator(rows_sel).first).to_be_visible(timeout=15000)
        expect(page.locator('[data-test="login-state-keepalive-stop"]')).to_be_visible(timeout=15000)
        expect(page.locator('[data-test="login-state-keepalive-reopen"]')).to_be_visible(timeout=15000)
        expect(page.locator('[data-test="login-state-keepalive-verdict"]')).to_contain_text(
            "失效", timeout=15000)  # no-cjk-keep: user-visible refusal label asserted as rendered

        # --- R67 revisit: leave the page entirely, re-enter, replay the stop
        # run through the shared process-history base with a monotonic cursor.
        page.goto(f"{BASE_URL}/#/projects", wait_until="domcontentloaded")
        expect(page.locator(rows_sel)).to_have_count(0, timeout=MOUNT_BUDGET_MS)
        page.goto(ledger_url, wait_until="domcontentloaded")
        expect(page.locator('[data-test="login-state-page"]')).to_be_visible(timeout=15000)

        cursor_reads = []

        def on_request(request):
            m = re.search(r"keepalive-events\?.*cursor=([^&\s]+)", request.url)
            if m:
                cursor_reads.append(m.group(1))

        page.on("request", on_request)
        click_after_mount(page.locator('[data-test="login-state-keepalive-btn"]').first)
        dialog = page.locator('[data-test="login-state-keepalive-dialog"]')
        expect(dialog).to_be_visible(timeout=15000)
        # A stopped row keeps its read door and loses only the write door: the
        # notice names the remedy path while Save stays honestly disabled.
        expect(page.locator('[data-test="login-state-keepalive-locked"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(page.locator('[data-test="login-state-keepalive-save"]')).to_be_disabled()
        page.locator('[data-test="login-state-keepalive-history"]').click()
        history = page.locator('[data-test="run-history-table"]')
        expect(history).to_be_visible(timeout=15000)
        window = open_replay_tail_window(page, stop_token)
        dom_rows = wait_for_rendered_rows(page, window, len(frames))
        assert dom_rows == len(frames), (
            f"replay shows {dom_rows} DOM rows for {len(frames)} stored frames")
        assert cursor_reads, "replay never touched the lazy cursor door"
        numeric = [int(x) for x in cursor_reads if re.fullmatch(r"\d+", x)]
        assert len(numeric) == len(cursor_reads), f"non-numeric cursor leaked: {cursor_reads}"
        assert numeric == sorted(numeric), f"cursor went backwards: {cursor_reads}"
        gauge_dialog(page, '[data-test="login-state-keepalive-dialog"]',
                     "login-state-keepalive-dialog")

        assert_no_errors(collectors, "login-state keep-alive journey")
        assert_no_browser_issues(
            collectors.get("browser_issues", []), "login-state keep-alive journey")
    finally:
        if main_state is not None:
            try:
                httpx.patch(
                    f"{API_BASE}/session-states/{main_state}/keepalive",
                    headers=api_client.headers,
                    json={"enabled": False, "url": None, "intervalMinutes": None},
                    timeout=30,
                )
            finally:
                api_client.delete(f"/session-states/{main_state}")


@pytest.mark.timeout(300)
def test_keepalive_refusal_door_and_disabled_save(logged_in, collectors, api_client, uniq):
    """Every keep-alive refusal points at the door that actually exists, and a
    switch-off save keeps the address the user typed (regression for the
    report of 2026-12-01). No fixture station is involved: every refusal below
    fires before any outbound round, and the save leg runs with the switch off
    (zero outbound by design)."""
    page = logged_in
    headers = api_client.headers
    door_words = ("登录态账本", "保活", "保存")  # no-cjk-keep: user-visible refusal label asserted as rendered

    pid = seed_project(api_client, uniq, "KAR", display_name=f"保活指路{uniq}")  # no-cjk-keep: user-visible refusal label asserted as rendered
    with psycopg2.connect(_dsn()) as conn, conn.cursor() as cur:
        cur.execute("DELETE FROM tp_login_state WHERE state_name LIKE 'kar-%'")
    body = {
        "projectId": pid,
        "stateName": f"kar-door-{uniq}",
        "kind": "token",
        "credKey": f"kar_{uniq[:6]}",
        "secret": _sign_jwt(int(time.time()) + 3600),
        "accountLabel": f"kar-{uniq}",
    }
    r = api_client.post("/session-states", json=body)
    assert r.status_code == 200 and r.json().get("code") == "0", r.text[:300]
    state = r.json()["data"]
    assert_no_errors(collectors, "keep-alive refusal door: create row")

    def refusal(payload, expected_key):
        """Every refusal carries the key that the UI resolves into the real
        door sentence. The raw msg is the English fallback of the keyed error
        contract (the localized text lives in the shared locale bundle), so the
        rendered wording is asserted once through the real dialog below."""
        resp = httpx.patch(
            f"{API_BASE}/session-states/{state}/keepalive",
            headers=headers, json=payload, timeout=60)
        assert resp.status_code == 400 and resp.json().get("code") != "0", resp.text[:300]
        body_json = resp.json()
        assert body_json.get("message_key") == expected_key, (
            f"refusal must carry the keyed door sentence {expected_key!r}: {resp.text[:300]}")

    try:
        # 1) interval out of the allowed range.
        refusal({"enabled": True, "url": "https://example.com/api/me",
                 "intervalMinutes": 1}, "sessionState.keepaliveIntervalOutOfRange")
        # 2) switch-off save with an address that lacks the http(s) scheme -
        #    exactly the leg the report walked (switch off + typed address).
        refusal({"enabled": False, "url": "example.com/api/me",
                 "intervalMinutes": None}, "sessionState.keepaliveAddressInvalid")
        # 3) switch on with no address at all.
        refusal({"enabled": True, "url": None, "intervalMinutes": None},
                "sessionState.keepaliveAddressMissing")
        # 4) target that cannot be reached (nothing listens on port 1).
        refusal({"enabled": True, "url": "http://127.0.0.1:1/api/protected",
                 "intervalMinutes": None}, "sessionState.keepaliveTargetUnreachable")
        # 5) login-exempt target: the preview server answers both rounds 200.
        refusal({"enabled": True, "url": BASE_URL.replace("localhost", "127.0.0.1"),
                 "intervalMinutes": None}, "sessionState.keepaliveTargetPublic")
        row = _row(state)
        assert row["keepalive_enabled"] in (0, None), (
            f"refusals must never half-write the switch: {row}")

        # --- switch-off save keeps the address (the reported data loss).
        addr = "https://example.com/api/other"
        ledger_url = f"{BASE_URL}/#/login-states?projectId={pid}"
        page.goto(ledger_url, wait_until="domcontentloaded")
        # Budget spans the lazy-route boot under a loaded window: a four-worker
        # run with the pacing journey beside it once exceeded a 15s wait, while
        # the same leg needs under 10s alone (isolated rerun 16.74s whole test).
        expect(page.locator('[data-test="login-state-page"]')).to_be_visible(timeout=30000)
        click_after_mount(page.locator('[data-test="login-state-keepalive-btn"]').first)
        dialog = page.locator('[data-test="login-state-keepalive-dialog"]')
        expect(dialog).to_be_visible(timeout=15000)
        # The address field is discoverable by name, not only by placeholder.
        addr_label = page.locator('label[for="login-state-keepalive-url"]')
        expect(addr_label).to_be_visible()
        expect(addr_label).to_contain_text("保活地址")  # no-cjk-keep: user-visible refusal label asserted as rendered
        url_input = page.locator(
            '[data-test="login-state-keepalive-url"] input, input[data-test="login-state-keepalive-url"]').first
        expect(url_input).to_be_editable()
        # The reported leg through the real dialog: switch off plus a typed
        # address without a scheme is refused, and the sentence must name the
        # door the user can actually walk (the phantom edit dialog never
        # carries keep-alive fields).
        url_input.fill("example.com/api/me")
        page.locator('[data-test="login-state-keepalive-save"]').click()
        refusal_toast = page.locator(".el-message--error").last
        expect(refusal_toast).to_be_visible(timeout=15000)
        refusal_text = refusal_toast.inner_text()
        for word in door_words:
            assert word in refusal_text, (
                f"rendered refusal must name the real door word {word!r}: {refusal_text}")
        assert "编辑" not in refusal_text, (  # no-cjk-keep: user-visible refusal label asserted as rendered
            f"rendered refusal points back at the phantom edit door: {refusal_text}")
        assert "http://" in refusal_text, (
            f"rendered refusal lost the address shape guidance: {refusal_text}")
        # That error is the deliberate refusal above, not a defect: drop exactly
        # that exchange (and its one console line) so the zero-tolerance check at
        # the end still guards every other response the page produced.
        dropped = [e for e in collectors["network_4xx"]
                   if e["status"] == 400 and e["url"].endswith(f"/session-states/{state}/keepalive")]
        if dropped:
            collectors["network_4xx"][:] = [e for e in collectors["network_4xx"] if e not in dropped]
            for _ in dropped:
                for idx, console_msg in enumerate(collectors["console_errors"]):
                    if "status of 400" in console_msg:
                        collectors["console_errors"].pop(idx)
                        break
        url_input.fill(addr)
        page.locator(
            '[data-test="login-state-keepalive-interval"] input, input[data-test="login-state-keepalive-interval"]'
        ).first.fill("20")
        page.locator('[data-test="login-state-keepalive-save"]').click()
        expect(page.locator(".el-message--success")).to_contain_text("已保存", timeout=15000)  # no-cjk-keep: user-visible refusal label asserted as rendered
        expect(dialog).to_be_hidden(timeout=15000)
        row = _row(state)
        assert row["keepalive_url"] == addr, (
            f"switch-off save dropped the address: {row}")
        assert row["keepalive_interval_minutes"] == 20, (
            f"switch-off save dropped the interval: {row}")
        assert row["keepalive_enabled"] == 0, (
            f"switch-off save must leave the row parked: {row}")

        # Reopen: the saved address echoes back into the field.
        page.locator('[data-test="login-state-keepalive-btn"]').first.click()
        expect(dialog).to_be_visible(timeout=15000)
        expect(page.locator(
            '[data-test="login-state-keepalive-url"] input, input[data-test="login-state-keepalive-url"]'
        ).first).to_have_value(addr)

        assert_no_errors(collectors, "keep-alive refusal door and disabled save")
        assert_no_browser_issues(
            collectors.get("browser_issues", []),
            "keep-alive refusal door and disabled save")
    finally:
        api_client.delete(f"/session-states/{state}")


@pytest.mark.timeout(240)
def test_keepalive_rule_refusal_speaks_screen_language(logged_in, collectors, api_client, uniq):
    """A bad verdict rule is refused in the reader's language, naming the row.

    The rule document is seeded through the same save door (a valid regex row,
    switch off, zero outbound); the browser then turns that row into an
    unclosed group and saves. The refusal toast must name the offending row
    position, the cause and the fix entry point - in Chinese first, then in
    English after the header language switch, with no CJK residue left in the
    English sentence.
    """
    page = logged_in
    headers = api_client.headers
    pid = seed_project(api_client, uniq, "KRL", display_name=f"判活拒件{uniq}")  # no-cjk-keep: user-visible label asserted as rendered
    body = {
        "projectId": pid,
        "stateName": f"krl-rule-{uniq}",
        "kind": "token",
        "credKey": f"krl_{uniq[:6]}",
        "secret": _sign_jwt(int(time.time()) + 3600),
        "accountLabel": f"krl-{uniq}",
    }
    r = api_client.post("/session-states", json=body)
    assert r.status_code == 200 and r.json().get("code") == "0", r.text[:300]
    state = r.json()["data"]
    # A valid regex row stored through the product door; the browser only edits
    # the expected value, so no select-dropdown choreography is involved.
    seeded_rule = '{"onMatch":"expired","rows":[{"type":"bodyText","op":"regex","expect":"login"}]}'
    r = httpx.patch(
        f"{API_BASE}/session-states/{state}/keepalive", headers=headers,
        json={"enabled": False, "url": None, "intervalMinutes": None,
              "expiryRule": seeded_rule},
        timeout=60)
    assert r.status_code == 200 and r.json().get("code") == "0", r.text[:300]

    ledger_url = f"{BASE_URL}/#/login-states?projectId={pid}"
    dialog = page.locator('[data-test="login-state-keepalive-dialog"]')
    expect_input = page.locator(
        '[data-test="login-state-rule-expect"] input, input[data-test="login-state-rule-expect"]').first

    def open_dialog():
        # The permission snapshot rides /me/permissions asynchronously after the
        # token injection; landing the ledger before it arrives makes the route
        # guard fall back to the dashboard. Retry instead of sleeping blind.
        for attempt in range(4):
            page.goto(ledger_url, wait_until="domcontentloaded")
            try:
                expect(page.locator('[data-test="login-state-page"]')).to_be_visible(timeout=8000)
                break
            except AssertionError:
                if attempt == 3:
                    raise
                page.wait_for_timeout(1500)
        click_after_mount(page.locator('[data-test="login-state-keepalive-btn"]').first)
        expect(dialog).to_be_visible(timeout=15000)
        expect(expect_input).to_have_value("login", timeout=MOUNT_BUDGET_MS)

    def save_bad_regex_and_read_toast():
        expect_input.fill("(")
        page.locator('[data-test="login-state-keepalive-save"]').click()
        toast = page.locator(".el-message--error").last
        expect(toast).to_be_visible(timeout=15000)
        return toast.inner_text()

    try:
        open_dialog()
        zh_text = save_bad_regex_and_read_toast()
        assert "第 1 行" in zh_text, f"zh refusal must name the offending row: {zh_text}"  # no-cjk-keep: user-visible refusal label asserted as rendered
        assert "正则表达式无效" in zh_text, f"zh refusal must name the cause: {zh_text}"  # no-cjk-keep: user-visible refusal label asserted as rendered
        assert "判活规则" in zh_text and "修正" in zh_text, (  # no-cjk-keep: user-visible refusal label asserted as rendered
            f"zh refusal must name the fix entry point: {zh_text}")
        expect(page.locator(".el-message")).to_have_count(0, timeout=MOUNT_BUDGET_MS)
        page.locator('[data-test="login-state-keepalive-cancel"]').click()
        expect(dialog).to_be_hidden(timeout=MOUNT_BUDGET_MS)

        page.locator('[data-test="lang-switch"]').click()
        english = page.locator(".el-dropdown-menu__item:visible").filter(has_text="English").first
        expect(english).to_be_visible(timeout=5000)
        english.click()
        page.wait_for_timeout(500)  # locale store persists; next render carries the header

        open_dialog()
        en_text = save_bad_regex_and_read_toast()
        assert "row 1" in en_text, f"en refusal must name the offending row: {en_text}"
        assert "regular expression is invalid" in en_text, (
            f"en refusal must name the cause: {en_text}")
        assert "Verdict rule" in en_text or "verdict rule" in en_text, (
            f"en refusal must name the fix entry point: {en_text}")
        assert not re.search(r"[\u4e00-\u9fff]", en_text), (
            f"CJK residue in the English refusal sentence: {en_text}")

        assert whitelist_expected_reject(
            collectors, f"/session-states/{state}/keepalive", status=400) == 2, (
            "expected exactly the two deliberate rule refusals")
        assert_no_errors(collectors, "keep-alive rule refusal speaks screen language")
        assert_no_browser_issues(
            collectors.get("browser_issues", []),
            "keep-alive rule refusal speaks screen language")
    finally:
        api_client.delete(f"/session-states/{state}")


@pytest.mark.timeout(300)
def test_keepalive_rule_geometry_trial_guard_and_reopen(logged_in, collectors, api_client, uniq):
    """Close-out of the user-authored verdict rule leftovers. Geometry: the
    rule area and the current-rule preview render across the dialog body (no
    centred narrow column). Guards: the trial door disables honestly while
    the address is empty or a rule row is half-written, and the in-dialog
    sentence names the blocked input (R63). Content: a finished trial's trail
    carries the request line, the masked header, the body marker and the
    response status, never the raw credential. Reopen echo: after saving, the
    stored rule matches what was edited and the reopened dialog shows the
    same rows the database holds."""
    page = logged_in
    headers = api_client.headers
    pid = seed_project(api_client, uniq, "KGR", display_name=f"保活规则{uniq}")  # no-cjk-keep: user-visible label asserted as rendered
    with psycopg2.connect(_dsn()) as conn, conn.cursor() as cur:
        cur.execute("DELETE FROM tp_login_state WHERE state_name LIKE 'kgr-%'")
    # The keep-alive door must be a login-gated resource: the frontend origin
    # serves the same static index.html with or without material, so the
    # server-side pre-check refuses it as public. Use the fixture station's
    # protected door, which answers 200 only with a fresh signed token.
    origin = _fixture_origin()
    door = f"{origin}/api/protected"
    body = {
        "projectId": pid,
        "stateName": f"kgr-rule-{uniq}",
        "kind": "token",
        "credKey": f"kgr_{uniq[:6]}",
        "secret": _sign_jwt(int(time.time()) + 3600),
        "accountLabel": f"kgr-{uniq}",
    }
    r = api_client.post("/session-states", json=body)
    assert r.status_code == 200 and r.json().get("code") == "0", r.text[:300]
    state = r.json()["data"]
    try:
        # The per-row keep-alive door only renders on an enabled row, so the
        # row enters through the real pre-check door (fresh material passes).
        r = _enable(headers, state, door)
        assert r.status_code == 200 and r.json().get("code") == "0", r.text[:300]

        page.goto(f"{BASE_URL}/#/login-states?projectId={pid}", wait_until="domcontentloaded")
        expect(page.locator('[data-test="login-state-page"]')).to_be_visible(timeout=15000)
        token_reads = []

        def _trail_door(req):
            m = re.search(r"probe-events\?.*runToken=([^&\s]+)", req.url)
            if m:
                token_reads.append(m.group(1))

        page.on("request", _trail_door)
        click_after_mount(page.locator('[data-test="login-state-keepalive-btn"]').first)
        dialog = page.locator('[data-test="login-state-keepalive-dialog"]')
        expect(dialog).to_be_visible(timeout=15000)

        # --- leftover 3: rule area + current-rule preview geometry.
        geom = page.evaluate(
            """() => {
              const host = document.querySelector('[data-test="login-state-keepalive-dialog"] .el-dialog__body');
              const preview = document.querySelector('[data-test="login-state-rule-preview"]');
              const item = document.querySelector('[data-test="login-state-rule-rows"] .keepalive-rule-item');
              if (!host || !preview || !item) return null;
              return {
                ratio: preview.getBoundingClientRect().width / host.getBoundingClientRect().width,
                itemWidth: item.getBoundingClientRect().width,
                font: parseFloat(getComputedStyle(item).fontSize) || 14,
              };
            }"""
        )
        assert geom, "rule preview or rule rows missing from the dialog"
        assert geom["ratio"] >= 0.9, f"preview column narrower than 90% of the dialog body: {geom}"
        assert geom["itemWidth"] > 8 * geom["font"], f"rule row box narrower than 8 glyphs: {geom}"

        # --- leftover 4a: empty address blocks the trial with the remedy in
        # plain sight (the row was enabled with the fixture door url first).
        url_input = page.locator(
            '[data-test="login-state-keepalive-url"] input, input[data-test="login-state-keepalive-url"]').first
        expect(url_input).to_have_value(door)
        url_input.fill("")
        test_btn = page.locator('[data-test="login-state-keepalive-test"]')
        blocked = page.locator('[data-test="login-state-keepalive-test-blocked"]')
        expect(test_btn).to_be_disabled()
        expect(blocked).to_contain_text("保活地址")  # no-cjk-keep: rendered remedy wording
        url_input.fill(door)
        expect(test_btn).to_be_enabled()

        # --- leftover 4b: a half-written rule row blocks and names its row.
        expect_input = page.locator(
            '[data-test="login-state-rule-expect"] input, input[data-test="login-state-rule-expect"]').first
        expect(expect_input).to_have_value("401,403")
        expect_input.fill("")
        expect(test_btn).to_be_disabled()
        blocked_text = blocked.inner_text()
        assert "判活规则" in blocked_text, blocked_text  # no-cjk-keep: section named for the user
        assert "1" in blocked_text, f"blocked row position not named: {blocked_text}"
        expect_input.fill("401")
        expect(test_btn).to_be_enabled()

        # --- leftover 4c: POST trial through the real door; the trail behind
        # the drawer must hold request line, masked header, body and response.
        page.locator('[data-test="login-state-keepalive-method"]').click()
        page.locator('.el-select-dropdown:visible .el-select-dropdown__item:has-text("POST")').last.click()
        body_input = page.locator(
            '[data-test="login-state-keepalive-body"] textarea, textarea[data-test="login-state-keepalive-body"]').first
        expect(body_input).to_be_enabled()
        body_input.fill('{"marker":"kgr-body"}')
        test_btn.click()
        expect(page.locator('[data-test="login-state-keepalive-test-verdict"]')).to_be_visible(timeout=90000)
        expect(page.locator('[data-test="task-tail-drawer"]')).to_be_visible(timeout=15000)
        assert token_reads, "trial never read its process trail through the shared door"
        frames = api_client.get(
            f"/session-states/{state}/probe-events",
            params={"runToken": token_reads[0], "cursor": 0}).json().get("data") or []
        trail_text = json.dumps(frames, ensure_ascii=False)
        assert frames, "trial landed no process frames"
        assert "POST" in trail_text, f"request line missing from the trail: {trail_text[:400]}"
        assert "kgr-body" in trail_text, f"request body missing from the trail: {trail_text[:400]}"
        assert re.search(r"\b\d{3}\b", trail_text), f"response status missing from the trail: {trail_text[:400]}"
        raw_secret = body["secret"]
        assert raw_secret not in trail_text, "trail leaked the raw credential"
        assert "Author" in trail_text or "authorization" in trail_text.lower(), (
            f"header section absent from the trail: {trail_text[:400]}")

        # --- leftover 1: save the edited rule, then reopen and read back.
        # POST is a non-idempotent verb, so an empty interval would resolve to
        # the global cadence (10 min) and the server would refuse it below the
        # hot-key floor; the refusal itself, its message key and its zero side
        # effects are asserted at the door in the method/body journey. Here the
        # form is saved with a compliant cadence so the persistence door proves
        # the authored rule landed.
        page.locator(
            '[data-test="login-state-keepalive-interval"] input, '
            'input[data-test="login-state-keepalive-interval"]'
        ).first.fill("30")
        page.locator('[data-test="login-state-keepalive-save"]').click()
        expect(page.locator(".el-message--success")).to_be_visible(timeout=15000)
        expect(dialog).to_be_hidden(timeout=15000)
        with psycopg2.connect(_dsn()) as conn, conn.cursor() as cur:
            cur.execute("SELECT keepalive_expiry_rule::text FROM tp_login_state WHERE id = %s", (state,))
            stored = cur.fetchone()[0]
        assert stored, "switch-off save must persist the edited rule (r2 persistence door)"
        stored_json = json.loads(stored)
        # The server normalizes a comma list into an array when it stores the
        # row, so compare the authored value in its stored shape.
        stored_expect = stored_json["rows"][0]["expect"]
        if isinstance(stored_expect, list):
            stored_expect = ",".join(str(value) for value in stored_expect)
        assert stored_expect == "401", stored
        page.locator('[data-test="login-state-keepalive-btn"]').first.click()
        expect(dialog).to_be_visible(timeout=15000)
        expect(page.locator(
            '[data-test="login-state-rule-expect"] input, input[data-test="login-state-rule-expect"]'
        ).first).to_have_value("401")

        assert_no_errors(collectors, "keep-alive rule geometry, trial guard and reopen")
        assert_no_browser_issues(
            collectors.get("browser_issues", []),
            "keep-alive rule geometry, trial guard and reopen")
    finally:
        try:
            httpx.patch(
                f"{API_BASE}/session-states/{state}/keepalive",
                headers=api_client.headers,
                json={"enabled": False, "url": None, "intervalMinutes": None},
                timeout=30,
            )
        finally:
            api_client.delete(f"/session-states/{state}")
