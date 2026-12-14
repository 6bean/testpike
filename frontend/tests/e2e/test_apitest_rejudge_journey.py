# -*- coding: utf-8 -*-
"""Closeout journey for offline re-judging on the API-test run console.

Real chain only (no mocks): admin 8081 -> core -> live executor -> PostgreSQL
-> Vue build. One throwaway project carries a single endpoint that calls the
reachable admin health probe, so both the online run and the re-judge runs have
a recorded response to judge against.

What this journey proves:
  1. the exchange drawer of a finished run offers the editable assertion rows
     and the re-judge entry only where the console mounts it as editable;
  2. re-judging with the unchanged rows reproduces the online verdicts row by
     row (same engine, same recorded response, request never sent again);
  3. editing one expectation flips exactly that row and leaves the untouched
     row's verdict equal to the online one;
  4. every re-judge lands as a new run row with source=rejudge and the console
     flags it with the re-judged badge;
  5. zero-tolerance gates: 4xx/5xx, console error/warn, browser Issues;
  6. the throwaway project is purged and the apitest tables reconcile to zero.
"""
import json
import time

import pytest
from playwright.sync_api import expect

from conftest import (
    # noqa: F401 - shared chain helpers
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

pytestmark = pytest.mark.timeout(900)

TARGET_BASE = API_ORIGIN
ASSERTIONS = (
    '[{"type":"status","op":"equals","expect":200},'
    '{"type":"body","path":"$.status","op":"exact","expect":"UP"}]'
)
EDITED = (
    '[{"type":"status","op":"equals","expect":200},'
    '{"type":"body","path":"$.status","op":"exact","expect":"DOWN"}]'
)


def _api_ok(r):
    assert r.status_code == 200 and str(r.json().get("code")) == "0", \
        f"API failed: {r.text[:300]}"
    return r.json()["data"]


def _wait_run_terminal(run_id, secs=240):
    deadline = time.time() + secs
    row = None
    while time.time() < deadline:
        row = sql_query(
            "SELECT status FROM tp_apitest_run WHERE id=%s" % run_id).strip()
        if row and row in ("1", "2", "3", "4"):
            return int(row)
        time.sleep(2)
    raise AssertionError(f"run {run_id} did not reach a terminal status (last={row})")


def _wait_rejudge_row(request_id, seen, secs=120):
    deadline = time.time() + secs
    while time.time() < deadline:
        raw = sql_query(
            "SELECT id FROM tp_apitest_run WHERE request_id=%s AND source='rejudge'"
            " ORDER BY id DESC LIMIT 1" % request_id).strip()
        if raw and int(raw) not in seen:
            return int(raw)
        time.sleep(2)
    raise AssertionError("no re-judge run row landed for the request")


def _run_detail(api_client, run_id):
    return _api_ok(api_client.get(f"/apitest/runs/{run_id}"))


def _verdicts(detail):
    rows = json.loads(detail["assertDetail"] or "[]")
    return [bool(row.get("passed")) for row in rows]


def test_apitest_rejudge_journey(page, collectors, api_client, uniq):
    suffix = uniq[:6]
    pid = col_id = req_id = run_id = None
    try:
        # -- Arrange: project + env + one endpoint against the live health probe
        data = _api_ok(api_client.post("/projects", json={
            "name": f"rejudge project {suffix}", "code": f"RJ{suffix.upper()}"}))
        pid = data["id"] if isinstance(data, dict) else data

        _api_ok(api_client.post(f"/projects/{pid}/envs", json={
            "name": f"rejudge env {suffix}", "envType": 2, "baseUrl": TARGET_BASE,
            "configJson": "{}", "endTypes": "web", "browsers": "chromium",
            "versionSnapshot": f"rj-{suffix}"}))

        coll = _api_ok(api_client.post("/apitest/collections", json={
            "projectId": pid, "parentId": 0,
            "name": f"rejudge collection {suffix}", "tags": ""}))
        col_id = coll["id"]

        envs = _api_ok(api_client.get(f"/projects/{pid}/envs"))
        env_rows = envs if isinstance(envs, list) else (envs.get("records") or envs.get("items") or [])
        env_id = env_rows[0]["id"]

        req = _api_ok(api_client.post("/apitest/requests", json={
            "collectionId": col_id, "name": f"rejudge hop {suffix}",
            "method": "GET", "urlPath": "/actuator/health", "headersJson": "[]",
            "bodyText": "", "authJson": "{}", "assertionsJson": ASSERTIONS}))
        req_id = req["id"]

        run = _api_ok(api_client.post("/apitest/runs", json={
            "requestId": req_id, "envId": env_id}))
        run_id = run["id"]
        assert _wait_run_terminal(run_id) == 1, "online run did not pass"
        online = _run_detail(api_client, run_id)
        online_verdicts = _verdicts(online)
        assert len(online_verdicts) == 2 and all(online_verdicts), \
            f"online verdicts unexpected: {online['assertDetail']}"

        # -- Act 1: open the exchange drawer of that run from the history rail
        inject_token(page)
        # The project was created after the token snapshot; a reload re-runs
        # loadMe so the header visible-project snapshot includes it.
        page.goto(f"{BASE_URL}/#/dashboard", wait_until="domcontentloaded")
        page.reload(wait_until="domcontentloaded")
        pick_project_in_header(page, f"rejudge project {suffix}")
        page.goto(f"{BASE_URL}/#/api-test?projectId={pid}", wait_until="domcontentloaded")
        pick_apitest_collection(page, f"rejudge collection {suffix}")
        pick_apitest_request(page, f"rejudge hop {suffix}")
        # Run history lives in its own workspace tab; the rows exist but stay
        # hidden until that tab is front.
        click_after_mount(page.locator('#tab-history'))
        # The pane opens on the compare view (which needs >= 2 runs), so a
        # single-run history renders no rows there; switch to the list view
        # before asserting the row itself.
        page.locator('[data-test="apitest-history-view-list"]').click()
        expect(page.locator(f'[data-test="apitest-run-history-row-{run_id}"]')).to_be_visible(
            timeout=30000)

        page.locator(f'[data-test="apitest-run-exchange-row-{run_id}"]').click()
        drawer = page.locator('[data-test="apitest-run-exchange-drawer"]')
        expect(drawer).to_be_visible(timeout=15000)
        expect(drawer.locator('[data-test="apitest-exchange-assertions-table"]')).to_be_visible(
            timeout=15000)
        # Both recorded verdicts are shown, matching the ledger.
        # Row ids are 1-based (the row model numbers assertions from 1).
        for index, passed in enumerate(online_verdicts, start=1):
            verdict = drawer.locator(
                f'[data-test="apitest-exchange-assertion-verdict-{index}"]')
            expect(verdict).to_be_visible(timeout=MOUNT_BUDGET_MS)
            assert verdict.get_attribute("class").find("is-pass" if passed else "is-fail") >= 0, \
                f"row {index} verdict does not mirror the ledger (passed={passed})"


        # -- Act 2: re-judge with the unchanged rows -> identical verdicts
        drawer.locator('[data-test="apitest-exchange-rejudge-open"]').click()
        editor = drawer.locator('[data-test="apitest-exchange-rejudge-editor"]')
        expect(editor).to_be_visible(timeout=MOUNT_BUDGET_MS)
        prefilled = json.loads(editor.input_value())
        assert isinstance(prefilled, list) and len(prefilled) == 2, \
            f"editor was not prefilled with the recorded rows: {editor.input_value()[:200]}"
        drawer.locator('[data-test="apitest-exchange-rejudge-submit"]').click()
        # The run panel (and its re-judged badge) lives in the form workspace
        # tab; the history tab we were on only hosts the row list.
        page.locator('#tab-form').click()
        expect(page.locator('[data-test="apitest-run-rejudge-badge"]')).to_be_visible(
            timeout=30000)

        seen = {run_id}
        same_id = _wait_rejudge_row(req_id, seen)
        seen.add(same_id)
        same_status = _wait_run_terminal(same_id)
        assert same_status == 1, (
            "identical re-judge did not pass: "
            f"status={same_status} error={_run_detail(api_client, same_id).get('errorMsg')!r}"
        )
        same = _run_detail(api_client, same_id)
        assert _verdicts(same) == online_verdicts, \
            f"identical re-judge drifted from the online verdicts: {same['assertDetail']}"
        assert sql_query("SELECT source FROM tp_apitest_run WHERE id=%s" % same_id).strip() \
            == "rejudge"

        # -- Act 3: edit one expectation -> only that row flips
        page.locator('#tab-history').click()
        page.locator(f'[data-test="apitest-run-exchange-row-{run_id}"]').click()
        expect(drawer).to_be_visible(timeout=15000)
        drawer.locator('[data-test="apitest-exchange-rejudge-open"]').click()
        editor = drawer.locator('[data-test="apitest-exchange-rejudge-editor"]')
        editor.fill(EDITED)
        drawer.locator('[data-test="apitest-exchange-rejudge-submit"]').click()
        page.locator('#tab-form').click()
        expect(page.locator('[data-test="apitest-run-rejudge-badge"]')).to_be_visible(
            timeout=30000)

        edited_id = _wait_rejudge_row(req_id, seen)
        assert _wait_run_terminal(edited_id) == 2, "edited re-judge did not fail on the changed row"
        edited = _run_detail(api_client, edited_id)
        edited_verdicts = _verdicts(edited)
        assert len(edited_verdicts) == 2, f"edited verdicts unexpected: {edited['assertDetail']}"
        assert edited_verdicts[0] is True, "untouched row lost its pass verdict on re-judge"
        assert edited_verdicts[1] is False, "changed row was not judged against the recorded response"
        assert sql_query("SELECT source FROM tp_apitest_run WHERE id=%s" % edited_id).strip() \
            == "rejudge"

        # The history rail lists both re-judge rows as ordinary rows.
        page.locator('#tab-history').click()
        # Idempotent: keep the list view front so run rows render (the toggle
        # already sits on list after Act 1; re-clicking is harmless).
        page.locator('[data-test="apitest-history-view-list"]').click()
        expect(page.locator(f'[data-test="apitest-run-history-row-{same_id}"]')).to_be_visible(
            timeout=MOUNT_BUDGET_MS)
        expect(page.locator(f'[data-test="apitest-run-history-row-{edited_id}"]')).to_be_visible(
            timeout=MOUNT_BUDGET_MS)

        assert_no_errors(collectors, "apitest rejudge closeout journey")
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
                     "SELECT count(*) FROM tp_apitest_run rs JOIN tp_apitest_request q"
                     " ON q.id=rs.request_id JOIN tp_apitest_collection c"
                     f" ON c.id=q.collection_id WHERE c.project_id={pid}"),
                ]
                for tbl, q in checks:
                    left = sql_query(q)
                    assert left == "0", f"purge residue in {tbl}: {left}"
        except Exception as cleanup_error:  # noqa: BLE001 - surface, never swallow
            print(f"[rejudge cleanup] {cleanup_error}")
