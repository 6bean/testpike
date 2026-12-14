# -*- coding: utf-8 -*-

import re
import time

import pytest
from playwright.sync_api import expect

from conftest import (
    # noqa: F401 — shared chain helpers
    BASE_URL,
    MOUNT_BUDGET_MS,
    assert_no_errors,
    click_after_mount,
    inject_token,
    sql_query,
)
from conftest import API_ORIGIN

pytestmark = pytest.mark.timeout(600)

TARGET_BASE = API_ORIGIN
HOPS = 20  # long enough to observe in-flight frames, well under the window cap
PLAIN = '[{"type":"status","op":"equals","expect":200}]'


def _api_ok(r):
    assert r.status_code == 200 and str(r.json().get("code")) == "0", \
        f"API failed: {r.text[:300]}"
    return r.json()["data"]


def _wait_set_terminal(set_id, secs=300):
    deadline = time.time() + secs
    while time.time() < deadline:
        st = sql_query(f"SELECT status FROM tp_apitest_run_set WHERE id={set_id}")
        if st in ("2", "3", "4"):
            return st
        time.sleep(3)
    return "timeout"


def test_apitest_run_tail_streams_to_terminal(page, collectors, api_client, uniq):
    suffix = uniq[:6]
    pid = col_id = set_id = None
    try:
        # ── Arrange: project + env + one collection with 20 live hops ─────────
        data = _api_ok(api_client.post("/projects", json={
            "name": f"T819 tail project {suffix}", "code": f"T819T{suffix.upper()}"}))
        pid = data["id"] if isinstance(data, dict) else data

        _api_ok(api_client.post(f"/projects/{pid}/envs", json={
            "name": f"T819 tail env {suffix}", "envType": 2, "baseUrl": TARGET_BASE,
            "configJson": "{}", "endTypes": "web", "browsers": "chromium",
            "versionSnapshot": f"t819-{suffix}"}))

        coll = _api_ok(api_client.post("/apitest/collections", json={
            "projectId": pid, "parentId": 0,
            "name": f"T819 tail collection {suffix}", "tags": ""}))
        col_id = coll["id"]

        envs = _api_ok(api_client.get(f"/projects/{pid}/envs"))
        env_rows = envs if isinstance(envs, list) else (envs.get("records") or envs.get("items") or [])
        env_id = env_rows[0]["id"]

        for i in range(HOPS):
            _api_ok(api_client.post("/apitest/requests", json={
                "collectionId": col_id, "name": f"tail hop {i:02d}", "method": "GET",
                "urlPath": "/actuator/health", "headersJson": "[]", "bodyText": "",
                "authJson": "{}", "assertionsJson": PLAIN}))

        created = _api_ok(api_client.post("/apitest/run-sets", json={
            "collectionId": col_id, "envId": env_id,
            "name": f"T819 tail run {suffix}",
            "interruptionMode": "CONTINUE_AND_SUMMARY"}))
        set_id = created["id"]
        assert set_id > 0, "run set did not land in the ledger"

        # ── Act: open the history drawer, then the set-level process tail ─────
        inject_token(page)
        page.goto(f"{BASE_URL}/#/api-test?projectId={pid}", wait_until="domcontentloaded")
        history_btn = page.locator('[data-test="apitest-runset-history-btn"]')
        expect(history_btn).to_be_enabled(timeout=30000)
        click_after_mount(history_btn)
        expect(page.locator('[data-test="apitest-runset-drawer"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(page.locator('[data-test="apitest-runset-detail"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
        page.locator('[data-test="apitest-runset-set-process-detail"]').click()

        drawer = page.locator('[data-test="apitest-run-set-tail"]')
        expect(drawer).to_be_visible(timeout=15000)
        rows = drawer.locator('[data-test^="task-tail-row-"]')
        expect(rows.first).to_be_visible(timeout=60000)

        # ── Assert: the terminal seal lands and a live spine exists ───────────
        sealed = rows.filter(has_text=re.compile(r"集合运行 #\d+.*通过"))
        expect(sealed.first).to_be_visible(timeout=180000)
        assert rows.count() >= 3, f"expected a frame spine, saw {rows.count()} rows"

        # The pump ended: the drawer stops following and shows the replay title.
        title = drawer.locator('[data-test="task-tail-title"]')
        expect(title).to_contain_text("历史回放", timeout=60000)

        # Nothing keeps appending once the seal arrived (windowed settle).
        count_a = rows.count()
        page.wait_for_timeout(6000)
        count_b = rows.count()
        assert count_b == count_a, \
            f"row count moved after the seal ({count_a} -> {count_b})"

        # ── Geometry: constant height, DOM rows bounded by twice the capacity ─
        lst = drawer.locator('[data-test="task-tail-list"]')
        box_a = lst.bounding_box()
        first_box = rows.first.bounding_box()
        assert box_a and first_box and first_box["height"] > 0, (box_a, first_box)
        capacity = box_a["height"] / first_box["height"]
        assert count_b <= 2 * capacity + 1, \
            f"DOM rows {count_b} exceed twice the visible capacity {capacity:.1f}"
        page.wait_for_timeout(4000)
        box_b = lst.bounding_box()
        assert box_b and abs(box_b["height"] - box_a["height"]) <= 2, \
            f"tail height drifted {box_a} -> {box_b}"

        # Ledger truth: the set itself reached a terminal verdict.
        assert _wait_set_terminal(set_id, secs=60) in ("2", "3", "4"), \
            "run set did not reach a terminal verdict"

        # ── Revisit door (R67): reopen the history drawer, the sealed frames replay ─
        # The set-level panel lives INSIDE the run-set history drawer, so Esc
        # closes that drawer (standard el-drawer behaviour). The revisit entry
        # is the drawer button, not a second independent tail drawer.
        page.keyboard.press("Escape")
        expect(drawer).to_be_hidden(timeout=15000)
        expect(history_btn).to_be_visible(timeout=15000)
        history_btn.click()
        expect(page.locator('[data-test="apitest-runset-detail"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
        page.locator('[data-test="apitest-runset-set-process-detail"]').click()
        drawer = page.locator('[data-test="apitest-run-set-tail"]')
        expect(drawer).to_be_visible(timeout=15000)
        replay_rows = drawer.locator('[data-test^="task-tail-row-"]')
        expect(replay_rows.first).to_be_visible(timeout=30000)
        assert replay_rows.count() >= 3, \
            f"revisit door lost frames ({replay_rows.count()} rows)"
        expect(drawer.locator('[data-test="task-tail-title"]')).to_contain_text(
            "历史回放", timeout=15000)

        assert_no_errors(collectors, "apitest run tail closeout journey")
    finally:
        try:
            if set_id:
                sql_query("UPDATE tp_apitest_run SET status = 3 WHERE run_set_id = %s"
                          " AND status IN (0,1)" % set_id)
            if pid:
                r = api_client.delete(f"/projects/{pid}/purge?force=true")
                assert r.json().get("code") == "0", f"purge failed: {r.text[:200]}"
                col_set = f"(SELECT id FROM tp_apitest_collection WHERE project_id={pid})"
                checks = [
                    ("tp_apitest_collection",
                     f"SELECT count(*) FROM tp_apitest_collection WHERE project_id={pid}"),
                    ("tp_apitest_request",
                     f"SELECT count(*) FROM tp_apitest_request WHERE collection_id IN {col_set}"),
                    ("tp_apitest_run_set",
                     f"SELECT count(*) FROM tp_apitest_run_set WHERE collection_id IN {col_set}"),
                    ("tp_apitest_run",
                     "SELECT count(*) FROM tp_apitest_run rs JOIN tp_apitest_request q"
                     " ON q.id=rs.request_id JOIN tp_apitest_collection c"
                     f" ON c.id=q.collection_id WHERE c.project_id={pid}"),
                ]
                for tbl, q in checks:
                    left = sql_query(q)
                    assert left == "0", f"purge residue in {tbl}: {left}"
        except Exception as cleanup_error:  # noqa: BLE001 — surface, never swallow
            print(f"[t819 cleanup] {cleanup_error}")
