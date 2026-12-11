# -*- coding: utf-8 -*-
""" repayment door: R81 zero-phantom-scrollbar gauge on the case
management doors (auto-assign dialog + recycle drawer + clone dialog).

Form is the single-source gauge from dialog_geom.py (R40, second consumer).
Real chain only: preview build -> admin 8081 -> core Feign -> PostgreSQL.
Read/cancel only — no door is ever confirmed; the only writes are the
throwaway project and one case row seeded through the API (project
deletion purges them via ProjectServiceImpl, R37 baseline untouched):

 1. auto-assign dialog — case-auto-assign opens unconditionally on the
 list page; empty candidate rows are a legitimate body, a reserved
 gutter below the height cap is the defect form;
 2. recycle drawer — case-recycle-open (drawer branch of the gauge:
 fixed-height by design, only "fits yet reserves a gutter" is red);
 3. clone dialog — detail-clone on the case detail page opens
 prefilled in same-project mode; cancel never submits.

The env-select door stays a later door: reaching it requires a generated
script plus the resident fixture target, so it rides the script suite
when that chain is online (no silent skip — booked as a repayment door).

Three zero-tolerance checks ride the journey: 4xx/5xx, console
error/warning, browser Issues (assert_no_errors bundles all three).
"""
import pytest
from conftest import (
    ADMIN_PASSWORD,
    BASE_URL,
    MOUNT_BUDGET_MS,
    add_member,
    assert_no_errors,
    click_after_mount,
    inject_user_token,
    mk_tester,
)
from dialog_geom import assert_dialog_zero_phantom_scrollbar
from playwright.sync_api import expect

pytestmark = pytest.mark.timeout(300)


def test_r81_case_doors_spectrum(page, collectors, api_client, uniq):
    suffix = uniq[:6]
    title = f"R81 case door {suffix}"
    pid = None
    try:
        r = api_client.post("/projects", json={
            "name": f"R81 cases {suffix}", "code": f"R81C{suffix}"})
        assert r.json().get("code") == "0", f"project creation failed: {r.text[:300]}"
        d = r.json()["data"]
        pid = d["id"] if isinstance(d, dict) else d
        # The preview probe rejects a memberless project with a 400 business
        # refuse (no assignable test member); a real member keeps the door on
        # its legitimate happy body instead of whitelisting the 4xx.
        tester, _nick = mk_tester(api_client, uniq)
        add_member(api_client, pid, tester["id"] if isinstance(tester, dict) else tester)

        r = api_client.post("/cases", json={
            "projectId": pid, "title": title,
            "precondition": "seeded by the R81 door gauge",
            "expectedResult": "the dialog must not scroll",
            "priority": 1, "confidence": 2, "endType": "web",
            # status=1 keeps the row in the unassigned segment probed by
            # loadUnassignedCount, so the auto-assign door actually renders.
            "status": 1, "phase": 2,
            "steps": [{"stepNo": 1, "description": "open the door", "isAssert": 1}]})
        assert r.json().get("code") == "0", f"case seed failed: {r.text[:300]}"
        cid = r.json()["data"]["id"]

        inject_user_token(page, "admin", ADMIN_PASSWORD)
        page.goto(f"{BASE_URL}/#/cases?projectId={pid}",
                  wait_until="domcontentloaded")

        # ── Door 1: auto-assign dialog (never confirmed) ──
        assign_btn = page.locator('[data-test="case-auto-assign"]')
        expect(assign_btn).to_be_visible(timeout=MOUNT_BUDGET_MS)
        click_after_mount(assign_btn)
        assign_dlg = page.locator('[data-test="auto-assign-dialog"]')
        expect(assign_dlg).to_be_visible(timeout=MOUNT_BUDGET_MS)
        gauge1 = assert_dialog_zero_phantom_scrollbar(
            page, '[data-test="auto-assign-dialog"]')
        assert gauge1["kind"] == "dialog", f"unexpected door kind: {gauge1}"
        page.locator('[data-test="auto-assign-cancel"]').click()
        expect(assign_dlg).not_to_be_visible()

        # ── Door 2: recycle drawer (empty bin is a legitimate body) ──
        recycle_btn = page.locator('[data-test="case-recycle-open"]')
        expect(recycle_btn).to_be_enabled(timeout=MOUNT_BUDGET_MS)
        recycle_btn.click()
        drawer = page.locator('[data-test="case-recycle-drawer"]')
        expect(drawer).to_be_visible(timeout=MOUNT_BUDGET_MS)
        gauge2 = assert_dialog_zero_phantom_scrollbar(
            page, '[data-test="case-recycle-drawer"]')
        assert gauge2["kind"] == "drawer", f"unexpected door kind: {gauge2}"
        page.keyboard.press("Escape")
        expect(drawer).not_to_be_visible()

        # ── Door 3: clone dialog on the detail page (cancel, never submit) ──
        page.goto(f"{BASE_URL}/#/cases/{cid}", wait_until="domcontentloaded")
        clone_btn = page.locator('[data-test="detail-clone"]')
        expect(clone_btn).to_be_visible(timeout=MOUNT_BUDGET_MS)
        click_after_mount(clone_btn)
        clone_dlg = page.locator('[data-test="clone-dialog"]')
        expect(clone_dlg).to_be_visible(timeout=MOUNT_BUDGET_MS)
        gauge3 = assert_dialog_zero_phantom_scrollbar(
            page, '[data-test="clone-dialog"]')
        assert gauge3["kind"] == "dialog", f"unexpected door kind: {gauge3}"
        page.locator('[data-test="clone-cancel"]').click()
        expect(clone_dlg).not_to_be_visible()

        assert_no_errors(collectors, "R81 case doors")
    finally:
        if pid is not None:
            try:
                api_client.delete(f"/projects/{pid}")
            except Exception:
                pass
