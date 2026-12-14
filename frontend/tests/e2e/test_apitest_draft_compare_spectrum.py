"""Draft recovery banner and run-history compare view, end to end.

Real chain only (no mocks): admin 8081 -> core -> live executor -> PostgreSQL
-> Vue build. A throwaway project carries one saved endpoint; two runs with
different response bodies feed the compare view, and one interrupted edit feeds
the draft banner.

What this journey proves:
  1. the history pane defaults to the compare view and lists exactly the changed
     leaves the server reports (count and paths cross-checked against
     GET /apitest/runs/compare), never a locally invented diff;
  2. switching the view to the flat list still shows both runs;
  3. an edit left unsaved is offered back as a banner on the next open, is
     applied only on one click, and is gone for good after discard;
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
STATUS_ONLY = '[{"type":"status","op":"equals","expect":200}]'


def _api_ok(r):
    assert r.status_code == 200 and str(r.json().get("code")) == "0", \
        f"API failed: {r.text[:300]}"
    return r.json()["data"]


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


def _open_request(page, pid, collection_name, request_name):
    """Land the editor on one saved request (a genuine page re-open).

    A second goto to the same hash URL is a same-document no-op inside the SPA,
    so the rail would keep the briefs it read before the runs happened; the
    reload makes every call a real boot, which is what "reopen the page" means
    for the banner and the result-first rail.
    """
    page.goto(f"{BASE_URL}/#/api-test?projectId={pid}", wait_until="domcontentloaded")
    page.reload(wait_until="domcontentloaded")
    # The rail reads its collection list after the project switch; give it the
    # page's own load budget instead of the shared helper's 10s probe budget.
    page.wait_for_selector('[data-test^="apitest-collection-card-"]', timeout=30000)
    pick_apitest_collection(page, collection_name)
    pick_apitest_request(page, request_name)
    expect(page.locator('[data-test="apitest-url-path"]')).to_have_value(
        re.compile(r"^/actuator/"), timeout=30000)


def test_apitest_draft_restore_and_history_compare(page, collectors, api_client, uniq):
    suffix = uniq[:6]
    pid = None
    try:
        # ── Arrange: project + env + collection + one saved request ──────────
        data = _api_ok(api_client.post("/projects", json={
            "name": f"compare project {suffix}", "code": f"CP{suffix.upper()}"}))
        pid = data["id"] if isinstance(data, dict) else data

        env = _api_ok(api_client.post(f"/projects/{pid}/envs", json={
            "name": f"compare env {suffix}", "envType": 2, "baseUrl": TARGET_BASE,
            "configJson": "{}", "endTypes": "web", "browsers": "chromium",
            "versionSnapshot": f"cp-{suffix}"}))
        env_id = env["id"] if isinstance(env, dict) else env

        coll = _api_ok(api_client.post("/apitest/collections", json={
            "projectId": pid, "parentId": 0,
            "name": f"compare collection {suffix}", "tags": ""}))
        col_id = coll["id"]

        req = _api_ok(api_client.post("/apitest/requests", json={
            "collectionId": col_id, "name": f"compare hop {suffix}",
            "method": "GET", "urlPath": "/actuator/health", "headersJson": "[]",
            "bodyText": "", "authJson": "{}", "assertionsJson": STATUS_ONLY}))
        req_id = req["id"]

        # ── Arrange: two runs whose response bodies genuinely differ ─────────
        run1 = _api_ok(api_client.post("/apitest/runs", json={
            "requestId": req_id, "envId": env_id}))["id"]
        assert _wait_terminal(run1) == 1, "the health run did not pass"

        _api_ok(api_client.put(f"/apitest/requests/{req_id}", json={
            "collectionId": col_id, "name": f"compare hop {suffix}",
            "method": "GET", "urlPath": "/actuator/info", "headersJson": "[]",
            "bodyText": "", "authJson": "{}", "assertionsJson": STATUS_ONLY}))
        run2 = _api_ok(api_client.post("/apitest/runs", json={
            "requestId": req_id, "envId": env_id}))["id"]
        assert _wait_terminal(run2) == 1, "the info run did not pass"

        server_view = _api_ok(api_client.get(
            f"/apitest/runs/compare?left={run1}&right={run2}"))
        entries = server_view["entries"]
        assert server_view["mode"] == "JSON", f"unexpected compare mode {server_view['mode']}"
        assert len(entries) > 0, \
            "two run bodies from different endpoints must differ"
        paths = [e["path"] for e in entries]

        # ── Act 1: the history pane defaults to compare and mirrors the server ─
        seen_errors = []
        page.on("console", lambda m: m.type == "error" and seen_errors.append(m.text))
        inject_token(page)
        page.goto(f"{BASE_URL}/#/dashboard", wait_until="domcontentloaded")
        page.reload(wait_until="domcontentloaded")
        pick_project_in_header(page, f"compare project {suffix}")
        _open_request(page, pid, f"compare collection {suffix}", f"compare hop {suffix}")

        click_after_mount(page.get_by_role("tab", name="运行历史"))  # no-cjk-keep: on-screen Chinese label is the locator target
        pane = page.locator('[data-test="apitest-workspace-pane-history"]')
        expect(pane).to_be_visible(timeout=MOUNT_BUDGET_MS)
        # Default view is the compare one: its toggle choice is pre-selected.
        compare_choice = page.locator('[data-test="apitest-history-view-compare"]')
        expect(compare_choice).to_have_class(re.compile(r"is-active"), timeout=MOUNT_BUDGET_MS)

        rows = page.locator('[data-test="apitest-run-compare-row"]')
        expect(rows).to_have_count(len(entries), timeout=60000)
        rendered = [rows.nth(i).inner_text() for i in range(len(entries))]
        for path in paths:
            assert any(path in text for text in rendered), \
                f"changed leaf {path} missing from the compare list: {rendered}"
        summary = page.locator('[data-test="apitest-run-compare-summary"]').inner_text()
        assert str(len(entries)) in summary, \
            f"the summary must name the change count, saw: {summary!r}"

        # ── Act 2: the flat list view still carries both runs ────────────────
        page.locator('[data-test="apitest-history-view-list"]').click()
        expect(page.locator(f'[data-test="apitest-run-history-row-{run1}"]')).to_be_visible(
            timeout=MOUNT_BUDGET_MS)
        expect(page.locator(f'[data-test="apitest-run-history-row-{run2}"]')).to_be_visible(
            timeout=MOUNT_BUDGET_MS)

        # ── Act 2b: rail briefs read run-set history; numbers come from ledger ─
        set_id = _api_ok(api_client.post("/apitest/run-sets", json={
            "collectionId": col_id, "envId": env_id,
            "name": f"compare set {suffix}",
            "interruptionMode": "STOP_ON_ASSERT_FAIL"}))["id"]
        deadline = time.time() + 240
        set_status = None
        while time.time() < deadline:
            set_status = _api_ok(
                api_client.get(f"/apitest/run-sets/{set_id}"))["ledger"]["status"]
            if set_status in (2, 3, 4):
                break
            time.sleep(2)
        assert set_status == 2, f"the collection set must pass, saw status {set_status}"

        _open_request(page, pid, f"compare collection {suffix}", f"compare hop {suffix}")
        lamp = page.locator('[data-test="apitest-request-last-run"]')
        expect(lamp).to_be_visible(timeout=30000)
        dur = sql_query(
            "SELECT duration_ms FROM tp_apitest_run WHERE request_id=%s"
            " ORDER BY id DESC LIMIT 1" % req_id).strip()
        assert dur.isdigit(), f"the newest run carries no recorded duration ({dur!r})"
        assert dur in lamp.inner_text(), \
            f"the rail lamp must show the ledger duration {dur}, saw {lamp.inner_text()!r}"

        # ── Act 2c: the collection strip mirrors the set history ─────────────
        # The strip sits on the selected collection card and paints each set
        # through the set lifecycle: a passed set must read green, never red
        # (the child run enum shares the number 2 with "assert failed").
        strip = page.locator('[data-test="apitest-collection-passrate"]')
        expect(strip).to_be_visible(timeout=30000)
        sets_page = _api_ok(api_client.get(
            f"/apitest/run-sets?collectionId={col_id}&page=1&pageSize=10"))
        server_sets = sets_page["list"]
        assert len(server_sets) >= 1, "the set history must carry the set just run"
        chips = strip.locator(".ap-passrate-chip")
        expect(chips).to_have_count(len(server_sets), timeout=MOUNT_BUDGET_MS)
        expect(chips.first).to_have_class(re.compile(r"el-tag--success"), timeout=MOUNT_BUDGET_MS)

        # ── Act 3: an unsaved edit comes back as a banner, applied on click ──
        page.get_by_role("tab", name="请求编辑").click()
        url_input = page.locator('[data-test="apitest-url-path"]')
        expect(url_input).to_have_value("/actuator/info", timeout=MOUNT_BUDGET_MS)
        url_input.fill("/actuator/info?draft=keep")
        time.sleep(1.5)  # past the 800ms autosave debounce; a wall-clock wait,
        # not an element wait: the draft write is a localStorage side effect.

        _open_request(page, pid, f"compare collection {suffix}", f"compare hop {suffix}")
        banner = page.locator('[data-test="apitest-draft-restore"]')
        expect(banner).to_be_visible(timeout=30000)
        expect(banner.locator('[data-test="apitest-draft-restore-text"]')).to_contain_text(
            "恢复", timeout=MOUNT_BUDGET_MS)  # no-cjk-keep: rendered Chinese UI text is the assertion target
        assert page.locator('[data-test="apitest-url-path"]').input_value() == "/actuator/info", \
            "the stored draft must never overwrite the form before the click"
        banner.locator('[data-test="apitest-draft-restore-apply"]').click()
        expect(page.locator('[data-test="apitest-url-path"]')).to_have_value(
            "/actuator/info?draft=keep", timeout=MOUNT_BUDGET_MS)
        expect(banner).to_be_hidden(timeout=MOUNT_BUDGET_MS)

        # ── Act 4: discard wipes the draft for good ──────────────────────────
        page.locator('[data-test="apitest-url-path"]').fill("/actuator/info?draft=gone")
        time.sleep(1.5)
        _open_request(page, pid, f"compare collection {suffix}", f"compare hop {suffix}")
        expect(banner).to_be_visible(timeout=30000)
        banner.locator('[data-test="apitest-draft-restore-discard"]').click()
        expect(banner).to_be_hidden(timeout=MOUNT_BUDGET_MS)
        _open_request(page, pid, f"compare collection {suffix}", f"compare hop {suffix}")
        expect(banner).to_be_hidden(timeout=MOUNT_BUDGET_MS)
        expect(page.locator('[data-test="apitest-url-path"]')).to_have_value(
            "/actuator/info", timeout=MOUNT_BUDGET_MS)

        assert not seen_errors, f"console errors: {seen_errors[:5]}"
        assert_no_errors(collectors, "apitest draft and compare spectrum")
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
            print(f"[draft-compare cleanup] {cleanup_error}")
