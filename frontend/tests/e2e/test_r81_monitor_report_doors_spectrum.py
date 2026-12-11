# -*- coding: utf-8 -*-
""" repayment door: R81 zero-phantom-scrollbar gauge on the monitor and
test-report page doors (create wizard, target detail drawer, generate dialog,
report detail drawer).

Form is the single-source gauge from dialog_geom.py via the shared R81
preamble r81_doors_shared (R40 — import block lives there, not here).
Real chain only: preview build -> admin 8081 -> core Feign -> PostgreSQL.
The only writes are a throwaway project, its env, one disabled HTTP-type
monitor target and one custom-range report row, all seeded through the API
and cleaned up in teardown (target via its delete endpoint, report row via
the slot psql helper scoped to this throwaway project id only, project via
delete — R37 baseline tables untouched):

 1. monitor wizard — monitor-wizard (empty 4-step dialog, body sits far
 below the height cap, so any reserved scrollbar gutter is a defect;
 Escape closes silently since nothing was submitted);
 2. monitor detail — monitor-drawer (tile of the seeded disabled target;
 drawer branch of the gauge);
 3. report generate — report-gen-dialog (custom-range preset-free form;
 Escape closes, never submitted);
 4. report detail — report-detail-drawer (row of the seeded report;
 descriptions + section bodies in a draggable 640px drawer).

Three zero-tolerance checks ride the journey: 4xx/5xx, console
error/warning, browser Issues (assert_no_errors bundles all three).
"""
import datetime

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
from conftest import slot_psql, MOUNT_BUDGET_MS, click_after_mount


def test_r81_monitor_report_doors_spectrum(page, collectors, api_client, uniq):
    suffix = uniq[:6]
    pid = None
    target_id = None
    try:
        r = api_client.post("/projects", json={
            "name": f"R81 monrep {suffix}", "code": f"R81M{suffix}"})
        assert r.json().get("code") == "0", f"project creation failed: {r.text[:300]}"
        d = r.json()["data"]
        pid = d["id"] if isinstance(d, dict) else d

        r = api_client.post(f"/projects/{pid}/envs", json={
            "name": f"R81M{suffix}", "envType": 2,
            "baseUrl": f"https://m-{suffix}.tp-local.test"})
        assert r.json().get("code") == "0", f"env creation failed: {r.text[:300]}"
        env_id = r.json()["data"]

        r = api_client.post("/monitor/targets", json={
            "projectId": pid, "envId": env_id,
            "name": f"R81 target {suffix}", "targetType": "HTTP",
            "probeConfig": {"url": "http://127.0.0.1:8081/actuator/health"},
            "checkIntervalSeconds": 3600, "enabled": False})
        assert r.json().get("code") == "0", f"monitor target seed failed: {r.text[:300]}"
        target_id = r.json()["data"]

        today = datetime.date.today()
        r = api_client.post("/reports/generate", json={
            "projectId": pid, "rangeType": 2,
            "startTime": (today - datetime.timedelta(days=7)).isoformat(),
            "endTime": today.isoformat(),
            "title": f"R81 report {suffix}"})
        assert r.json().get("code") == "0", f"report seed failed: {r.text[:300]}"
        report = r.json()["data"]
        report_id = report["id"] if isinstance(report, dict) else report

        inject_user_token(page, "admin", ADMIN_PASSWORD)

        # ── Doors 1-2 on the monitor page ──
        page.goto(f"{BASE_URL}/#/monitor?projectId={pid}", wait_until="domcontentloaded")
        page.reload(wait_until="domcontentloaded")
        expect(page.locator('[data-test="monitor-page"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)

        create_btn = page.locator('[data-test="monitor-create-btn"]')
        expect(create_btn).to_be_enabled(timeout=MOUNT_BUDGET_MS)
        click_after_mount(create_btn)
        wizard = page.locator('[data-test="monitor-wizard"]')
        expect(wizard).to_be_visible(timeout=MOUNT_BUDGET_MS)
        gauge1 = assert_dialog_zero_phantom_scrollbar(page, '[data-test="monitor-wizard"]')
        assert gauge1["kind"] == "dialog", f"unexpected door kind: {gauge1}"
        page.keyboard.press("Escape")
        expect(wizard).not_to_be_visible()

        tile = page.locator('[data-test="monitor-tile"]', has_text=f"R81 target {suffix}").first
        expect(tile).to_be_visible(timeout=MOUNT_BUDGET_MS)
        tile.click()
        mon_drw = page.locator('[data-test="monitor-drawer"]')
        expect(mon_drw).to_be_visible(timeout=MOUNT_BUDGET_MS)
        gauge2 = assert_dialog_zero_phantom_scrollbar(page, '[data-test="monitor-drawer"]')
        assert gauge2["kind"] == "drawer", f"unexpected door kind: {gauge2}"
        page.keyboard.press("Escape")
        expect(mon_drw).to_be_hidden(timeout=5000)

        # ── Doors 3-4 on the test report page ──
        page.goto(f"{BASE_URL}/#/test-report?projectId={pid}", wait_until="domcontentloaded")
        page.reload(wait_until="domcontentloaded")
        expect(page.locator('[data-test="test-report-page"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)

        gen_btn = page.locator('[data-test="report-generate-btn"]')
        expect(gen_btn).to_be_enabled(timeout=MOUNT_BUDGET_MS)
        click_after_mount(gen_btn)
        gen_dlg = page.locator('[data-test="report-gen-dialog"]')
        expect(gen_dlg).to_be_visible(timeout=MOUNT_BUDGET_MS)
        gauge3 = assert_dialog_zero_phantom_scrollbar(page, '[data-test="report-gen-dialog"]')
        assert gauge3["kind"] == "dialog", f"unexpected door kind: {gauge3}"
        page.keyboard.press("Escape")
        expect(gen_dlg).not_to_be_visible()

        row = page.locator('[data-test="report-table"] tbody tr',
                           has_text=f"R81 report {suffix}").first
        expect(row).to_be_visible(timeout=MOUNT_BUDGET_MS)
        row.locator('[data-test="report-detail-btn"]').click()
        rep_drw = page.locator('[data-test="report-detail-drawer"]')
        expect(rep_drw).to_be_visible(timeout=MOUNT_BUDGET_MS)
        gauge4 = assert_dialog_zero_phantom_scrollbar(page, '[data-test="report-detail-drawer"]')
        assert gauge4["kind"] == "drawer", f"unexpected door kind: {gauge4}"
        page.keyboard.press("Escape")
        expect(rep_drw).to_be_hidden(timeout=5000)

        assert_no_errors(collectors, "R81 monitor/report doors")
    finally:
        if target_id is not None:
            api_client.delete(f"/monitor/targets/{target_id}")
        if pid is not None:
            slot_psql()(f"DELETE FROM tp_test_report WHERE project_id = {pid}")
            api_client.delete(f"/projects/{pid}")
