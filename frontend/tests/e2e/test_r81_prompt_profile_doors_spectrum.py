# -*- coding: utf-8 -*-
""" repayment door: R81 zero-phantom-scrollbar geometry gauge wired to
the prompt-template management doors and the site-profile drawer doors.

Form is the single-source gauge from dialog_geom.py (R40). This round the
gauge gained a drawer branch: drawer panels are fixed-height containers by
design, so a real overflow scroll is legitimate there; the defect form is
a reserved scrollbar gutter while the content still fits. Dialog doors keep
the original byte-for-byte behaviour (the ledger suite re-runs in the same
window as the backward-compatibility proof).

Doors exercised on the real chain (vite dev -> admin 8081 -> core Feign
-> PostgreSQL):
 prompt-template page (global packs, factory baseline read-only):
 1. save dialog — prompt-tpl-save-dialog (create door, cancelled)
 2. detail drawer — prompt-tpl-detail-drawer (family -> versions ->
 view; full template body renders inside)
 page element library (throwaway project deep-linked per R30):
 3. profile drawer — SiteProfileDrawer body (.el-drawer)
 4. profile form — profile-form dialog inside the drawer (lg tier,
 cancelled, zero rows written)
Three zero-tolerance checks ride every journey: 4xx/5xx, console
error/warning, browser Issues.
"""
import uuid

import psycopg2
import pytest
from conftest import BASE_URL, assert_no_errors, MOUNT_BUDGET_MS, click_after_mount
from dialog_geom import assert_dialog_zero_phantom_scrollbar
from playwright.sync_api import expect
from web_element_ledger_kit import dsn, purge_ledger_fixture

pytestmark = pytest.mark.timeout(300)


@pytest.fixture()
def bare_project():
    """Throwaway project only (the profile doors never submit, so no
    element rows are needed). Purged by captured id; factory baseline
    projects untouched (R37)."""
    suffix = uuid.uuid4().hex[:8]
    with psycopg2.connect(dsn()) as conn, conn.cursor() as cur:
        cur.execute(
            "INSERT INTO tp_project (name, code, created_by) "
            "VALUES (%s, %s, 1) RETURNING id",
            (f"e2e-r81pp-{suffix}", f"e2e-r81pp-{suffix}"),
        )
        project_id = cur.fetchone()[0]
        conn.commit()
    yield project_id
    purge_ledger_fixture(project_id, [])


def _close_and_await(page, door_sel):
    page.keyboard.press("Escape")
    expect(page.locator(door_sel)).not_to_be_visible(timeout=MOUNT_BUDGET_MS)


def test_r81_prompt_template_doors_spectrum(logged_in, collectors):
    page = logged_in
    page.goto(f"{BASE_URL}/#/prompt-templates", wait_until="domcontentloaded")
    expect(page.locator("[data-test='prompt-tpl-page']")).to_be_visible(
        timeout=MOUNT_BUDGET_MS
    )
    expect(page.locator("[data-test='prompt-tpl-family-table']")).to_be_visible(
        timeout=MOUNT_BUDGET_MS
    )

    # --- door 1: save dialog (open + measure + cancel, zero writes)
    click_after_mount(page.locator("[data-test='prompt-tpl-new']"))
    save_dialog = "[data-test='prompt-tpl-save-dialog']"
    expect(page.locator(save_dialog)).to_be_visible(timeout=MOUNT_BUDGET_MS)
    assert_dialog_zero_phantom_scrollbar(page, save_dialog)
    page.locator("[data-test='prompt-tpl-save-cancel']").click()
    expect(page.locator(save_dialog)).not_to_be_visible(timeout=MOUNT_BUDGET_MS)

    # --- door 2: detail drawer over a real factory template
    page.locator("[data-test='prompt-tpl-open-family']").first.click()
    expect(page.locator("[data-test='prompt-tpl-table']")).to_be_visible(
        timeout=MOUNT_BUDGET_MS
    )
    page.locator("[data-test='prompt-tpl-view']").first.click()
    detail_drawer = "[data-test='prompt-tpl-detail-drawer']"
    expect(page.locator(detail_drawer)).to_be_visible(timeout=MOUNT_BUDGET_MS)
    expect(page.locator("[data-test='prompt-tpl-detail-content']")).to_be_visible(
        timeout=MOUNT_BUDGET_MS
    )
    assert_dialog_zero_phantom_scrollbar(page, detail_drawer)
    _close_and_await(page, detail_drawer)

    assert_no_errors(collectors)


def test_r81_site_profile_doors_spectrum(logged_in, collectors, bare_project):
    page = logged_in
    page.goto(
        f"{BASE_URL}/#/web-elements?projectId={bare_project}",
        wait_until="domcontentloaded",
    )
    expect(page.locator("[data-test='web-element-ledger-page']")).to_be_visible(
        timeout=MOUNT_BUDGET_MS
    )

    # --- door 3: the site-profile drawer body itself.
    # The preview build predates any anchor addition, so the panel is
    # pinned structurally: exactly one .el-drawer hosts the toolbar
    # (the AI chat dock and the tail drawer host different roots).
    click_after_mount(page.locator("[data-test='ledger-profile-btn']"))
    drawer = ".el-drawer:has([data-test='profile-toolbar'])"
    expect(page.locator(drawer)).to_be_visible(timeout=MOUNT_BUDGET_MS)
    expect(page.locator("[data-test='profile-toolbar']")).to_be_visible(
        timeout=MOUNT_BUDGET_MS
    )
    assert_dialog_zero_phantom_scrollbar(page, drawer)

    # --- door 4: create-profile dialog inside the drawer (cancel only)
    page.locator("[data-test='profile-create-btn']").click()
    form = "[data-test='profile-form']"
    expect(page.locator(form)).to_be_visible(timeout=MOUNT_BUDGET_MS)
    assert_dialog_zero_phantom_scrollbar(page, form)
    page.locator("[data-test='profile-form-cancel']").click()
    expect(page.locator(form)).not_to_be_visible(timeout=MOUNT_BUDGET_MS)

    _close_and_await(page, drawer)
    assert_no_errors(collectors)
