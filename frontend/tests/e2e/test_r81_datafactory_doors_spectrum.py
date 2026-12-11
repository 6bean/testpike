# -*- coding: utf-8 -*-
""" repayment door: R81 zero-phantom-scrollbar gauge on the data-factory
page doors (create dialog + detail drawer + history drawer).

Form is the single-source gauge from dialog_geom.py via the shared R81
preamble r81_doors_shared (R40 — import block lives there, not here).
Real chain only: preview build -> admin 8081 -> core Feign -> PostgreSQL.
Read/cancel only — no form is ever submitted and no factory is ever run;
the only writes are a throwaway project, its env and one API-type factory
row seeded through the API (project deletion cascades, R37 baseline intact):

 1. create dialog — datafactory-dialog (empty prefilled-free form, body
 sits far below the height cap, so any reserved scrollbar gutter is a
 defect; Escape closes silently since nothing was touched — R28);
 2. detail drawer — datafactory-detail-drawer (descriptions + short
 content preview; drawer branch of the gauge);
 3. history drawer — datafactory-history-drawer (zero runs seeded, so
 the empty branch must not reserve a scroll gutter either).

Three zero-tolerance checks ride the journey: 4xx/5xx, console
error/warning, browser Issues (assert_no_errors bundles all three).
"""
import json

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
from conftest import row_cmd, MOUNT_BUDGET_MS, click_after_mount


def test_r81_datafactory_doors_spectrum(page, collectors, api_client, uniq):
    suffix = uniq[:6]
    name = f"R81 factory {suffix}"
    pid = None
    try:
        r = api_client.post("/projects", json={
            "name": f"R81 factory {suffix}", "code": f"R81D{suffix}"})
        assert r.json().get("code") == "0", f"project creation failed: {r.text[:300]}"
        d = r.json()["data"]
        pid = d["id"] if isinstance(d, dict) else d

        r = api_client.post(f"/projects/{pid}/envs", json={
            "name": f"R81D{suffix}", "envType": 2,
            "baseUrl": f"https://t-{suffix}.tp-local.test"})
        assert r.json().get("code") == "0", f"env creation failed: {r.text[:300]}"
        env_id = r.json()["data"]

        content = json.dumps({
            "poolType": "R81", "method": "GET",
            "url": "https://t-r81.tp-local.test/orders",
            "headers": {}, "body": {}, "extractExpr": "$.data[*].orderNo",
        }, ensure_ascii=False)
        r = api_client.post("/data-factories", json={
            "projectId": pid, "envId": env_id, "type": 1,
            "name": name, "content": content})
        assert r.json().get("code") == "0", f"factory seed failed: {r.text[:300]}"

        inject_user_token(page, "admin", ADMIN_PASSWORD)
        page.goto(f"{BASE_URL}/#/data-factories?projectId={pid}",
                  wait_until="domcontentloaded")
        page.reload(wait_until="domcontentloaded")
        expect(page.locator('[data-test="datafactory-list-page"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)

        # ── Door 1: create dialog (never submitted) ──
        create_btn = page.locator('[data-test="datafactory-create-btn"]')
        expect(create_btn).to_be_enabled(timeout=MOUNT_BUDGET_MS)
        click_after_mount(create_btn)
        create_dlg = page.locator('[data-test="datafactory-dialog"]')
        expect(create_dlg).to_be_visible(timeout=MOUNT_BUDGET_MS)
        gauge1 = assert_dialog_zero_phantom_scrollbar(page, '[data-test="datafactory-dialog"]')
        assert gauge1["kind"] == "dialog", f"unexpected door kind: {gauge1}"
        page.keyboard.press("Escape")
        expect(create_dlg).not_to_be_visible()

        # ── Door 2: detail drawer from the seeded row ──
        row = page.locator('[data-test="datafactory-table"] tbody tr', has_text=name).first
        expect(row).to_be_visible(timeout=MOUNT_BUDGET_MS)
        row.locator('[data-test="datafactory-name-link"]').click()
        detail_drw = page.locator('[data-test="datafactory-detail-drawer"]')
        expect(detail_drw).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(page.locator('[data-test="datafactory-content-preview"]')).to_contain_text(
            "poolType", timeout=MOUNT_BUDGET_MS)
        gauge2 = assert_dialog_zero_phantom_scrollbar(page, '[data-test="datafactory-detail-drawer"]')
        assert gauge2["kind"] == "drawer", f"unexpected door kind: {gauge2}"
        page.keyboard.press("Escape")
        expect(detail_drw).to_be_hidden(timeout=5000)

        # ── Door 3: history drawer (zero runs — empty branch) ──
        row_cmd(page, row, "history")
        hist_drw = page.locator('[data-test="datafactory-history-drawer"]')
        expect(hist_drw).to_be_visible(timeout=MOUNT_BUDGET_MS)
        gauge3 = assert_dialog_zero_phantom_scrollbar(page, '[data-test="datafactory-history-drawer"]')
        assert gauge3["kind"] == "drawer", f"unexpected door kind: {gauge3}"
        page.keyboard.press("Escape")
        expect(hist_drw).to_be_hidden(timeout=5000)

        assert_no_errors(collectors, "R81 datafactory doors")
    finally:
        if pid is not None:
            api_client.delete(f"/projects/{pid}")
