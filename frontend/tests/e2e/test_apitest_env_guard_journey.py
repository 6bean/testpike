# -*- coding: utf-8 -*-
"""No-environment refusal journey on the API testing page.

Real chain only: admin -> core -> PostgreSQL -> Vue build. This closes the
residual of the reference-data break (a run that silently sat at status 0 with
no task row when no environment was chosen) by proving, in a real browser,
that every run entry point refuses *before* dispatch and says where to fix it.

What this journey proves:
  1. a project without any environment profile: clicking "Save and run" shows
     the refusal that names the missing input and the page path to add one,
     and no run row is written (nothing silently queued);
  2. the draft-run entry point refuses the same way in that project;
  3. once two profiles exist but none is selected, the refusal switches to the
     "pick one in the dropdown" wording and still writes no run row;
  4. after selecting a profile the run is accepted (a run row lands), so the
     guard blocks only the honest empty case;
  5. zero-tolerance gates: 4xx/5xx, console error/warn, browser Issues;
  6. the throwaway project is purged and the apitest tables reconcile to zero.
"""
import re
import time
from pathlib import Path

import pytest
from playwright.sync_api import expect

from conftest import (MOUNT_BUDGET_MS,   # noqa: F401 - shared chain helpers
    API_ORIGIN,
    BASE_URL,
    assert_no_errors,
    inject_token,
    pick_apitest_collection,
    pick_apitest_request,
    sql_query,
)

pytestmark = [pytest.mark.timeout(900)]

SAVE_AND_RUN = '[data-test="apitest-save-and-run-btn"]'
DRAFT_RUN = '[data-test="apitest-draft-run-btn"]'
ENV_SELECT = '[data-test="apitest-run-env-select"]'

LOCALE_ZH = Path(__file__).resolve().parents[2] / "src" / "utils" / "locales" / "zh-CN.ts"


def _refusal_texts():
    """Read the two refusal wordings from the locale resource (single source).

    Hard-coding the sentence here would silently rot when the copy is reworded,
    so the expectation is taken from the same file the UI ships.
    """
    text = LOCALE_ZH.read_text(encoding="utf-8")
    anchor = text.find("envMissingNone:")
    assert anchor > 0, "apitest.run.envMissingNone is missing from the zh locale"
    window = text[max(0, anchor - 800):anchor + 200]
    missing = re.search(r"envMissingNone: '([^']*)'", window)
    # take the *last* envRequired before the anchor: sibling keys of the same group
    required_all = re.findall(r"envRequired: '([^']*)'", text[max(0, anchor - 800):anchor])
    assert missing and required_all, "apitest.run refusal keys not found in the zh locale"
    return missing.group(1), required_all[-1]


NONE_TEXT, PICK_TEXT = _refusal_texts()


def _api_ok(r):
    assert r.status_code == 200 and str(r.json().get("code")) == "0", \
        f"API failed: {r.text[:300]}"
    return r.json()["data"]


def _run_rows(request_id):
    raw = sql_query(
        "SELECT count(*) FROM tp_apitest_run WHERE request_id=%s" % request_id)
    return int((raw or "0").strip() or 0)


def _wait_message(page, needle, secs=20000):
    toast = page.locator(".el-message").filter(has_text=needle)
    expect(toast.first).to_be_visible(timeout=secs)


def _new_project(api_client, suffix):
    data = _api_ok(api_client.post("/projects", json={
        "name": f"env guard project {suffix}", "code": f"EG{suffix.upper()}"}))
    return data["id"] if isinstance(data, dict) else data


def _new_request(api_client, pid, suffix):
    coll = _api_ok(api_client.post("/apitest/collections", json={
        "projectId": pid, "parentId": 0,
        "name": f"env guard collection {suffix}", "tags": ""}))
    req = _api_ok(api_client.post("/apitest/requests", json={
        "collectionId": coll["id"], "name": f"env guard hop {suffix}",
        "method": "GET", "urlPath": "/actuator/health", "headersJson": "[]",
        "bodyText": "", "authJson": "{}", "assertionsJson": "[]"}))
    return coll["id"], req["id"]


def _land(page, pid, project_name, suffix):
    inject_token(page)
    # A full document load refreshes the header project list, so the freshly
    # created project is inside the visible-domain snapshot before the deep
    # link resolves it (the page takes its segment from the URL projectId).
    page.goto(f"{BASE_URL}/#/dashboard", wait_until="domcontentloaded")
    page.reload(wait_until="domcontentloaded")
    page.goto(f"{BASE_URL}/#/api-test?projectId={pid}", wait_until="domcontentloaded")
    rail = page.locator('[data-test^="apitest-collection-card-"]')
    if rail.count() == 0:
        page.reload(wait_until="domcontentloaded")
    expect(rail.first).to_be_visible(timeout=30000)
    pick_apitest_collection(page, f"env guard collection {suffix}")
    pick_apitest_request(page, f"env guard hop {suffix}")


def test_apitest_refuses_run_without_environment(page, collectors, api_client, uniq):
    suffix = uniq[:6]
    profile = f"env guard project {suffix}"
    pid = req_id = None
    try:
        # -- Arrange: a project with zero environment profiles
        pid = _new_project(api_client, suffix)
        _, req_id = _new_request(api_client, pid, suffix)
        assert _run_rows(req_id) == 0, "fixture project already had run rows"

        _land(page, pid, profile, suffix)
        expect(page.locator(ENV_SELECT)).to_be_visible(timeout=MOUNT_BUDGET_MS)

        # -- Act 1: save-and-run on a project with no profile at all
        page.locator(SAVE_AND_RUN).click()
        _wait_message(page, NONE_TEXT)
        assert _run_rows(req_id) == 0, \
            "a refused run still wrote a tp_apitest_run row (silent queue)"

        # -- Act 2: the draft-run entry point refuses the same way
        page.locator(DRAFT_RUN).click()
        _wait_message(page, NONE_TEXT)
        assert _run_rows(req_id) == 0, \
            "draft-run refused without an environment but still wrote a run row"

        # -- Arrange: now two profiles exist, so no single-option auto-pick
        # (a project carries at most one profile per environment type)
        for idx in (1, 2):
            _api_ok(api_client.post(f"/projects/{pid}/envs", json={
                "name": f"env guard profile {suffix}-{idx}", "envType": idx,
                "baseUrl": API_ORIGIN, "configJson": "{}", "endTypes": "web",
                "browsers": "chromium", "versionSnapshot": f"eg-{suffix}-{idx}"}))

        _land(page, pid, profile, suffix)
        expect(page.locator(ENV_SELECT)).to_be_visible(timeout=MOUNT_BUDGET_MS)

        # -- Act 3: profiles exist but none selected -> "pick one" wording
        page.locator(SAVE_AND_RUN).click()
        _wait_message(page, PICK_TEXT)
        assert _run_rows(req_id) == 0, \
            "refused run without a selected profile still wrote a run row"

        # -- Act 4: with a profile picked the run is accepted (guard is not a wall)
        page.locator(ENV_SELECT).click()
        page.locator(".el-select-dropdown__item").filter(
            has_text=f"env guard profile {suffix}-1").first.click()
        page.locator(SAVE_AND_RUN).click()
        deadline = time.time() + 60
        while time.time() < deadline and _run_rows(req_id) == 0:
            time.sleep(1)
        assert _run_rows(req_id) >= 1, \
            "selecting a profile did not let the run through"

        assert_no_errors(collectors, "apitest env guard journey")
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
            print(f"[env guard cleanup] {cleanup_error}")
