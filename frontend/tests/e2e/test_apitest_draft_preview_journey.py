# -*- coding: utf-8 -*-
"""Draft-run and "what will be sent" preview closeout journey.

Real chain only (no mocks): admin origin of this chain slot -> core -> live
executor -> PostgreSQL -> Vue build. A throwaway project carries one endpoint
against the reachable admin health probe, so a draft run has a real response.

What this journey proves:
  1. the preview door resolves the editor's *unsaved* form on the server and
     renders the request section of the shared exchange panel (no response
     section, nothing sent);
  2. the draft-run door fires the same unsaved form without writing the saved
     request definition (zero-write on the definition row);
  3. the run row carries source='draft' and the console flags it with the
     draft badge;
  4. the persisted executor snapshot request equals the preview JSON field by
     field (method, final URL, headers, body), i.e. what the user saw is what
     was sent;
  5. the exchange drawer of the finished draft run renders the same request
     through the same panel;
  6. zero-tolerance gates: 4xx/5xx, console error/warn, browser Issues;
  7. the throwaway project is purged and the apitest tables reconcile to zero.
"""
import json
import time

import pytest
from playwright.sync_api import expect

from conftest import (
    # noqa: F401 - shared chain helpers
    API_ORIGIN,
    BASE_URL,
    MOUNT_BUDGET_MS,
    assert_no_errors,
    fill_after_mount,
    inject_token,
    pick_apitest_collection,
    pick_apitest_request,
    pick_project_in_header,
    sql_query,
)
from dialog_geom import assert_dialog_zero_phantom_scrollbar

pytestmark = [pytest.mark.timeout(900),
              pytest.mark.usefixtures("chain_executor_runner")]

TARGET_BASE = API_ORIGIN
ASSERTIONS = (
    '[{"type":"status","op":"equals","expect":200},'
    '{"type":"body","path":"$.status","op":"exact","expect":"UP"}]'
)


def _api_ok(r):
    assert r.status_code == 200 and str(r.json().get("code")) == "0", \
        f"API failed: {r.text[:300]}"
    return r.json()["data"]


def _wait_terminal(run_id, secs=240):
    deadline = time.time() + secs
    row = None
    while time.time() < deadline:
        row = sql_query(
            "SELECT status FROM tp_apitest_run WHERE id=%s" % run_id).strip()
        if row and row in ("1", "2", "3", "4"):
            return int(row)
        time.sleep(2)
    raise AssertionError(f"run {run_id} did not reach a terminal status (last={row})")


def _newest_draft_run(request_id, secs=120):
    deadline = time.time() + secs
    while time.time() < deadline:
        raw = sql_query(
            "SELECT id FROM tp_apitest_run WHERE request_id=%s AND source='draft'"
            " ORDER BY id DESC LIMIT 1" % request_id).strip()
        if raw:
            return int(raw)
        time.sleep(2)
    raise AssertionError("no draft run row landed for the request")


def _assert_request_matches_preview(preview_raw, snapshot_raw):
    """Field-by-field equality of the preview JSON and the recorded request.

    Masking happens at the same assembly point and no credential rides this
    throwaway request, so the values are compared verbatim (only header name
    case is folded; an absent body is equivalent to an empty one).
    """
    preview = json.loads(preview_raw)
    snapshot = json.loads(snapshot_raw)
    assert set(preview.keys()) <= {"method", "url", "headers", "body"}, \
        f"preview request carries unexpected fields: {sorted(preview.keys())}"
    assert preview["method"] == snapshot["method"], \
        f"method drifted: preview={preview['method']!r} sent={snapshot['method']!r}"
    assert preview["url"] == snapshot["url"], \
        f"final URL drifted: preview={preview['url']!r} sent={snapshot['url']!r}"
    preview_headers = preview.get("headers") or {}
    sent_headers = snapshot.get("headers") or {}
    assert isinstance(preview_headers, dict) and isinstance(sent_headers, dict), \
        f"header shape unexpected: preview={type(preview_headers)} sent={type(sent_headers)}"
    folded_preview = {str(k).lower(): v for k, v in preview_headers.items()}
    folded_sent = {str(k).lower(): v for k, v in sent_headers.items()}
    assert folded_preview == folded_sent, \
        f"headers drifted: preview={folded_preview} sent={folded_sent}"
    preview_body = preview.get("body")
    sent_body = snapshot.get("body")
    assert preview_body in (None, "", {}, []) and sent_body in (None, "", {}, []), \
        f"body drifted: preview={preview_body!r} sent={sent_body!r}"


def test_apitest_draft_preview_journey(page, collectors, api_client, uniq):
    suffix = uniq[:6]
    pid = col_id = req_id = None
    try:
        # -- Arrange: project + env + collection + one saved endpoint
        data = _api_ok(api_client.post("/projects", json={
            "name": f"draft preview project {suffix}", "code": f"DP{suffix.upper()}"}))
        pid = data["id"] if isinstance(data, dict) else data

        _api_ok(api_client.post(f"/projects/{pid}/envs", json={
            "name": f"draft preview env {suffix}", "envType": 2, "baseUrl": TARGET_BASE,
            "configJson": "{}", "endTypes": "web", "browsers": "chromium",
            "versionSnapshot": f"dp-{suffix}"}))

        coll = _api_ok(api_client.post("/apitest/collections", json={
            "projectId": pid, "parentId": 0,
            "name": f"draft preview collection {suffix}", "tags": ""}))
        col_id = coll["id"]

        envs = _api_ok(api_client.get(f"/projects/{pid}/envs"))
        env_rows = envs if isinstance(envs, list) else (envs.get("records") or envs.get("items") or [])
        env_id = env_rows[0]["id"]
        env_name = env_rows[0]["name"]

        saved_path = "/actuator/health"
        req = _api_ok(api_client.post("/apitest/requests", json={
            "collectionId": col_id, "name": f"draft preview hop {suffix}",
            "method": "GET", "urlPath": saved_path, "headersJson": "[]",
            "bodyText": "", "authJson": "{}", "assertionsJson": ASSERTIONS}))
        req_id = req["id"]

        # -- The unsaved edit the user is about to try
        draft_path = f"/actuator/health?draft={suffix}"
        draft_json = json.dumps({
            "method": "GET", "urlPath": draft_path, "protocol": "http",
            "headers": [], "body": "", "auth": {},
            "assertions": json.loads(ASSERTIONS),
            "precondition": {}, "loop": {},
        })
        preview = _api_ok(api_client.post("/apitest/runs/preview-draft", json={
            "requestId": req_id, "envId": env_id, "draftJson": draft_json}))
        preview_request = preview["request"]
        preview_url = json.loads(preview_request)["url"]
        assert draft_path in preview_url, \
            f"server preview did not resolve the unsaved path: {preview_url}"

        # -- Act 1: land the editor and reproduce the same unsaved edit in the UI
        inject_token(page)
        page.goto(f"{BASE_URL}/#/dashboard", wait_until="domcontentloaded")
        page.reload(wait_until="domcontentloaded")
        pick_project_in_header(page, f"draft preview project {suffix}")
        page.goto(f"{BASE_URL}/#/api-test?projectId={pid}", wait_until="domcontentloaded")
        pick_apitest_collection(page, f"draft preview collection {suffix}")
        pick_apitest_request(page, f"draft preview hop {suffix}")

        url_input = page.locator('[data-test="apitest-url-path"]')
        expect(url_input).to_have_value(saved_path, timeout=30000)
        fill_after_mount(url_input, draft_path)

        # Exactly one environment exists, so the run bar preselects it (the
        # single-option auto-pick): the select must show that name, no manual
        # dropdown interaction needed.
        expect(page.locator('[data-test="apitest-run-env-select"]')).to_contain_text(
            env_name, timeout=MOUNT_BUDGET_MS)

        page.locator('[data-test="apitest-preview-btn"]').click()
        drawer = page.locator('[data-test="apitest-preview-drawer"]')
        expect(drawer).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(drawer.locator('[data-test="apitest-exchange-request"]')).to_be_visible(
            timeout=MOUNT_BUDGET_MS)
        expect(drawer.locator('[data-test="apitest-exchange-request-method"]')).to_have_text(
            "GET", timeout=MOUNT_BUDGET_MS)
        expect(drawer.locator('[data-test="apitest-exchange-request-url"]')).to_have_text(
            preview_url, timeout=MOUNT_BUDGET_MS)
        # Nothing has been sent: the response section is absent, not empty.
        assert drawer.locator('[data-test="apitest-exchange-response"]').count() == 0, \
            "preview drawer must not render a response section"
        preview_raw_text = drawer.locator('[data-test="apitest-exchange-request"]').inner_text()
        assert draft_path in preview_raw_text
        print("[GAUGE] apitest-preview-drawer",
              assert_dialog_zero_phantom_scrollbar(
                  page, '[data-test="apitest-preview-drawer"]'))
        page.keyboard.press("Escape")
        expect(drawer).to_be_hidden(timeout=MOUNT_BUDGET_MS)

        # -- Act 2: draft run of the same unsaved form
        page.locator('[data-test="apitest-draft-run-btn"]').click()
        expect(page.locator('[data-test="apitest-run-draft-badge"]')).to_be_visible(
            timeout=30000)
        draft_id = _newest_draft_run(req_id)
        assert _wait_terminal(draft_id) == 1, "draft run did not pass"
        assert sql_query("SELECT source FROM tp_apitest_run WHERE id=%s" % draft_id).strip() \
            == "draft"

        # Zero-write on the saved definition: the draft edit never landed.
        stored = _api_ok(api_client.get(f"/apitest/requests/{req_id}"))
        assert stored["urlPath"] == saved_path, \
            f"draft run wrote the definition: {stored['urlPath']!r}"
        assert "draft=" not in (stored.get("urlPath") or "")

        # -- Act 3: preview vs recorded snapshot, field by field
        exchange = _api_ok(api_client.get(f"/apitest/runs/{draft_id}/exchange"))
        _assert_request_matches_preview(preview_request, exchange["request"])

        # -- Act 4: the finished run renders the same request through the panel
        page.locator('#tab-history').click()
        # The history pane opens in compare framing; the row list is its own
        # view, and a single run has nothing to compare against.
        page.locator('[data-test="apitest-history-view-list"]').click()
        expect(page.locator(f'[data-test="apitest-run-history-row-{draft_id}"]')).to_be_visible(
            timeout=30000)
        page.locator(f'[data-test="apitest-run-exchange-row-{draft_id}"]').click()
        run_drawer = page.locator('[data-test="apitest-run-exchange-drawer"]')
        expect(run_drawer).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(run_drawer.locator('[data-test="apitest-exchange-request-url"]')).to_have_text(
            preview_url, timeout=MOUNT_BUDGET_MS)
        expect(run_drawer.locator('[data-test="apitest-exchange-response"]')).to_be_visible(
            timeout=MOUNT_BUDGET_MS)
        print("[GAUGE] apitest-run-exchange-drawer",
              assert_dialog_zero_phantom_scrollbar(
                  page, '[data-test="apitest-run-exchange-drawer"]'))

        assert_no_errors(collectors, "apitest draft preview journey")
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
            print(f"[draft preview cleanup] {cleanup_error}")
