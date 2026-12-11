# -*- coding: utf-8 -*-
""" repayment door: R81 zero-phantom-scrollbar gauge on the plan-domain
doors (plan-list create wizard + plan-detail deviation dialog + plan-detail
assign dialog).

Form is the single-source gauge from dialog_geom.py via the shared R81
preamble r81_doors_shared (R40 — the import block lives there, not here).
Real chain only: preview build -> admin 8081 -> core Feign -> PostgreSQL.
Read/cancel only — no form is ever submitted; the only writes are a
throwaway project, its env and one draft plan row seeded through the API
(project deletion cascades, R37 baseline intact):

 1. create wizard — plan-wizard-dialog (step 0 body sits far below the
 height cap, so any reserved scrollbar gutter is a defect; Escape
 closes silently because nothing was typed — draft guard passes);
 2. deviation dialog — no root data-test anchor, so the door is the
 deviation-type radio group inside the form; the trigger button is
 seeded reachable via lockMode=2;
 3. assign dialog — door is the plan-assign-select inside it; a draft
 (status 1) plan keeps the assign entry visible; closed through the
 cancel footer button (never submits).

Three zero-tolerance checks ride the journey: 4xx/5xx, console
error/warning, browser Issues (assert_no_errors bundles all three).
"""
from conftest import (MOUNT_BUDGET_MS, click_after_mount)  # shared mount visibility budget defined in conftest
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


def test_r81_plan_doors_spectrum(page, collectors, api_client, uniq):
    suffix = uniq[:6]
    pid = None
    try:
        r = api_client.post("/projects", json={
            "name": f"R81 plan {suffix}", "code": f"R81P{suffix}"})
        assert r.json().get("code") == "0", f"project creation failed: {r.text[:300]}"
        d = r.json()["data"]
        pid = d["id"] if isinstance(d, dict) else d

        r = api_client.post(f"/projects/{pid}/envs", json={
            "name": f"R81P{suffix}", "envType": 2,
            "baseUrl": f"https://p-{suffix}.tp-local.test"})
        assert r.json().get("code") == "0", f"env creation failed: {r.text[:300]}"
        env_id = r.json()["data"]

        # lockMode=2 keeps the deviation entry reachable on the detail page.
        r = api_client.post("/plans", json={
            "projectId": pid, "name": f"R81 plan {suffix}",
            "targetVersion": "v0.1", "envIds": [env_id],
            "caseScope": {"phases": [1], "priorities": [], "tagIds": []},
            "lockMode": 2})
        assert r.json().get("code") == "0", f"plan seed failed: {r.text[:300]}"
        plan_id = r.json()["data"]["id"]

        inject_user_token(page, "admin", ADMIN_PASSWORD)

        # ── Door 1: create wizard on the list page (never submitted) ──
        page.goto(f"{BASE_URL}/#/plans?projectId={pid}",
                  wait_until="domcontentloaded")
        page.reload(wait_until="domcontentloaded")
        expect(page.locator('[data-test="plan-list-page"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
        create_btn = page.locator('[data-test="plan-create-btn"]')
        expect(create_btn).to_be_enabled(timeout=MOUNT_BUDGET_MS)
        click_after_mount(create_btn)
        wizard = page.locator('[data-test="plan-wizard-dialog"]')
        expect(wizard).to_be_visible(timeout=MOUNT_BUDGET_MS)
        gauge1 = assert_dialog_zero_phantom_scrollbar(
            page, '[data-test="plan-wizard-dialog"]')
        assert gauge1["kind"] == "dialog", f"unexpected door kind: {gauge1}"
        page.keyboard.press("Escape")
        expect(wizard).not_to_be_visible()

        # ── Plan detail page ──
        page.goto(f"{BASE_URL}/#/plans/{plan_id}", wait_until="domcontentloaded")
        expect(page.locator('[data-test="plan-detail-page"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)

        # ── Door 2: register-deviation dialog (no root anchor: door is the
        #    radio group inside the form) ──
        dev_btn = page.locator('[data-test="plan-deviation-add"]')
        expect(dev_btn).to_be_visible(timeout=MOUNT_BUDGET_MS)
        click_after_mount(dev_btn)
        dev_door = page.locator('[data-test="deviation-type"]')
        expect(dev_door).to_be_visible(timeout=MOUNT_BUDGET_MS)
        gauge2 = assert_dialog_zero_phantom_scrollbar(
            page, '[data-test="deviation-type"]')
        assert gauge2["kind"] == "dialog", f"unexpected door kind: {gauge2}"
        page.keyboard.press("Escape")
        expect(dev_door).not_to_be_visible()

        # ── Door 3: assign dialog (closed via the cancel footer button) ──
        assign_btn = page.locator('[data-test="plan-detail-assign"]')
        expect(assign_btn).to_be_visible(timeout=MOUNT_BUDGET_MS)
        assign_btn.click()
        asg_door = page.locator('[data-test="plan-assign-select"]')
        expect(asg_door).to_be_visible(timeout=MOUNT_BUDGET_MS)
        gauge3 = assert_dialog_zero_phantom_scrollbar(
            page, '[data-test="plan-assign-select"]')
        assert gauge3["kind"] == "dialog", f"unexpected door kind: {gauge3}"
        page.locator('[data-test="plan-assign-cancel"]').click()
        expect(asg_door).not_to_be_visible()

        assert_no_errors(collectors, "R81 plan doors")
    finally:
        if pid is not None:
            api_client.delete(f"/projects/{pid}")
