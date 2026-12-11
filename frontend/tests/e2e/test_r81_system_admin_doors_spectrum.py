# -*- coding: utf-8 -*-
""" repayment door: R81 zero-phantom-scrollbar gauge on the system
administration door family (configs, llm-configs, users, audit-logs,
scheduler-health, api-tokens).

Form is the single-source gauge from dialog_geom.py through the shared R81
preamble r81_doors_shared (R40 — import block lives there, not here).
Real chain only: preview build -> admin 8081 -> core Feign -> PostgreSQL.
Zero writes: every door is opened, measured, then dismissed with Escape,
so no config row, model row, user row, scheduler run or token secret is
ever created (R37 baseline tables untouched).

Doors exercised:
 1. config create — config-dialog (cancelled via Escape);
 2. config retention — retention-dialog (preview panel, cancelled);
 3. llm model create — llm-dialog (cancelled before any submit);
 4. golden ledger — golden-ledger-dialog (read-only ledger, Escape);
 5. user create — user-edit-dialog in create mode (cancelled);
 6. audit detail — audit-detail-dialog over the newest real row
 (the factory audit history is append-only,
 reading one row writes nothing);
 7. scheduler run — scheduler-run-dialog (opened, never confirmed);
 8. token create — token-create-dialog (cancelled, no secret is
 ever issued — token-plaintext-dialog stays
 unreachable by design).

Three zero-tolerance checks ride every journey: 4xx/5xx, console
error/warning, browser Issues (assert_no_errors bundles all three).
"""
from conftest import (MOUNT_BUDGET_MS, click_after_mount)  # shared mount visibility budget defined in conftest
from r81_doors_shared import (  # noqa: F401  (single-source preamble)
    BASE_URL,
    assert_dialog_zero_phantom_scrollbar,
    assert_no_errors,
    expect,
    open_page as _open_page,
    dismiss_door as _dismiss,
    pytest,
    pytestmark,
)


def test_r81_config_doors_spectrum(logged_in, collectors):
    page = logged_in
    _open_page(page, "configs", "config-page")
    expect(page.locator("[data-test='config-table']")).to_be_visible(timeout=MOUNT_BUDGET_MS)

    # --- door 1: config create dialog (cancel only)
    page.locator("[data-test='config-create']").click()
    dialog = "[data-test='config-dialog']"
    expect(page.locator(dialog)).to_be_visible(timeout=MOUNT_BUDGET_MS)
    assert_dialog_zero_phantom_scrollbar(page, dialog)
    _dismiss(page, dialog)

    # --- door 2: retention preview dialog (cancel only)
    page.locator("[data-test='config-retention-preview']").click()
    retention = "[data-test='retention-dialog']"
    expect(page.locator(retention)).to_be_visible(timeout=MOUNT_BUDGET_MS)
    assert_dialog_zero_phantom_scrollbar(page, retention)
    _dismiss(page, retention)

    assert_no_errors(collectors)


def test_r81_llm_config_doors_spectrum(logged_in, collectors):
    page = logged_in
    _open_page(page, "llm-configs", "llm-config-page")
    expect(page.locator("[data-test='llm-table']")).to_be_visible(timeout=MOUNT_BUDGET_MS)

    # --- door 3: model create dialog (cancel before any probe/submit)
    page.locator("[data-test='llm-create']").click()
    dialog = "[data-test='llm-dialog']"
    expect(page.locator(dialog)).to_be_visible(timeout=MOUNT_BUDGET_MS)
    assert_dialog_zero_phantom_scrollbar(page, dialog)
    _dismiss(page, dialog)

    # --- door 4: golden ledger dialog (read-only view, cancel)
    page.locator("[data-test='golden-ledger-open']").click()
    ledger = "[data-test='golden-ledger-dialog']"
    expect(page.locator(ledger)).to_be_visible(timeout=MOUNT_BUDGET_MS)
    assert_dialog_zero_phantom_scrollbar(page, ledger)
    _dismiss(page, ledger)

    assert_no_errors(collectors)


def test_r81_identity_ops_doors_spectrum(logged_in, collectors):
    page = logged_in

    # --- door 5: user create dialog (cancel only, no account written)
    _open_page(page, "users", "user-page")
    page.locator("[data-test='user-create-btn']").click()
    dialog = "[data-test='user-edit-dialog']"
    expect(page.locator(dialog)).to_be_visible(timeout=MOUNT_BUDGET_MS)
    assert_dialog_zero_phantom_scrollbar(page, dialog)
    _dismiss(page, dialog)

    # --- door 6: audit detail dialog over the newest real audit row
    _open_page(page, "audit-logs", "audit-page")
    open_detail = page.locator("[data-test='audit-detail']").first
    expect(open_detail).to_be_visible(timeout=MOUNT_BUDGET_MS)
    open_detail.click()
    detail = "[data-test='audit-detail-dialog']"
    expect(page.locator(detail)).to_be_visible(timeout=MOUNT_BUDGET_MS)
    assert_dialog_zero_phantom_scrollbar(page, detail)
    _dismiss(page, detail)

    # --- door 7: scheduler run dialog (opened, never confirmed)
    page.goto(f"{BASE_URL}/#/scheduler-health", wait_until="domcontentloaded")
    expect(page.locator("[data-test='scheduler-health-page']")).to_be_visible(
        timeout=MOUNT_BUDGET_MS
    )
    click_after_mount(page.locator("[data-test='scheduler-run-now-open']"))
    run = "[data-test='scheduler-run-dialog']"
    expect(page.locator(run)).to_be_visible(timeout=MOUNT_BUDGET_MS)
    assert_dialog_zero_phantom_scrollbar(page, run)
    _dismiss(page, run)

    # --- door 8: token create dialog (cancel, no secret issued)
    page.goto(f"{BASE_URL}/#/api-tokens", wait_until="domcontentloaded")
    expect(page.locator("[data-test='api-token-page']")).to_be_visible(timeout=MOUNT_BUDGET_MS)
    click_after_mount(page.locator("[data-test='token-create-open']"))
    token = "[data-test='token-create-dialog']"
    expect(page.locator(token)).to_be_visible(timeout=MOUNT_BUDGET_MS)
    assert_dialog_zero_phantom_scrollbar(page, token)
    _dismiss(page, token)

    assert_no_errors(collectors)
