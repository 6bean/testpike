# -*- coding: utf-8 -*-
""" repayment door: R81 zero-phantom-scrollbar gauge on the api-test
collection doors (launch dialog + run-history drawer).

Form is the single-source gauge from dialog_geom.py (R40, second consumer).
Real chain only: preview build -> admin 8081 -> core Feign -> PostgreSQL.
Read/cancel only — no run is launched, no write beyond the throwaway
fixture project (purged in finally, R37 baseline untouched):

 1. launch dialog — apitest-runset-dialog (opens on the preview card;
 Esc cancels, the launch button is never pressed so
 no executor traffic happens here);
 2. history drawer — apitest-runset-drawer (drawer branch of the gauge:
 only the "fits yet reserves a gutter" form is a
 defect; empty-ledger state is a legitimate body);
 3. spec-subscription drawer — apitest-subscription-drawer, reached from
 the datasource dropdown; the embedded panel lists
 spec subscriptions (empty list is a real body).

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

PLAIN = '[{"type":"status","op":"equals","expect":200}]'


def test_r81_apitest_runset_doors_spectrum(page, collectors, api_client, uniq):
    suffix = uniq[:6]
    pid = None
    try:
        r = api_client.post("/projects", json={
            "name": f"R81 doors {suffix}", "code": f"R81D{suffix}"})
        assert r.json().get("code") == "0", f"project creation failed: {r.text[:300]}"
        d = r.json()["data"]
        pid = d["id"] if isinstance(d, dict) else d

        r = api_client.post("/apitest/collections", json={
            "projectId": pid, "parentId": 0,
            "name": f"R81 collection {suffix}", "tags": ""})
        assert r.json().get("code") == "0", f"collection creation failed: {r.text[:300]}"
        col_id = r.json()["data"]["id"]

        for i in range(6):
            rr = api_client.post("/apitest/requests", json={
                "collectionId": col_id,
                "name": f"probe hop {i:02d}",
                "method": "POST",
                "urlPath": "/api/login",
                "headersJson": '[{"name":"Content-Type","value":"application/json"}]',
                "bodyText": '{"i":%d}' % i,
                "authJson": "{}",
                "assertionsJson": PLAIN,
            })
            assert rr.json().get("code") == "0", f"request seed failed: {rr.text[:300]}"

        inject_user_token(page, "admin", ADMIN_PASSWORD)
        page.goto(f"{BASE_URL}/#/api-test?projectId={pid}",
                  wait_until="domcontentloaded")

        # ── Door 1: launch dialog on its preview card ──
        run_btn = page.locator('[data-test="apitest-run-collection-btn"]')
        expect(run_btn).to_be_enabled(timeout=MOUNT_BUDGET_MS)
        click_after_mount(run_btn)
        dlg = page.locator('[data-test="apitest-runset-dialog"]')
        expect(dlg).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(page.locator('[data-test="apitest-runset-preview-row"]')).to_have_count(6)
        gauge = assert_dialog_zero_phantom_scrollbar(
            page, '[data-test="apitest-runset-dialog"]')
        assert gauge["kind"] == "dialog", f"unexpected door kind: {gauge}"
        page.keyboard.press("Escape")
        expect(dlg).not_to_be_visible()

        # ── Door 2: run-history drawer (empty ledger is a real body) ──
        page.locator('[data-test="apitest-runset-history-btn"]').click()
        drawer = page.locator('[data-test="apitest-runset-drawer"]')
        expect(drawer).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(page.locator('[data-test="apitest-runset-history-empty"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
        gauge2 = assert_dialog_zero_phantom_scrollbar(
            page, '[data-test="apitest-runset-drawer"]')
        assert gauge2["kind"] == "drawer", f"unexpected door kind: {gauge2}"
        page.keyboard.press("Escape")
        expect(drawer).not_to_be_visible()

        # ── Door 3: spec-subscription drawer (datasource dropdown entry) ──
        page.locator('[data-test="apitest-datasource-menu"]').first.click()
        sub_btn = page.locator('[data-test="apitest-subscription-btn"]')
        expect(sub_btn).to_be_enabled(timeout=MOUNT_BUDGET_MS)
        sub_btn.click()
        sub_drawer = page.locator('[data-test="apitest-subscription-drawer"]')
        expect(sub_drawer).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(page.locator('[data-test="spec-subscription-panel"]')).to_be_visible(
            timeout=MOUNT_BUDGET_MS)
        gauge3 = assert_dialog_zero_phantom_scrollbar(
            page, '[data-test="apitest-subscription-drawer"]')
        assert gauge3["kind"] == "drawer", f"unexpected door kind: {gauge3}"
        page.locator('[data-test="sub-close-btn"]').click()
        expect(sub_drawer).not_to_be_visible()

        assert_no_errors(collectors, "R81 apitest runset doors")
    finally:
        if pid is not None:
            try:
                api_client.delete(f"/projects/{pid}")
            except Exception:
                pass
