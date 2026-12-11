# -*- coding: utf-8 -*-
""" repayment door: R81 zero-phantom-scrollbar gauge on the extraction
page (requirement documents) doors.

Form is the single-source gauge from dialog_geom.py (R40, second consumer).
Doors exercised on the real chain (preview build -> admin 8081 -> core
Feign -> PostgreSQL), all read/cancel only, zero writes beyond the
throwaway fixture project (purged in finally, R37 baseline untouched):

 1. extract-preview dialog — extract-dialog (row action, closed by Esc)
 2. document-set drawer — doc-set-manage-drawer (drawer branch: only
 the "fits yet reserves a gutter" form is a
 defect; real overflow in a fixed panel is
 legitimate)
 3. create-set dialog — doc-set-create-dialog inside the drawer
 (cancelled)
 4. bundle-assign dialog — doc-assign-dialog from the batch bar
 (cancelled, selection cleared by close)

Three zero-tolerance checks ride the journey: 4xx/5xx, console
error/warning, browser Issues.
"""
import pytest
from conftest import (
    ADMIN_PASSWORD,
    BASE_URL,
    MOUNT_BUDGET_MS,
    api_login,
    assert_no_errors,
    inject_user_token,
)
from dialog_geom import assert_dialog_zero_phantom_scrollbar
from doc_page_fixtures import (
    DOC_PAGE,
    purge_project_documents,
    select_all_rows,
    upload_doc,
)
from playwright.sync_api import expect
from test_document_parse_visibility import _mk_project, _wait_terminal_parse

pytestmark = pytest.mark.timeout(300)


def _open_row_action(page, row_index, key):
    """Click a row action whether it renders inline or inside the
    overflow dropdown (both branches assert their own target)."""
    row = page.locator('[data-test="doc-table"] tbody tr').nth(row_index)
    btn = row.locator(f'[data-test="ra-{key}"]')
    if btn.count() and btn.first.is_visible():
        btn.first.click()
        return
    row.locator('[data-test="ra-more"]').click()
    item = page.locator(
        f'.el-dropdown-menu:visible [data-test="ra-{key}"]'
    )
    expect(item.first).to_be_visible(timeout=5000)
    item.first.click()


def test_r81_extraction_doors_spectrum(page, collectors, api_client, uniq):
    pid = _mk_project(api_client, uniq)
    try:
        token = api_login("admin", ADMIN_PASSWORD)
        body = (
            f"# extraction doors {uniq}\n\n"
            "Requirement one: the bundle directory must paginate at 20 "
            "rows with a keyword search.\n\n"
            "## Section two\n\nRequirement two: assigning a document to "
            "a bundle keeps the previous bundle membership auditable.\n"
        )
        doc = upload_doc(
            token, pid, f"e2e-r81doc-{uniq}.md", body, "REQUIREMENT_DOC"
        )
        status = _wait_terminal_parse(api_client, doc["id"], timeout_s=180)
        assert status == 1, (
            f"markdown parse did not reach parsed (status={status}); "
            "check the parse dispatch for this slot before re-running"
        )

        inject_user_token(page, "admin", ADMIN_PASSWORD)
        page.goto(
            f"{DOC_PAGE}&projectId={pid}", wait_until="domcontentloaded"
        )
        page.reload(wait_until="domcontentloaded")
        expect(page.locator('[data-test="doc-list-page"]')).to_be_visible(
            timeout=MOUNT_BUDGET_MS
        )
        expect(
            page.locator('[data-test="doc-table"] tbody tr').first
        ).to_be_visible(timeout=MOUNT_BUDGET_MS)

        # --- door 1: extract-preview dialog (open, measure, Esc; the
        # start-extraction button inside is never clicked)
        _open_row_action(page, 0, "extract")
        extract_dialog = '[data-test="extract-dialog"]'
        expect(page.locator(extract_dialog)).to_be_visible(timeout=MOUNT_BUDGET_MS)
        extract_gauge = assert_dialog_zero_phantom_scrollbar(
            page, extract_dialog
        )
        print(f"[GAUGE] extract-dialog {extract_gauge}", flush=True)
        page.keyboard.press("Escape")  # tp-first-input-exempt: keyboard dismiss of a dialog already gated by the mount-asserted visibility check above, no locator click budget applies
        expect(page.locator(extract_dialog)).not_to_be_visible(timeout=MOUNT_BUDGET_MS)

        # --- door 2 + 3: document-set drawer and its create dialog
        page.locator('[data-test="doc-set-manage-btn"]').click()
        drawer = '[data-test="doc-set-manage-drawer"]'
        expect(page.locator(drawer)).to_be_visible(timeout=MOUNT_BUDGET_MS)
        drawer_gauge = assert_dialog_zero_phantom_scrollbar(page, drawer)
        print(f"[GAUGE] doc-set-manage-drawer {drawer_gauge}", flush=True)
        page.locator('[data-test="doc-set-create-btn"]').click()
        create_dialog = '[data-test="doc-set-create-dialog"]'
        expect(page.locator(create_dialog)).to_be_visible(timeout=MOUNT_BUDGET_MS)
        create_gauge = assert_dialog_zero_phantom_scrollbar(
            page, create_dialog
        )
        print(f"[GAUGE] doc-set-create-dialog {create_gauge}", flush=True)
        page.locator('[data-test="doc-set-create-cancel"]').click()
        expect(page.locator(create_dialog)).not_to_be_visible(timeout=MOUNT_BUDGET_MS)
        page.keyboard.press("Escape")
        expect(page.locator(drawer)).not_to_be_visible(timeout=MOUNT_BUDGET_MS)

        # --- door 4: bundle-assign dialog from the batch bar
        select_all_rows(page)
        page.locator('[data-test="doc-set-assign-btn"]').click()
        assign_dialog = '[data-test="doc-assign-dialog"]'
        expect(page.locator(assign_dialog)).to_be_visible(timeout=MOUNT_BUDGET_MS)
        assign_gauge = assert_dialog_zero_phantom_scrollbar(
            page, assign_dialog
        )
        print(f"[GAUGE] doc-assign-dialog {assign_gauge}", flush=True)
        page.locator('[data-test="doc-assign-cancel"]').click()
        expect(page.locator(assign_dialog)).not_to_be_visible(timeout=MOUNT_BUDGET_MS)

        assert_no_errors(collectors)
    finally:
        purge_project_documents(api_client, pid)
