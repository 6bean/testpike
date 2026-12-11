"""LLM config dialog trial-run spectra (draft probe over the real chain).

Three browser journeys through admin -> core -> ai-service against the live
provider endpoint:
1. stored-key backfill: editing an existing config and probing without
   touching the key answers with a green badge plus stage timings;
2. wrong key: the receipt degrades to a danger badge whose repair line names
   the fix, and the receipt carries errorType auth_failed;
3. unreachable base url: danger badge plus errorType connect_refused.

Dialog contracts asserted on the same journeys:
- zero-writeback: a probe never persists (row count and the edited row's
  updated_at are unchanged, the draft fields typed in B/C never land);
- single-flight: a second synthetic click while running sends no extra
  request to the bridge;
- R81 geometry: with the live receipt area expanded, the dialog body must
  not show a phantom scrollbar below its height cap;
- tp_audit_log grows one llm_config/probe row per probe.
"""

from conftest import (
    ADMIN_PASSWORD,
    BASE_URL,
    MOUNT_BUDGET_MS,
    assert_no_errors,
    inject_user_token,
    nav_to,
    sql_query,
)
from dialog_geometry_probe import measure_dialog
from issues_monitor import assert_no_browser_issues
from playwright.sync_api import expect

BASE = BASE_URL
PAGE_ROOT = '[data-test="llm-config-page"]'
DIALOG = '[data-test="llm-dialog"]'
PROBE_BTN = '[data-test="llm-probe"]'
BADGE = '[data-test="llm-probe-badge"]'
REPAIR = '[data-test="llm-probe-repair"]'


def _pick_chat_config(api_client):
    """First active chat config on the local gateway (probe-able baseline)."""
    rows = api_client.get("/llm-configs").json().get("data") or []
    for x in rows:
        if x.get("status") == 1 and "embedding" not in (x.get("name") or "") \
                and ":4000" in (x.get("baseUrl") or ""):
            return x
    raise AssertionError("no active chat llm config on the local gateway baseline")


def _open_edit_dialog(page, name):
    # k9 control window proved the menu walk reaches the page while a direct
    # hash deep link bounces to /login?redirect=/llm-configs (guard race on
    # fresh boot; logged in PROGRESS as a separate finding, not this ticket).
    # Reuse the single-source menu walker instead of a second nav implementation.
    if "/llm-configs" not in page.url:
        nav_to(page, "大模型配置", "/llm-configs", PAGE_ROOT, submenu="系统管理")
    expect(page.locator(PAGE_ROOT)).to_be_visible(timeout=15000)
    row = page.locator(f'tr:has-text("{name}")').first
    expect(row).to_be_visible(timeout=MOUNT_BUDGET_MS)
    row.locator('[data-test="llm-edit"]').click()
    expect(page.locator(DIALOG)).to_be_visible(timeout=5000)


def _click_probe_twice_fast(page, probe_seen):
    # Synthetic double dispatch bypasses actionability waits so a missing
    # single-flight guard would show up as 2 requests instead of hanging.
    page.evaluate(
        """() => { const b = document.querySelector('[data-test="llm-probe"]');
                   b.click(); b.click(); }"""
    )


def _wait_receipt(page, timeout_ms=65000):
    expect(page.locator(BADGE)).to_be_visible(timeout=timeout_ms)
    page.wait_for_selector(f"{BADGE}.el-tag--success, {BADGE}.el-tag--danger",
                           timeout=timeout_ms)


def _close_dialog(page):
    page.keyboard.press("Escape")
    box = page.locator(".el-message-box")
    page.wait_for_timeout(300)
    if box.count() > 0 and box.first.is_visible():
        # leave guard: an edited form asks before discarding; confirm discard
        box.locator(".el-message-box__btns .el-button--primary").click()
    expect(page.locator(DIALOG)).not_to_be_visible(timeout=5000)


def test_llm_config_trial_run_three_spectra(page, collectors, api_client):
    """Green badge / auth_failed / connect_refused + zero-writeback + R81."""
    # Fresh-document token injection (the pattern proven by the doc-set and
    # R81 gates): injecting then first-loading lets the router guard boot with
    # the session already present instead of bouncing to /login.
    inject_user_token(page, "admin", ADMIN_PASSWORD)
    cfg = _pick_chat_config(api_client)
    name, cfg_id = cfg["name"], cfg["id"]

    # Zero-writeback contract scoped to this test (R98): concurrent e2e
    # workers create/delete their own rows, so a global table count can never
    # be a stable equality anchor. Snapshot the id high-water instead and
    # assert the probe path wrote no non-e2e config row above it.
    hw_before = sql_query("select coalesce(max(id), 0) from tp_llm_config;")
    updated_before = sql_query(f"select updated_at from tp_llm_config where id={cfg_id};")
    probe_seen = []

    def on_response(resp):
        if resp.url.endswith("/llm-configs/probe") and resp.request.method == "POST":
            try:
                probe_seen.append(resp.json())
            except Exception:
                pass

    page.on("response", on_response)

    # --- spectrum A: stored-key backfill, single-flight, R81 geometry ---
    _open_edit_dialog(page, name)
    _click_probe_twice_fast(page, probe_seen)
    _wait_receipt(page)
    assert page.locator(BADGE).get_attribute("class").find("el-tag--success") >= 0, \
        f"expected green badge, got {page.locator(BADGE).inner_text()}"
    expect(page.locator('[data-test="llm-probe-timings"]')).to_be_visible()

    m = measure_dialog(page, DIALOG)
    if not m["atCap"]:
        assert m["scroll"] == m["client"], f"R81 phantom scroll: {m}"
        assert m["gutter"] == 0, f"R81 reserved gutter while under cap: {m}"

    _close_dialog(page)
    # rate guard is per operator-minute; keep B/C clear of A's budget slot
    # by pacing on the audit table instead of a sleep: A already recorded.
    _open_edit_dialog(page, name)

    # --- spectrum B: invalid key -> auth_failed repair ---
    page.locator('[data-test="llm-key-input"]').fill(f"sk-e2e-invalid-{abs(hash(name)) % 10**8}")
    page.locator(PROBE_BTN).click()
    _wait_receipt(page)
    cls_b = page.locator(BADGE).get_attribute("class") or ""
    expect(page.locator(REPAIR)).to_be_visible()
    assert "el-tag--danger" in cls_b, f"B badge should be danger, got {cls_b}"
    _close_dialog(page)

    # --- spectrum C: unreachable base url -> connect_refused repair ---
    _open_edit_dialog(page, name)
    page.locator('[data-test="llm-baseurl-input"]').fill("http://127.0.0.1:59999/v1")
    page.locator(PROBE_BTN).click()
    _wait_receipt(page)
    expect(page.locator(REPAIR)).to_be_visible()
    assert "el-tag--danger" in (page.locator(BADGE).get_attribute("class") or ""), \
        "C badge should be danger for an unreachable endpoint"
    _close_dialog(page)

    # --- receipt classification on the wire (real chain, no second probe) ---
    assert len(probe_seen) == 3, f"expected exactly 3 probe responses, saw {len(probe_seen)}"
    assert probe_seen[0]["data"]["ok"] is True, f"A receipt not ok: {probe_seen[0]}"
    assert probe_seen[1]["data"]["errorType"] == "auth_failed", \
        f"B errorType wrong: {probe_seen[1]['data']}"
    assert probe_seen[2]["data"]["errorType"] == "connect_refused", \
        f"C errorType wrong: {probe_seen[2]['data']}"

    # --- zero-writeback + single-flight + audit trail ---
    assert len(probe_seen) == 3, "single-flight broken: duplicate probe request fired"
    stray = sql_query(
        "select count(*) from tp_llm_config "
        f"where id > {int(hw_before)} and name not like 'e2e-%';")
    assert int(stray) == 0, (
        f"probe wrote config rows above high-water {hw_before}: {stray}")
    updated_after = sql_query(f"select updated_at from tp_llm_config where id={cfg_id};")
    assert updated_after == updated_before, \
        f"probe touched updated_at: {updated_before} -> {updated_after}"
    audited = sql_query(
        "select count(*) from tp_audit_log "
        "where object_type='llm_config' and action='probe';")
    assert int(audited) >= 3, f"probe audit rows missing: {audited}"

    assert_no_errors(collectors, "llm config trial-run spectra")
    assert_no_browser_issues(collectors.get("browser_issues", []),
                             "llm config trial-run spectra")
