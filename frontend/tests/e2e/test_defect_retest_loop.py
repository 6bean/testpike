# -*- coding: utf-8 -*-
"""Defect retest loop through the real chain: launch a retest batch from the
defect drawer, archive a conclusion, and let the fixed path close the defect
through its own state machine.

Chain: preview build -> admin (slot port) -> core Feign -> PostgreSQL.
Fixtures are seeded through the API inside a throwaway project (deleting the
project purges its defect rows, so the R37 baseline is untouched).

Assertions:
  1. launch creates one batch and a second click reuses it (same plan id,
     reused hint on screen) instead of creating a second plan;
  2. a "fixed" conclusion walks the defect to closed, the timeline shows the
     archived entry, and the launch button turns disabled with a hint;
  3. the conclusion dialog keeps the R81 gauge (no phantom scrollbar).

Zero-tolerance checks ride the journey: 4xx/5xx, console error/warning,
browser Issues (assert_no_errors bundles all three).
"""
import pytest
from conftest import (
    MOUNT_BUDGET_MS,
    ADMIN_PASSWORD,
    BASE_URL,
    assert_no_errors,
    inject_user_token,
)
from conftest import click_after_mount
from dialog_geom import assert_dialog_zero_phantom_scrollbar
from playwright.sync_api import expect

pytestmark = pytest.mark.timeout(300)

DEFECT_CLOSED = 5


def _project_id(api, uniq):
    r = api.post("/projects", json={
        "name": f"BI retest {uniq[:6]}", "code": f"BIRT{uniq[:6]}"})
    assert r.json().get("code") == "0", f"project creation failed: {r.text[:300]}"
    data = r.json()["data"]
    return data["id"] if isinstance(data, dict) else data


def _seed_case_and_env(api, pid, uniq):
    r = api.post(f"/projects/{pid}/envs", json={
        "name": f"retest-env-{uniq[:6]}", "envType": 2,
        "baseUrl": "https://retest.tp-local.test",
    })
    assert r.json().get("code") == "0", f"env creation failed: {r.text[:300]}"

    r = api.post("/cases", json={
        "projectId": pid, "title": f"retest case {uniq[:6]}",
        "precondition": "none", "expectedResult": "matches",
        "priority": 1, "confidence": 2, "endType": "web", "status": 3,
        "phase": 1,
        "steps": [{"stepNo": 1, "description": "open page", "isAssert": 1}],
    })
    assert r.json().get("code") == "0", f"case creation failed: {r.text[:300]}"
    return r.json()["data"]["id"]


def _seed_defect(api, pid, case_id, title):
    r = api.post("/defect-library", json={
        "projectId": pid, "title": title,
        "description": "seeded by the retest loop journey",
        "severity": 2, "caseId": case_id,
    })
    assert r.json().get("code") == "0", f"defect seed failed: {r.text[:300]}"
    data = r.json()["data"]
    return data["id"] if isinstance(data, dict) else data


def _retest_view(api, defect_id):
    r = api.get(f"/defect-library/{defect_id}/retest")
    assert r.json().get("code") == "0", f"retest read failed: {r.text[:300]}"
    return r.json()["data"]


def test_defect_retest_launch_reuse_conclusion_loop(page, collectors, api_client, uniq):
    title = f"BI retest defect {uniq[:6]}"
    pid = _project_id(api_client, uniq)
    try:
        case_id = _seed_case_and_env(api_client, pid, uniq)
        defect_id = _seed_defect(api_client, pid, case_id, title)

        inject_user_token(page, "admin", ADMIN_PASSWORD)
        page.goto(f"{BASE_URL}/#/defects?projectId={pid}",
                  wait_until="domcontentloaded")

        row = page.locator(".el-table__row", has_text=title).first
        expect(row).to_be_visible(timeout=MOUNT_BUDGET_MS)
        click_after_mount(row.locator('[data-test="defect-title-link"]'))

        drawer = page.locator('[data-test="defect-detail-drawer"]')
        expect(drawer).to_be_visible(timeout=MOUNT_BUDGET_MS)
        block = page.locator('[data-test="defect-retest-block"]')
        expect(block).to_be_visible(timeout=MOUNT_BUDGET_MS)

        # ── Launch one batch, then click again: the same batch is reused ──
        launch = page.locator('[data-test="defect-retest-launch"]')
        expect(launch).to_be_enabled(timeout=MOUNT_BUDGET_MS)
        launch.click()
        plan_link = page.locator('[data-test="defect-retest-plan-link"]')
        expect(plan_link).to_be_visible(timeout=MOUNT_BUDGET_MS)
        first_plan = plan_link.inner_text().strip()
        assert first_plan, "retest batch link rendered without a plan identity"

        first_plan_id = _retest_view(api_client, defect_id).get("planId")
        assert first_plan_id, "launch did not record a retest plan on the defect"

        launch.click()
        hint = page.locator('[data-test="defect-retest-message"]')
        expect(hint).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(plan_link).to_have_text(first_plan, timeout=MOUNT_BUDGET_MS)
        assert _retest_view(api_client, defect_id).get("planId") == first_plan_id, \
            "a second launch created a new retest batch instead of reusing the in-flight one"

        # ── Archive a "fixed" conclusion: the defect walks to closed ──
        page.locator('[data-test="defect-retest-record"]').click()
        dlg_sel = '[data-test="defect-retest-conclusion-dialog"]'
        dlg = page.locator(dlg_sel)
        expect(dlg).to_be_visible(timeout=MOUNT_BUDGET_MS)
        gauge = assert_dialog_zero_phantom_scrollbar(page, dlg_sel)
        assert gauge["kind"] == "dialog", f"unexpected door kind: {gauge}"

        page.locator(
            '[data-test="defect-retest-conclusion-radio"] .el-radio').nth(1).click()
        page.locator('[data-test="defect-retest-reason"]').fill(
            "retest passed on the fixed build")
        page.locator('[data-test="defect-retest-submit"]').click()
        expect(dlg).not_to_be_visible(timeout=MOUNT_BUDGET_MS)

        detail = api_client.get(f"/defect-library/{defect_id}").json()["data"]
        assert detail["status"] == DEFECT_CLOSED, \
            f"fixed conclusion did not close the defect: status={detail['status']}"

        expect(page.locator('[data-test="defect-retest-entry"]').first
               ).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(page.locator('[data-test="defect-detail-status"]')
               ).to_be_visible(timeout=MOUNT_BUDGET_MS)

        # ── Closed defects keep the launch door shut with a hint ──
        launch_after = page.locator('[data-test="defect-retest-launch"]')
        expect(launch_after).to_be_disabled(timeout=MOUNT_BUDGET_MS)
        launch_after.hover()
        expect(page.locator('.el-popper:visible').first).to_be_visible(timeout=5000)

        assert_no_errors(collectors, "defect retest loop")
    finally:
        api_client.delete(f"/projects/{pid}")
