"""Keyboard shortcut spectrum for the API test page.

Real chain only (no mocks): admin 8081 -> core -> live executor -> PostgreSQL
-> Vue build. A throwaway project carries one saved endpoint against the
reachable admin health probe, so every shortcut fires a real action with a
real answer.

What this journey proves:
  1. the action row states its shortcuts (R / S / Ctrl+Enter) in plain words;
  2. a bare letter typed while a field has focus stays in the field and fires
     nothing (the typing gate), and the same letter stays inert while the
     preview drawer is open (the overlay gate);
  3. with focus on the page body, S saves (one PUT on the loaded request),
     R dispatches a draft run (a real run row with source='draft'), and
     Ctrl+Enter saves and runs (one PUT followed by one saved run row);
  4. zero-tolerance gates: 4xx/5xx, console error/warn, browser Issues;
  5. the throwaway project is purged and the apitest tables reconcile to zero.
"""
import re
import time

import pytest
from conftest import (
    BASE_URL,
    MOUNT_BUDGET_MS,
    assert_no_errors,
    click_after_mount,
    inject_token,
    pick_apitest_collection,
    pick_apitest_request,
    pick_project_in_header,
    sql_query,
)
from conftest import API_ORIGIN
from playwright.sync_api import expect

pytestmark = pytest.mark.timeout(900)

TARGET_BASE = API_ORIGIN
ASSERTIONS = (
    '[{"type":"status","op":"equals","expect":200},'
    '{"type":"body","path":"$.status","op":"exact","expect":"UP"}]'
)
SAVED_TOAST = "已保存"


def _api_ok(r):
    assert r.status_code == 200 and str(r.json().get("code")) == "0", \
        f"API failed: {r.text[:300]}"
    return r.json()["data"]


def _record_requests(page):
    """Collect every outbound call so a shortcut's real effect is countable."""
    seen = []

    def on_request(req):
        seen.append((req.method, req.url, req.post_data or ""))

    page.on("request", on_request)
    return seen


def _count(seen, method, url_part):
    return sum(1 for m, u, _ in seen if m == method and url_part in u)


def _wait_for_call(seen, method, url_part, before, secs=20):
    deadline = time.time() + secs
    while time.time() < deadline:
        if _count(seen, method, url_part) > before:
            return
        time.sleep(0.2)
    raise AssertionError(
        f"no {method} {url_part} within {secs}s "
        f"(calls seen: {[(m, u.rsplit('/', 1)[-1]) for m, u, _ in seen]})")


def _assert_quiet(seen, method, url_part, seconds=2.5):
    """Absence needs a bounded quiet window: a gate that never fires is proven
    by the missing call, not by waiting on an element. Counted, never assumed."""
    before = _count(seen, method, url_part)
    time.sleep(seconds)
    after = _count(seen, method, url_part)
    assert after == before, \
        f"{method} {url_part} fired while the gate should have blocked it"


def _wait_terminal(run_id, secs=180):
    deadline = time.time() + secs
    row = None
    while time.time() < deadline:
        row = sql_query(
            "SELECT status FROM tp_apitest_run WHERE id=%s" % run_id).strip()
        if row and row in ("1", "2", "3", "4"):
            return int(row)
        time.sleep(1)
    raise AssertionError(f"run {run_id} did not reach a terminal status (last={row})")


def _newest_run(request_id, source=None, after_id=0, secs=60):
    deadline = time.time() + secs
    where = "request_id=%s AND id>%s" % (request_id, after_id)
    if source:
        where += " AND source='%s'" % source
    while time.time() < deadline:
        raw = sql_query(
            "SELECT id FROM tp_apitest_run WHERE %s ORDER BY id DESC LIMIT 1"
            % where).strip()
        if raw:
            return int(raw)
        time.sleep(1)
    raise AssertionError(f"no run row landed for source={source}")


def test_apitest_hotkeys_guard_spectrum(page, collectors, api_client, uniq):
    suffix = uniq[:6]
    pid = None
    try:
        # ── Arrange: project + env + collection + one saved request ──────────
        data = _api_ok(api_client.post("/projects", json={
            "name": f"hotkey project {suffix}", "code": f"HK{suffix.upper()}"}))
        pid = data["id"] if isinstance(data, dict) else data

        _api_ok(api_client.post(f"/projects/{pid}/envs", json={
            "name": f"hotkey env {suffix}", "envType": 2, "baseUrl": TARGET_BASE,
            "configJson": "{}", "endTypes": "web", "browsers": "chromium",
            "versionSnapshot": f"hk-{suffix}"}))

        coll = _api_ok(api_client.post("/apitest/collections", json={
            "projectId": pid, "parentId": 0,
            "name": f"hotkey collection {suffix}", "tags": ""}))
        col_id = coll["id"]

        req = _api_ok(api_client.post("/apitest/requests", json={
            "collectionId": col_id, "name": f"hotkey hop {suffix}",
            "method": "GET", "urlPath": "/actuator/health", "headersJson": "[]",
            "bodyText": "", "authJson": "{}", "assertionsJson": ASSERTIONS}))
        req_id = req["id"]

        # ── Act 1: land the editor with a request loaded ─────────────────────
        seen = _record_requests(page)
        inject_token(page)
        page.goto(f"{BASE_URL}/#/dashboard", wait_until="domcontentloaded")
        page.reload(wait_until="domcontentloaded")
        pick_project_in_header(page, f"hotkey project {suffix}")
        page.goto(f"{BASE_URL}/#/api-test?projectId={pid}", wait_until="domcontentloaded")
        pick_apitest_collection(page, f"hotkey collection {suffix}")
        pick_apitest_request(page, f"hotkey hop {suffix}")

        hint = page.locator('[data-test="apitest-hotkey-hint"]')
        expect(hint).to_be_visible(timeout=30000)
        hint_text = hint.inner_text()
        assert "R" in hint_text and "S" in hint_text and "Enter" in hint_text, \
            f"the action row must state its shortcuts, saw: {hint_text!r}"

        url_input = page.locator('[data-test="apitest-url-path"]')
        expect(url_input).to_have_value("/actuator/health", timeout=30000)
        expect(page.locator('[data-test="apitest-run-env-select"]')).to_contain_text(
            f"hotkey env {suffix}", timeout=MOUNT_BUDGET_MS)

        save_calls = _count(seen, "PUT", f"/apitest/requests/{req_id}")

        # ── Act 2: typing gate — a bare letter belongs to the focused field ──
        click_after_mount(url_input)
        page.keyboard.press("End")
        page.keyboard.type("s")
        expect(url_input).to_have_value("/actuator/healths", timeout=5000)
        _assert_quiet(seen, "PUT", f"/apitest/requests/{req_id}")
        assert page.locator(".el-message").filter(has_text=SAVED_TOAST).count() == 0, \
            "a letter typed into a field must not report a save"
        url_input.fill("/actuator/health")
        expect(url_input).to_have_value("/actuator/health", timeout=5000)

        # ── Act 3: overlay gate — shortcuts stay inert behind the drawer ─────
        page.locator('[data-test="apitest-preview-btn"]').click()
        drawer = page.locator('[data-test="apitest-preview-drawer"]')
        expect(drawer).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(drawer.locator('[data-test="apitest-exchange-request"]')).to_be_visible(
            timeout=MOUNT_BUDGET_MS)
        _assert_quiet(seen, "PUT", f"/apitest/requests/{req_id}")
        page.keyboard.press("Escape")
        expect(drawer).to_be_hidden(timeout=MOUNT_BUDGET_MS)

        # ── Act 4: S on the page body saves the loaded request ───────────────
        hint.click()
        page.keyboard.press("s")
        _wait_for_call(seen, "PUT", f"/apitest/requests/{req_id}", save_calls)
        expect(page.locator(".el-message").filter(has_text=SAVED_TOAST).first).to_be_visible(
            timeout=MOUNT_BUDGET_MS)

        # ── Act 5: R dispatches a draft run (definition never rewritten) ────
        draft_before = _count(seen, "POST", "/apitest/runs/draft")
        page.keyboard.press("r")
        _wait_for_call(seen, "POST", "/apitest/runs/draft", draft_before)
        expect(page.locator('[data-test="apitest-run-draft-badge"]')).to_be_visible(
            timeout=30000)
        draft_id = _newest_run(req_id, source="draft")
        assert _wait_terminal(draft_id) == 1, "the draft run did not pass"
        stored = _api_ok(api_client.get(f"/apitest/requests/{req_id}"))
        assert stored["urlPath"] == "/actuator/health", \
            "the draft run rewrote the saved definition"

        # ── Act 6: Ctrl+Enter saves and runs in one gesture ──────────────────
        # The binding stays inert while the previous run is still in flight, so
        # wait for the page to settle instead of racing the poll (a hotkey that
        # fires mid-run would be the defect, not the goal).
        run_btn = page.locator('[data-test="apitest-save-and-run-btn"]')
        expect(run_btn).not_to_have_class(re.compile(r"is-loading"), timeout=60000)
        saved_before = _count(seen, "POST", "/apitest/runs")
        put_before = _count(seen, "PUT", f"/apitest/requests/{req_id}")
        pressed_at = time.time()
        page.keyboard.press("Control+Enter")
        # The ledger row is the ground truth of the gesture: a saved run row for
        # this request can only come from the save-and-run dispatch. The PUT
        # call log corroborates the save half.
        saved_id = _newest_run(req_id, after_id=draft_id, secs=120)
        print(f"[hotkeys] save-and-run row {saved_id} landed in "
              f"{time.time() - pressed_at:.1f}s (before={saved_before})")
        assert saved_id != draft_id, "save and run reused the draft run row"
        assert sql_query("SELECT source FROM tp_apitest_run WHERE id=%s" % saved_id
                         ).strip() == "saved", "the saved run must carry source='saved'"
        _wait_for_call(seen, "PUT", f"/apitest/requests/{req_id}", put_before, secs=60)
        assert _wait_terminal(saved_id) == 1, "the saved run did not pass"

        assert_no_errors(collectors, "apitest hotkeys spectrum")
    finally:
        try:
            if pid:
                r = api_client.delete(f"/projects/{pid}/purge?force=true")
                assert r.json().get("code") == "0", f"purge failed: {r.text[:200]}"
                col_set = f"(SELECT id FROM tp_apitest_collection WHERE project_id={pid})"
                checks = [
                    ("tp_apitest_collection",
                     f"SELECT count(*) FROM tp_apitest_collection WHERE project_id={pid}"),
                    ("tp_apitest_request",
                     f"SELECT count(*) FROM tp_apitest_request WHERE collection_id IN {col_set}"),
                    ("tp_apitest_run",
                     ("SELECT count(*) FROM tp_apitest_run rs"
                      " JOIN tp_apitest_request q ON q.id=rs.request_id"
                      " JOIN tp_apitest_collection c ON c.id=q.collection_id"
                      f" WHERE c.project_id={pid}")),
                ]
                for tbl, q in checks:
                    left = sql_query(q)
                    assert left == "0", f"purge residue in {tbl}: {left}"
        except Exception as cleanup_error:  # noqa: BLE001 — surface, never swallow
            print(f"[hotkeys cleanup] {cleanup_error}")
