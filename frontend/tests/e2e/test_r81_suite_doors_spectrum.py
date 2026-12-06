# -*- coding: utf-8 -*-
""" repayment door: R81 zero-phantom-scrollbar gauge on the regression
suite doors of the case workbench (AN-5 retired the standalone /suites leaf;
the suite table rides the case page tab, deep-linked through ?tab=suites).

Form is the single-source gauge from dialog_geom.py via the shared R81
preamble r81_doors_shared (R40 — the import block lives there, not here).

Real chain only: preview build -> admin -> core Feign -> PostgreSQL.
Doors exercised (the empty-form create door of the same suite-dialog is
measured by test_r81_suite_mock_tool_doors_spectrum.py on main and is
deliberately not repeated here — R40 single source):
 1. edit door — the dialog re-opened prefilled with one seeded
 suite (attached case chips change the body height, so it is measured
 as its own form state);
 2. detail door — suite-detail-drawer opened from the name link; for a
 drawer the defect form is a reserved scrollbar gutter while the
 content still fits.
Three zero-tolerance checks ride every journey: 4xx/5xx, console
error/warning, browser Issues (assert_no_errors bundles all three).
"""
from conftest import hard_goto, row_cmd, MOUNT_BUDGET_MS
from r81_doors_shared import (  # noqa: F401  (single-source preamble)
    ADMIN_PASSWORD,
    BASE_URL,
    assert_dialog_zero_phantom_scrollbar,
    assert_no_errors,
    expect,
    inject_user_token,
    pytest,
    pytestmark,
)


def _goto_suites(page, pid):
    hard_goto(page, f"{BASE_URL}/#/cases?projectId={pid}&tab=suites")
    expect(page.locator('[data-test="suite-create-btn"]')).to_be_enabled(timeout=MOUNT_BUDGET_MS)


def _seed_project_suite(api_client, uniq):
    prj = api_client.post("/projects", json={
        "name": f"R81SU {uniq}", "code": f"RS{uniq.upper()}"})
    assert prj.json().get("code") == "0", f"project creation failed: {prj.text[:300]}"
    data = prj.json()["data"]
    pid = data["id"] if isinstance(data, dict) else data
    case = api_client.post("/cases", json={
        "projectId": pid, "title": f"R81SU case {uniq}",
        "precondition": "signed in", "expectedResult": "ok",
        "priority": 1, "confidence": 2, "endType": "web", "status": 1,
        "steps": [{"stepNo": 1, "description": "open /login", "isAssert": 0}]})
    assert case.json().get("code") == "0", f"case creation failed: {case.text[:300]}"
    case_id = case.json()["data"]["id"]
    env = api_client.post(f"/projects/{pid}/envs", json={
        "name": f"R81SU env {uniq}", "envType": 2,
        "baseUrl": f"https://r81-{uniq}.tp-local.test"})
    assert env.json().get("code") == "0", f"env creation failed: {env.text[:300]}"
    suite = api_client.post("/suites", json={
        "projectId": pid, "name": f"R81SU suite {uniq}",
        "caseIds": [case_id], "envIds": [env.json()["data"]],
        "defaultAssigneeIds": [], "status": 1})
    assert suite.json().get("code") == "0", f"suite creation failed: {suite.text[:300]}"
    return pid


def test_r81_suite_edit_dialog_door(page, collectors, api_client, uniq):
    suffix = uniq[:6]
    pid = None
    try:
        pid = _seed_project_suite(api_client, suffix)
        inject_user_token(page, "admin", ADMIN_PASSWORD)
        _goto_suites(page, pid)

        door = page.locator('[data-test="suite-dialog"]')
        row = page.locator('[data-test="suite-table"] tbody tr').filter(
            has_text=f"R81SU suite {suffix}").first
        expect(row).to_be_visible(timeout=MOUNT_BUDGET_MS)
        row.locator('[data-test="suite-edit-btn"]').click()
        expect(door).to_be_visible(timeout=MOUNT_BUDGET_MS)
        gauge = assert_dialog_zero_phantom_scrollbar(page, '[data-test="suite-dialog"]')
        assert gauge["kind"] == "dialog", f"unexpected door kind: {gauge}"
        page.keyboard.press("Escape")
        expect(door).to_be_hidden(timeout=5000)

        assert_no_errors(collectors, "R81 suite edit dialog door")
    finally:
        if pid is not None:
            api_client.delete(f"/projects/{pid}")


def test_r81_suite_detail_drawer_door(page, collectors, api_client, uniq):
    suffix = uniq[:6]
    pid = None
    try:
        pid = _seed_project_suite(api_client, suffix)
        inject_user_token(page, "admin", ADMIN_PASSWORD)
        _goto_suites(page, pid)

        row = page.locator('[data-test="suite-table"] tbody tr').filter(
            has_text=f"R81SU suite {suffix}").first
        expect(row).to_be_visible(timeout=MOUNT_BUDGET_MS)
        row.locator('[data-test="suite-name-link"]').click()
        drawer = page.locator('[data-test="suite-detail-drawer"]')
        expect(drawer).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(drawer).to_contain_text(f"R81SU suite {suffix}", timeout=MOUNT_BUDGET_MS)
        gauge = assert_dialog_zero_phantom_scrollbar(page, '[data-test="suite-detail-drawer"]')
        assert gauge["kind"] == "drawer", f"unexpected door kind: {gauge}"
        page.keyboard.press("Escape")
        expect(drawer).to_be_hidden(timeout=5000)

        assert_no_errors(collectors, "R81 suite detail drawer door")
    finally:
        if pid is not None:
            api_client.delete(f"/projects/{pid}")
