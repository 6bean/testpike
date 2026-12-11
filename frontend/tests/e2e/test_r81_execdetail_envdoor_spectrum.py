# -*- coding: utf-8 -*-
""" repayment door: R81 zero-phantom-scrollbar gauge on the execution
center detail dialog and the project environment-create dialog.

Form is the single-source gauge from dialog_geom.py (R40, second consumer).
Real chain only: preview build -> admin 8081 -> core Feign -> PostgreSQL.
Read/cancel only — no door is ever confirmed; the only writes are the
throwaway project and its self-seeded case/task rows (deletion purges its
own rows, R37 baseline untouched):

 1. exec-detail dialog — the run list door of a terminal task booked by the
 fixture itself (create_terminal_exec_task). The old guard assumed the
 factory-builtin project always carries runtime exec rows; those rows are
 written by other journeys at run time and a fresh slot has none, which
 turned this anchor into a hidden runtime-data dependency (red on slot3
 while main slot0 stayed green). Self-seeding removes the dependency and
 keeps the door body static (terminal status, no live monitor coupling).
 2. env-create dialog — the same throwaway project opens on the environment
 tab by default; env-add opens the 480px create form. Five form items fit
 far below the height cap, so any scrollbar or reserved gutter here is the
 R81 defect form. Escape closes without a submit.

Three zero-tolerance checks ride the journey: 4xx/5xx, console
error/warning, browser Issues (assert_no_errors bundles all three).
"""
from conftest import (MOUNT_BUDGET_MS, create_terminal_exec_task, click_after_mount)  # shared budget + self-seed helper
from r81_doors_shared import (
    ADMIN_PASSWORD,
    BASE_URL,
    assert_dialog_zero_phantom_scrollbar,
    assert_no_errors,
    inject_user_token,
    expect,
)


def test_r81_exec_detail_and_env_create_doors(page, collectors, api_client, uniq):
    suffix = uniq[:6]
    pid = None
    try:
        # Self-seed first (R37): the throwaway project owns every row the
        # doors read, so a clean slot behaves exactly like a seasoned one.
        r = api_client.post("/projects", json={
            "name": f"R81 env door {suffix}", "code": f"R81E{suffix}"})
        assert r.json().get("code") == "0", f"project creation failed: {r.text[:300]}"
        d = r.json()["data"]
        pid = d["id"] if isinstance(d, dict) else d
        tid = create_terminal_exec_task(api_client, pid, uniq, "R81 exec door ")
        assert tid > 0, "terminal exec task seeding returned no row"

        inject_user_token(page, "admin", ADMIN_PASSWORD)

        # ── Door 1: exec-detail dialog on the run list (read/close) ──
        page.goto(f"{BASE_URL}/#/execution?projectId={pid}",
                  wait_until="domcontentloaded")
        detail_btn = page.locator('[data-test="exec-task-detail"]').first
        expect(detail_btn).to_be_visible(timeout=MOUNT_BUDGET_MS)
        click_after_mount(detail_btn)
        detail_dlg = page.locator('[data-test="exec-detail-dialog"]')
        expect(detail_dlg).to_be_visible(timeout=MOUNT_BUDGET_MS)
        gauge1 = assert_dialog_zero_phantom_scrollbar(
            page, '[data-test="exec-detail-dialog"]')
        assert gauge1["kind"] == "dialog", f"unexpected door kind: {gauge1}"
        close_btn = page.locator('[data-test="exec-detail-close"]')
        expect(close_btn).to_be_visible()
        close_btn.click()
        expect(detail_dlg).not_to_be_visible()

        # ── Door 2: env-create dialog on the same throwaway project ──
        page.goto(f"{BASE_URL}/#/projects/{pid}", wait_until="domcontentloaded")
        env_add = page.locator('[data-test="env-add"]')
        expect(env_add).to_be_visible(timeout=MOUNT_BUDGET_MS)
        click_after_mount(env_add)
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
