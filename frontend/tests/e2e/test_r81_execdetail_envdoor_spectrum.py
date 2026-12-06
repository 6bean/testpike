# -*- coding: utf-8 -*-
""" repayment door: R81 zero-phantom-scrollbar gauge on the execution
center detail dialog and the project environment-create dialog.

Form is the single-source gauge from dialog_geom.py (R40, second consumer).
Real chain only: preview build -> admin 8081 -> core Feign -> PostgreSQL.
Read/cancel only — no door is ever confirmed; the only write is the
throwaway project seeded through the API (deletion purges its own rows,
R37 baseline untouched):

 1. env-create dialog — projects/{pid} opens on the environment tab by
 default; env-add opens the 480px create form. Five form items fit far
 below the height cap, so any scrollbar or reserved gutter here is the
 R81 defect form. Escape closes without a submit.
 2. exec-detail dialog — the shipped builtin project (same anchor the
 residual-banner journey pins) keeps terminal execution rows, so the
 trial-tab detail door always has a body to measure. The detail view
 is content-heavy and may legitimately sit at the height cap; the
 gauge then asserts the footer stays on screen. Close button, never a
 rerun click.

Three zero-tolerance checks ride the journey: 4xx/5xx, console
error/warning, browser Issues (assert_no_errors bundles all three).
"""
from conftest import MOUNT_BUDGET_MS  # shared mount visibility budget defined in conftest
from r81_doors_shared import (
    ADMIN_PASSWORD,
    BASE_URL,
    assert_dialog_zero_phantom_scrollbar,
    assert_no_errors,
    inject_user_token,
    expect,
    pytestmark,
)

# Factory-builtin demo project; it ships terminal exec tasks used as the
# stable detail-door body (same pinned anchor as the WR-batch journey).
BUILTIN_PROJECT_ID = 201037


def test_r81_exec_detail_and_env_create_doors(page, collectors, api_client, uniq):
    suffix = uniq[:6]
    pid = None
    try:
        # Guard the shipped anchor before touching the UI (fail with a
        # plain sentence, not a silent empty-table pass).
        r = api_client.get("/executors/tasks", params={
            "projectId": BUILTIN_PROJECT_ID, "page": 1, "pageSize": 5})
        assert r.json().get("code") == "0", f"exec list probe failed: {r.text[:300]}"
        rows = (r.json().get("data") or {}).get("list") or []
        assert rows, "shipped anchor moved: builtin project has no exec rows"

        inject_user_token(page, "admin", ADMIN_PASSWORD)

        # ── Door 1: exec-detail dialog on the trial tab (read/cancel) ──
        page.goto(f"{BASE_URL}/#/execution?projectId={BUILTIN_PROJECT_ID}",
                  wait_until="domcontentloaded")
        detail_btn = page.locator('[data-test="exec-task-detail"]').first
        expect(detail_btn).to_be_visible(timeout=20000)
        detail_btn.click()
        detail_dlg = page.locator('[data-test="exec-detail-dialog"]')
        expect(detail_dlg).to_be_visible(timeout=MOUNT_BUDGET_MS)
        gauge1 = assert_dialog_zero_phantom_scrollbar(
            page, '[data-test="exec-detail-dialog"]')
        assert gauge1["kind"] == "dialog", f"unexpected door kind: {gauge1}"
        close_btn = page.locator('[data-test="exec-detail-close"]')
        expect(close_btn).to_be_visible()
        close_btn.click()
        expect(detail_dlg).not_to_be_visible()

        # ── Door 2: env-create dialog on a throwaway project ──
        r = api_client.post("/projects", json={
            "name": f"R81 env door {suffix}", "code": f"R81E{suffix}"})
        assert r.json().get("code") == "0", f"project creation failed: {r.text[:300]}"
        d = r.json()["data"]
        pid = d["id"] if isinstance(d, dict) else d
        page.goto(f"{BASE_URL}/#/projects/{pid}", wait_until="domcontentloaded")
        env_add = page.locator('[data-test="env-add"]')
        expect(env_add).to_be_visible(timeout=20000)
        env_add.click()
        env_dlg = page.locator('[data-test="env-dialog"]')
        expect(env_dlg).to_be_visible(timeout=MOUNT_BUDGET_MS)
        gauge2 = assert_dialog_zero_phantom_scrollbar(
            page, '[data-test="env-dialog"]')
        assert gauge2["kind"] == "dialog", f"unexpected door kind: {gauge2}"
        # Never submit: Escape closes the form, the dialog is destroyed on
        # close so no env row is ever written.
        page.keyboard.press("Escape")
        expect(env_dlg).not_to_be_visible()

        assert_no_errors(collectors, "R81 exec-detail and env-create doors")
    finally:
        if pid is not None:
            try:
                api_client.delete(f"/projects/{pid}")
            except Exception:
                pass
