# -*- coding: utf-8 -*-
""" repayment door: R81 zero-phantom-scrollbar gauge on the defect
management doors (create dialog + edit dialog + detail drawer).

Form is the single-source gauge from dialog_geom.py (R40, second consumer).
Real chain only: preview build -> admin 8081 -> core Feign -> PostgreSQL.
Read/cancel only — no form is ever submitted and no transition is fired;
the only write is the throwaway defect row seeded through the API inside
a throwaway project (project deletion purges tp_defect rows via
ProjectServiceImpl, R37 baseline untouched):

 1. create dialog — defect-create-dialog (empty form is a legitimate
 body; a gutter reserved below the height cap is the defect form);
 2. edit dialog — defect-edit-dialog (opens prefilled from the row;
 Esc cancels through the dirty-state guard which stays silent while
 no field was touched);
 3. detail drawer — defect-detail-drawer (drawer branch of the gauge:
 only the "fits yet reserves a gutter" form is a defect there).

Three zero-tolerance checks ride the journey: 4xx/5xx, console
error/warning, browser Issues (assert_no_errors bundles all three).
"""
import pytest
from conftest import (
    ADMIN_PASSWORD,
    BASE_URL,
    MOUNT_BUDGET_MS,
    assert_no_errors,
    click_after_mount,
    inject_user_token,
)
from dialog_geom import assert_dialog_zero_phantom_scrollbar
from playwright.sync_api import expect

pytestmark = pytest.mark.timeout(300)


def test_r81_defect_doors_spectrum(page, collectors, api_client, uniq):
    suffix = uniq[:6]
    title = f"R81 defect {suffix}"
    pid = None
    try:
        r = api_client.post("/projects", json={
            "name": f"R81 defects {suffix}", "code": f"R81F{suffix}"})
        assert r.json().get("code") == "0", f"project creation failed: {r.text[:300]}"
        d = r.json()["data"]
        pid = d["id"] if isinstance(d, dict) else d

        r = api_client.post("/defect-library", json={
            "projectId": pid,
            "title": title,
            "description": "seeded by the R81 door gauge; body stays short so "
                           "the dialog must not scroll",
            "severity": 2,
        })
        assert r.json().get("code") == "0", f"defect seed failed: {r.text[:300]}"

        inject_user_token(page, "admin", ADMIN_PASSWORD)
        page.goto(f"{BASE_URL}/#/defects?projectId={pid}",
                  wait_until="domcontentloaded")

        # ── Door 1: create dialog (never submitted) ──
        create_btn = page.locator('[data-test="defect-create-btn"]')
        expect(create_btn).to_be_enabled(timeout=MOUNT_BUDGET_MS)
        click_after_mount(create_btn)
        create_dlg = page.locator('[data-test="defect-create-dialog"]')
        expect(create_dlg).to_be_visible(timeout=MOUNT_BUDGET_MS)
        gauge1 = assert_dialog_zero_phantom_scrollbar(
            page, '[data-test="defect-create-dialog"]')
        assert gauge1["kind"] == "dialog", f"unexpected door kind: {gauge1}"
        page.keyboard.press("Escape")
        expect(create_dlg).not_to_be_visible()

        # ── Door 2: edit dialog prefilled from the seeded row ──
        row = page.locator(".el-table__row", has_text=title).first
        expect(row).to_be_visible(timeout=MOUNT_BUDGET_MS)
        row.locator('[data-test="defect-edit-btn"]').click()
        edit_dlg = page.locator('[data-test="defect-edit-dialog"]')
        expect(edit_dlg).to_be_visible(timeout=MOUNT_BUDGET_MS)
        # Element Plus el-input forwards attrs onto the native input, so the
        # data-test anchor IS the input here (no inner layer to descend).
        expect(page.locator('[data-test="defect-edit-title"]')).to_have_value(title)
        gauge2 = assert_dialog_zero_phantom_scrollbar(
            page, '[data-test="defect-edit-dialog"]')
        assert gauge2["kind"] == "dialog", f"unexpected door kind: {gauge2}"
        page.keyboard.press("Escape")
        expect(edit_dlg).not_to_be_visible()

        # ── Door 3: detail drawer ──
        row.locator('[data-test="defect-detail-btn"]').click()
        drawer = page.locator('[data-test="defect-detail-drawer"]')
        expect(drawer).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(page.locator('[data-test="defect-detail-title"]')).to_contain_text(
            title, timeout=MOUNT_BUDGET_MS)
        gauge3 = assert_dialog_zero_phantom_scrollbar(
            page, '[data-test="defect-detail-drawer"]')
        assert gauge3["kind"] == "drawer", f"unexpected door kind: {gauge3}"
        page.keyboard.press("Escape")
        expect(drawer).not_to_be_visible()

        assert_no_errors(collectors, "R81 defect doors")
    finally:
        if pid is not None:
            try:
                api_client.delete(f"/projects/{pid}")
            except Exception:
                pass
