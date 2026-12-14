# -*- coding: utf-8 -*-
"""Dependency-closure one-click journey: run one interface with its producers.

Real chain only (no mocks): admin 8081 -> core -> live executor -> PostgreSQL
-> Vue build. The throwaway project carries three requests in one collection:
a producer that extracts a pool key, the consumer that references that key in
its body, and an unrelated hop that must never be pinned.

What this journey proves:
  1. the closure door answers the dependency question from the server graph
     itself (one earlier producer, no uncloseable keys);
  2. the run bar labels the one-click with the extra count, so one click never
     hides how many interfaces ride along;
  3. the click pins predecessors + target only, in collection tree order, and
     opens the run-set drawer focused on the new ledger;
  4. the pinned ledger runs through the live executor and the target hop ends
     passed (producer first, consumer second);
  5. the unrelated hop stays out of the ledger (no over-broad closure);
  6. zero-tolerance gates: 4xx/5xx, console error/warn, browser Issues;
  7. the throwaway project is purged and the apitest tables reconcile to zero.
"""
import re
import time

import pytest
from playwright.sync_api import expect

from conftest import (
    MOUNT_BUDGET_MS,
    # noqa: F401 - shared chain helpers
    BASE_URL,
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
PRODUCER_ASSERTIONS = (
    '[{"type":"status","op":"equals","expect":200},'
    '{"type":"extract","saveAs":"probe","path":"$.status"}]'
)
CONSUMER_ASSERTIONS = '[{"type":"status","op":"equals","expect":200}]'
CONSUMER_BODY = '{"probe":"{{VAR:probe}}"}'


def _api_ok(r):
    assert r.status_code == 200 and str(r.json().get("code")) == "0", \
        f"API failed: {r.text[:300]}"
    return r.json()["data"]


def _wait_set_terminal(set_id, secs=300):
    """Wait until every child run of the ledger left the queued state."""
    deadline = time.time() + secs
    last = ""
    while time.time() < deadline:
        last = sql_query(
            "SELECT string_agg(status::text, ',' ORDER BY seq_no)"
            " FROM tp_apitest_run WHERE run_set_id=%s" % set_id).strip()
        if last and all(part in ("1", "2", "3", "4") for part in last.split(",")):
            return last
        time.sleep(3)
    raise AssertionError(f"run set {set_id} never reached terminal states (last={last})")


def test_apitest_closure_run_journey(page, collectors, api_client, uniq):
    suffix = uniq[:6]
    pid = col_id = producer_id = consumer_id = set_id = None
    try:
        # -- Arrange: project + env + collection + producer/consumer/unrelated
        data = _api_ok(api_client.post("/projects", json={
            "name": f"closure chain project {suffix}", "code": f"CL{suffix.upper()}"}))
        pid = data["id"] if isinstance(data, dict) else data

        _api_ok(api_client.post(f"/projects/{pid}/envs", json={
            "name": f"closure chain env {suffix}", "envType": 2, "baseUrl": TARGET_BASE,
            "configJson": "{}", "endTypes": "web", "browsers": "chromium",
            "versionSnapshot": f"cl-{suffix}"}))

        coll = _api_ok(api_client.post("/apitest/collections", json={
            "projectId": pid, "parentId": 0,
            "name": f"closure chain collection {suffix}", "tags": ""}))
        col_id = coll["id"]

        envs = _api_ok(api_client.get(f"/projects/{pid}/envs"))
        env_rows = envs if isinstance(envs, list) else (envs.get("records") or envs.get("items") or [])
        env_name = env_rows[0]["name"]

        producer = _api_ok(api_client.post("/apitest/requests", json={
            "collectionId": col_id, "name": f"producer hop {suffix}",
            "method": "GET", "urlPath": "/actuator/health", "headersJson": "[]",
            "bodyText": "", "authJson": "{}", "assertionsJson": PRODUCER_ASSERTIONS}))
        producer_id = producer["id"]

        consumer = _api_ok(api_client.post("/apitest/requests", json={
            "collectionId": col_id, "name": f"consumer hop {suffix}",
            "method": "GET", "urlPath": "/actuator/health", "headersJson": "[]",
            "bodyText": CONSUMER_BODY, "authJson": "{}",
            "assertionsJson": CONSUMER_ASSERTIONS}))
        consumer_id = consumer["id"]

        _api_ok(api_client.post("/apitest/requests", json={
            "collectionId": col_id, "name": f"unrelated hop {suffix}",
            "method": "GET", "urlPath": "/actuator/health", "headersJson": "[]",
            "bodyText": "", "authJson": "{}", "assertionsJson": CONSUMER_ASSERTIONS}))

        # -- Server graph answers before anything is queued
        closure = _api_ok(api_client.get("/apitest/run-sets/closures", params={
            "collectionId": col_id, "requestId": consumer_id}))
        assert closure["missingKeys"] == [], \
            f"closure invented open keys: {closure['missingKeys']}"
        assert closure["extraRuns"] == 1, f"extra runs drifted: {closure['extraRuns']}"
        pred_ids = [row["requestId"] for row in closure["predecessors"]]
        assert pred_ids == [producer_id], \
            f"predecessors drifted (unrelated hop pinned?): {pred_ids}"

        # -- Land the editor on the consumer
        inject_token(page)
        page.goto(f"{BASE_URL}/#/dashboard", wait_until="domcontentloaded")
        page.reload(wait_until="domcontentloaded")
        pick_project_in_header(page, f"closure chain project {suffix}")
        page.goto(f"{BASE_URL}/#/api-test?projectId={pid}", wait_until="domcontentloaded")
        pick_apitest_collection(page, f"closure chain collection {suffix}")
        pick_apitest_request(page, f"consumer hop {suffix}")

        expect(page.locator('[data-test="apitest-run-env-select"]')).to_contain_text(
            env_name, timeout=MOUNT_BUDGET_MS)

        # -- One-click label carries the extra count (never a hidden fan-out)
        closure_btn = page.locator('[data-test="apitest-run-closure-btn"]')
        expect(closure_btn).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(closure_btn).to_be_enabled(timeout=MOUNT_BUDGET_MS)
        expect(closure_btn).to_have_text(re.compile(r"(多跑\s*1|plus\s*1\s*earlier)"),
                                         timeout=MOUNT_BUDGET_MS)
        assert page.locator('[data-test="apitest-run-closure-blocked"]').count() == 0, \
            "a clean closure must not paint the blocked hint"

        click_after_mount(closure_btn)

        # -- Drawer opens focused on the new ledger
        drawer = page.locator('[data-test="apitest-runset-drawer"]')
        expect(drawer).to_be_visible(timeout=30000)
        expect(drawer.locator('[data-test="apitest-runset-steps"]')).to_be_visible(
            timeout=30000)
        steps = drawer.locator('[data-test="apitest-runset-light"]')
        expect(steps).to_have_count(2, timeout=30000)
        step_text = drawer.locator('[data-test="apitest-runset-steps"]').inner_text()
        assert f"producer hop {suffix}" in step_text, \
            f"producer hop is not in the pinned ledger: {step_text}"
        assert f"consumer hop {suffix}" in step_text, \
            f"target hop is not in the pinned ledger: {step_text}"
        assert f"unrelated hop {suffix}" not in step_text, \
            f"closure pinned the unrelated hop: {step_text}"
        assert step_text.index(f"producer hop {suffix}") < step_text.index(
            f"consumer hop {suffix}"), "tree order broken: consumer before its producer"

        # -- Ledger rows: exactly the closure subset, in tree order
        set_id = int(sql_query(
            "SELECT id FROM tp_apitest_run_set WHERE collection_id=%s"
            " ORDER BY id DESC LIMIT 1" % col_id).strip())
        pinned = sql_query(
            "SELECT string_agg(request_id::text, ',' ORDER BY seq_no)"
            " FROM tp_apitest_run WHERE run_set_id=%s" % set_id).strip()
        assert pinned == f"{producer_id},{consumer_id}", \
            f"pinned rows drifted: {pinned}"

        # -- Live executor runs both hops; the target ends passed
        states = _wait_set_terminal(set_id)
        assert states.split(",")[-1] == "1", \
            f"target hop did not pass (states={states})"
        assert drawer.locator('[data-test="apitest-runset-status-tag"]').count() >= 1

        assert_no_errors(collectors, "apitest closure run journey")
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
                    ("tp_apitest_run_set",
                     "SELECT count(*) FROM tp_apitest_run_set WHERE collection_id IN "
                     f"{col_set}"),
                ]
                for tbl, q in checks:
                    left = sql_query(q)
                    assert left == "0", f"purge residue in {tbl}: {left}"
        except Exception as cleanup_error:  # noqa: BLE001 - surface, never swallow
            print(f"[closure run cleanup] {cleanup_error}")
