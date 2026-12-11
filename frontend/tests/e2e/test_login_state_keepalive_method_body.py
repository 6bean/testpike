"""Keep-alive request verbs and body templates: live-chain leg plus the browser journey.

Two legs share one fixture station door (executor/serve_fixtures.py):

* ``test_keepalive_method_body_live_chain`` drives the real admin -> core chain
  over HTTP only (no browser, no service stubs): the protected door answers 401
  anonymously and 200 with a fresh HMAC token, the enable pre-check fires two
  outbound requests, a due round lands one more and keeps the verdict VALID.
  Refusals (illegal verb, unresolvable credential reference), the non-idempotent
  interval floor and the GET regression ride the same door.
* ``test_keepalive_method_body_journey`` walks the dialog: pick POST, type a
  ``{{CRED:key}}`` body template, save, reopen and read both fields back, enable
  (pre-check), read the verb suffix on the ledger row and the double-send notice,
  then let the short-lived token die so the round parks the row (light + switch +
  reason naming the remedy entry points).

Only the pacing anchor (``last_keepalive_at``) - a seed-data time column - is
written outside the API; no service is mocked (R3).
"""
import os
import time

import httpx
import psycopg2
import pytest
from conftest import (
    API_BASE,
    BASE_URL,
    assert_no_errors,
    fixture_station_access_log,
    require_fixture_station_log,
    seed_project,
    slot_port_offset,
    MOUNT_BUDGET_MS,
    click_after_mount,
)
from issues_monitor import assert_no_browser_issues
from keepalive_support import sign_fixture_token
from playwright.sync_api import expect

SHORT_TTL_S = 40
LONG_TTL_S = 600


def _fixture_origin() -> str:
    return f"http://127.0.0.1:{8899 + slot_port_offset()}"


def _protected() -> str:
    return f"{_fixture_origin()}/api/protected"


def _sign_jwt(exp_epoch: int) -> str:
    return sign_fixture_token(exp_epoch, "ka-method")


def _dsn():
    from web_element_ledger_kit import dsn
    return dsn()


def _row(id_value: int):
    with psycopg2.connect(_dsn()) as conn, conn.cursor() as cur:
        cur.execute(
            "SELECT keepalive_enabled, keepalive_url, keepalive_interval_minutes,"
            " keepalive_method, keepalive_body_template, last_keepalive_verdict,"
            " keepalive_stop_reason, last_keepalive_at, status"
            " FROM tp_login_state WHERE id = %s",
            (id_value,),
        )
        cols = [d.name for d in cur.description]
        one = cur.fetchone()
        return dict(zip(cols, one)) if one else None


def _enable(headers: dict, id_value: int, url: str, *, method=None,
            body_template=None, interval=None):
    payload = {"enabled": True, "url": url, "intervalMinutes": interval}
    if method is not None:
        payload["method"] = method
    if body_template is not None:
        payload["bodyTemplate"] = body_template
    return httpx.patch(
        f"{API_BASE}/session-states/{id_value}/keepalive",
        headers=headers, json=payload, timeout=60,
    )


def _fixture_log_path() -> str:
    # Single source with the launcher redirect (fixture_station_access_log);
    # TP_KA_FIXTURE_LOG stays as a local-debug override only.
    return os.environ.get("TP_KA_FIXTURE_LOG") or fixture_station_access_log()


def _keep_row_due(state_id: int, forward_expiry: bool = False) -> None:
    """Roll the pacing anchor back past the widest possible due window.

    Every counted round re-anchors ``last_keepalive_at`` and widens its own
    due window (effective interval x backoff multiplier, 4x cap, plus the
    <60s id-phase jitter), so one roll-back makes exactly one round due.
    The bound stop needs ``session.keepalive.max-fail-streak`` consecutive
    rejected rounds, so the roll-back is re-applied until the row parks.
    Roll-back amount = row interval x 4 + 2 min jitter margin, read from
    the row itself (the floor is already honoured by the enable path).
    ``expires_at`` moves forward on purpose: a declared-alive row with dead
    material forces the round to really dial instead of being skipped.
    """
    row = _row(state_id)
    interval = max(int((row or {}).get("keepalive_interval_minutes") or 30), 1)
    mins = interval * 4 + 2
    with psycopg2.connect(_dsn()) as conn, conn.cursor() as cur:
        cur.execute(
            "UPDATE tp_login_state SET last_keepalive_at = now()"
            " - make_interval(mins => %s)"
            + (", expires_at = now() + interval '1 day'" if forward_expiry else "")
            + " WHERE id = %s",
            (mins, state_id),
        )


def _verb_count(verb: str) -> int:
    """Access-log lines the fixture station wrote for one verb on the door."""
    path = _fixture_log_path()
    try:
        with open(path, encoding="utf-8", errors="ignore") as handle:
            return sum(
                1 for line in handle
                if f"{verb} /api/protected" in line and " 200" in line
            )
    except FileNotFoundError:
        return 0


def _verb_hits(verb: str) -> int:
    """Access-log lines the fixture station wrote for one verb, any status.

    The enable pre-check is one material call (200) plus one anonymous call
    (401), so the outbound proof must count both; status-specific counts stay
    in ``_verb_count`` for the round assertions."""
    path = _fixture_log_path()
    try:
        with open(path, encoding="utf-8", errors="ignore") as handle:
            return sum(1 for line in handle if f"{verb} /api/protected" in line)
    except FileNotFoundError:
        return 0


def _create_state(api_client, pid: int, name: str, cred_key: str, ttl_s: int) -> int:
    body = {
        "projectId": pid,
        "stateName": name,
        "kind": "token",
        "credKey": cred_key,
        "secret": _sign_jwt(int(time.time()) + ttl_s),
        "accountLabel": name,
    }
    r = api_client.post("/session-states", json=body)
    assert r.status_code == 200 and r.json().get("code") == "0", r.text[:300]
    return r.json()["data"]


@pytest.mark.timeout(300)
def test_keepalive_method_body_live_chain(api_client, uniq):
    """Request verb + body template over the real chain; door counts are read
    from the fixture station access log, so a leg that never left the process
    cannot pass."""
    headers = api_client.headers
    protected = _protected()

    # The counter channel is only trustworthy if a known request actually
    # lands in it: probe first (P18 - a dead log must not fold into zero
    # counts and a later confusing 0 -> 0 assertion failure).
    require_fixture_station_log()
    probe_before = _verb_hits("POST")
    anon = httpx.post(protected, content=b'{"probe":"anon"}',
                      headers={"Content-Type": "application/json"}, timeout=10)
    assert anon.status_code == 401, f"protected door must refuse anonymously: {anon.status_code}"
    channel_live = False
    channel_deadline = time.time() + 15
    while time.time() < channel_deadline:
        if _verb_hits("POST") > probe_before:
            channel_live = True
            break
        time.sleep(1)
    assert channel_live, (
        "the anonymous probe answered 401 but no line reached the access log at "
        f"{_fixture_log_path()}: the door-traffic counter channel is dead; check "
        "the tp-fixture-station unit is the process serving the door")

    pid = seed_project(api_client, uniq, "KAM", display_name=f"登录态保活方法{uniq}")  # no-cjk-keep: user-visible label asserted as rendered
    marker = f"kam-{uniq}"
    with psycopg2.connect(_dsn()) as conn, conn.cursor() as cur:
        cur.execute("DELETE FROM tp_login_state WHERE state_name LIKE 'kam-%'")

    post_cred = f"kam_post_{uniq[:6]}"
    post_state = _create_state(api_client, pid, f"kam-post-{uniq}", post_cred, LONG_TTL_S)
    get_state = _create_state(api_client, pid, f"kam-get-{uniq}", f"kam_get_{uniq[:6]}", LONG_TTL_S)
    bad_state = _create_state(api_client, pid, f"kam-bad-{uniq}", f"kam_bad_{uniq[:6]}", LONG_TTL_S)
    try:
        # --- refusals land before any outbound: illegal verb, unresolvable key.
        r = _enable(headers, bad_state, protected, method="TRACE")
        assert r.status_code == 400 and r.json().get("code") != "0", r.text[:300]
        assert "TRACE" in r.text or r.json().get("message_key"), r.text[:300]

        r = _enable(headers, bad_state, protected, method="POST",
                    body_template='{"probe":"{{CRED:absent_key}}"}')
        assert r.status_code == 400 and r.json().get("code") != "0", r.text[:300]
        assert r.json().get("message_key"), r.text[:300]
        row = _row(bad_state)
        assert row["keepalive_enabled"] in (0, None), f"refusal half-wrote the switch: {row}"

        # --- POST below the non-idempotent floor: refused before any outbound,
        #     and the refusal writes nothing (the row stays off).
        template = '{"probe":"{{CRED:' + post_cred + '}}","marker":"' + marker + '"}'
        before_floor = _verb_count("POST")
        r = _enable(headers, post_state, protected, method="POST",
                    body_template=template, interval=5)
        assert r.status_code == 400 and r.json().get("code") != "0", r.text[:300]
        assert r.json().get("message_key") == "sessionState.keepaliveIntervalBelowFloor", (
            r.text[:300])
        assert _verb_count("POST") == before_floor, (
            "a floor refusal must not reach the door")
        row = _row(post_state)
        assert row is not None and row["keepalive_enabled"] in (0, None), (
            f"a floor refusal half-wrote the switch: {row}")

        # --- POST at the floor: template stays a template in the row, the
        #     pre-check fires twice on the door.
        before_post = _verb_hits("POST")
        r = _enable(headers, post_state, protected, method="POST",
                    body_template=template, interval=30)
        assert r.status_code == 200 and r.json().get("code") == "0", r.text[:300]
        row = _row(post_state)
        assert row["keepalive_method"] == "POST", row
        assert row["keepalive_body_template"] == template, row
        assert "{{CRED:" in (row["keepalive_body_template"] or ""), (
            f"the row must keep the template, never assembled material: {row}")
        assert row["last_keepalive_verdict"] == "VALID", row
        assert (row["keepalive_interval_minutes"] or 0) >= 30, (
            f"non-idempotent verbs must honour the interval floor: {row}")
        after_post = _verb_hits("POST")
        assert after_post - before_post >= 2, (
            f"enable must fire the double pre-check on the door: {before_post} -> {after_post}")

        # --- bare round: one more material POST, verdict holds.
        with psycopg2.connect(_dsn()) as conn, conn.cursor() as cur:
            cur.execute(
                "UPDATE tp_login_state SET last_keepalive_at = now() - interval '45 min'"
                " WHERE id = %s", (post_state,))
        deadline = time.time() + 240
        rounded = False
        material_before = _verb_count("POST")
        while time.time() < deadline:
            if _verb_count("POST") > material_before:
                rounded = True
                break
            time.sleep(5)
        assert rounded, "the due round never reached the door"
        row = _row(post_state)
        assert row["keepalive_enabled"] == 1 and row["last_keepalive_verdict"] == "VALID", (
            f"a protected 200 round must keep the row enrolled: {row}")

        # --- GET regression: same door, nothing carries a body.
        before_get = _verb_hits("GET")
        r = _enable(headers, get_state, protected, method="GET", interval=5)
        assert r.status_code == 200 and r.json().get("code") == "0", r.text[:300]
        row = _row(get_state)
        assert row["keepalive_method"] == "GET", row
        assert not (row["keepalive_body_template"] or ""), row
        assert row["last_keepalive_verdict"] == "VALID", row
        assert _verb_hits("GET") - before_get >= 2, "the GET double pre-check regressed"
    finally:
        for state_id in (post_state, get_state, bad_state):
            try:
                httpx.patch(f"{API_BASE}/session-states/{state_id}/keepalive",
                            headers=headers,
                            json={"enabled": False, "url": None, "intervalMinutes": None},
                            timeout=30)
            finally:
                api_client.delete(f"/session-states/{state_id}")


@pytest.mark.timeout(900)
def test_keepalive_method_body_journey(logged_in, collectors, api_client, uniq):
    """Dialog: POST + body template persisted and read back, verb suffix on the
    list row, double-send notice visible, then an expired token parks the row."""
    page = logged_in
    origin = _fixture_origin()
    protected = _protected()
    pid = seed_project(api_client, uniq, "KAB", display_name=f"登录态保活体{uniq}")  # no-cjk-keep: user-visible label asserted as rendered
    with psycopg2.connect(_dsn()) as conn, conn.cursor() as cur:
        cur.execute("DELETE FROM tp_login_state WHERE state_name LIKE 'kab-%'")

    exp_epoch = int(time.time()) + SHORT_TTL_S
    kab_cred = f"kab_{uniq[:6]}"
    state_id = _create_state(api_client, pid, f"kab-{uniq}", kab_cred, SHORT_TTL_S)
    template = '{"probe":"{{CRED:' + kab_cred + '}}"}'
    try:
        ledger_url = f"{BASE_URL}/#/login-states?projectId={pid}"
        page.goto(ledger_url, wait_until="domcontentloaded")
        expect(page.locator('[data-test="login-state-page"]')).to_be_visible(timeout=15000)
        rows_sel = '[data-test="login-state-table"] .el-table__row'
        expect(page.locator(rows_sel).first).to_be_visible(timeout=15000)
        click_after_mount(page.locator('[data-test="login-state-keepalive-btn"]').first)
        dialog = page.locator('[data-test="login-state-keepalive-dialog"]')
        expect(dialog).to_be_visible(timeout=15000)

        # GET is the default and the body input is honestly disabled until the
        # verb carries one; picking POST reveals both the input and the notice.
        method_select = page.locator('[data-test="login-state-keepalive-method"]')
        expect(method_select).to_be_visible(timeout=MOUNT_BUDGET_MS)
        body_input = page.locator('[data-test="login-state-keepalive-body"] textarea,'
                                  ' textarea[data-test="login-state-keepalive-body"]').first
        expect(body_input).to_be_disabled(timeout=MOUNT_BUDGET_MS)
        expect(page.locator('[data-test="login-state-keepalive-side-effect"]')).to_have_count(0)

        method_select.click()
        page.locator('.el-select-dropdown__item').filter(has_text="POST").first.click()
        expect(page.locator('[data-test="login-state-keepalive-side-effect"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
        notice = page.locator('[data-test="login-state-keepalive-side-effect"]')
        expect(notice).to_contain_text("POST", timeout=MOUNT_BUDGET_MS)

        page.locator('[data-test="login-state-keepalive-url"] input,'
                     ' input[data-test="login-state-keepalive-url"]').first.fill(protected)
        body_input.fill(template)
        # The save path runs the same floor check as the enable path, so a POST
        # row carries the floor interval even while the switch stays off.
        page.locator('[data-test="login-state-keepalive-interval"] input,'
                     ' input[data-test="login-state-keepalive-interval"]').first.fill("30")
        page.locator('[data-test="login-state-keepalive-save"]').click()
        # Saving with the switch off persists all three fields without outbound.
        saved = None
        for _ in range(30):
            saved = _row(state_id)
            if saved and saved["keepalive_method"] == "POST" and saved["keepalive_body_template"]:
                break
            time.sleep(1)
        assert saved and saved["keepalive_method"] == "POST", f"save dropped the verb: {saved}"
        assert saved["keepalive_body_template"] == template, saved
        assert saved["keepalive_url"] == protected, saved
        assert saved["keepalive_enabled"] in (0, None), saved

        # Reopen: both fields come back as stored.
        page.locator('[data-test="login-state-keepalive-btn"]').first.click()
        expect(dialog).to_be_visible(timeout=15000)
        expect(page.locator('[data-test="login-state-keepalive-side-effect"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(body_input).to_have_value(template, timeout=MOUNT_BUDGET_MS)
        expect(method_select).to_contain_text("POST", timeout=MOUNT_BUDGET_MS)

        # Turn it on: a POST row must meet the non-idempotent floor first, so the
        # interval is raised to it, then the pre-check runs against the door.
        page.locator('[data-test="login-state-keepalive-interval"] input,'
                     ' input[data-test="login-state-keepalive-interval"]').first.fill("30")
        page.locator('[data-test="login-state-keepalive-switch"]').click()
        save_btn = page.locator('[data-test="login-state-keepalive-save"]')
        save_btn.click()
        enrolled = None
        for _ in range(60):
            enrolled = _row(state_id)
            if enrolled and enrolled["keepalive_enabled"] == 1:
                break
            time.sleep(1)
        assert enrolled and enrolled["keepalive_enabled"] == 1, f"enable never landed: {enrolled}"
        assert enrolled["last_keepalive_verdict"] == "VALID", enrolled

        # The ledger row carries the verb suffix on its keep-alive label.
        expect(page.locator(rows_sel).first).to_contain_text("POST", timeout=15000)

        # Let the material die, then keep the row due by moving only the
        # anchor: one rejection is evidence, not a stop - the bound stop
        # parks the row after session.keepalive.max-fail-streak consecutive
        # rejected rounds, and every counted round re-anchors its own
        # backoff window, so the roll-back must be re-applied each poll.
        while time.time() < exp_epoch + 3:
            time.sleep(2)
        _keep_row_due(state_id, forward_expiry=True)
        parked = None
        deadline = time.time() + 660
        while time.time() < deadline:
            parked = _row(state_id)
            if parked and parked["keepalive_enabled"] == 0:
                break
            _keep_row_due(state_id)
            time.sleep(5)
        assert parked and parked["keepalive_enabled"] == 0, (
            f"expired POST rounds never reached the bound stop: {parked}")
        reason = parked["keepalive_stop_reason"] or ""
        assert "重新采集" in reason and "编辑" in reason and "保活" in reason, (  # no-cjk-keep: user-visible remedy label asserted as rendered
            f"stop reason must name the remedy entry points (R63): {reason}")

        page.reload(wait_until="domcontentloaded")
        expect(page.locator('[data-test="login-state-keepalive-stop"]')).to_be_visible(timeout=15000)
        expect(page.locator('[data-test="login-state-keepalive-reopen"]')).to_be_visible(timeout=15000)

        assert_no_errors(collectors, "login-state keep-alive method journey")
        assert_no_browser_issues(
            collectors.get("browser_issues", []), "login-state keep-alive method journey")
    finally:
        try:
            httpx.patch(f"{API_BASE}/session-states/{state_id}/keepalive",
                        headers=api_client.headers,
                        json={"enabled": False, "url": None, "intervalMinutes": None},
                        timeout=30)
        finally:
            api_client.delete(f"/session-states/{state_id}")
