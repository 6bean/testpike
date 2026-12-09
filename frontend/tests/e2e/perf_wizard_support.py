"""Shared step driver for the perf scenario wizard E2E family (R40 single source).

Two specs that complete the wizard end to end (bulk import at worst scale and the
per-step parameter form) walk the identical gate-section sequence: assert the gate
step mounted, pick the isolation mode the whitelist allows -- the gate is
fail-closed, so the run would not pass precheck without it -- run the precheck,
wait for the gate result to render, then advance to the confirm step and submit.
Keeping that block duplicated drifted into two independent wait-budget sites, so
it lives exactly once here and both specs call it.
"""
from conftest import MOUNT_BUDGET_MS
from playwright.sync_api import expect


def drive_gate_to_submit(page):
    """Advance the wizard from the gate step through the submit click.

    The success toast assertion stays with each caller because the two specs
    assert different toast budgets on purpose.
    """
    expect(page.locator('[data-test="pw-step-gate"]')).to_be_visible()
    # declare the isolation mode the whitelist actually allows (gate is fail-closed)
    page.locator('[data-test="pw-isolation"]').click()
    page.locator('.el-select-dropdown:visible .el-select-dropdown__item',
                 has_text="压测标记头隔离").first.click()  # no-cjk-keep: rendered Chinese dropdown label is the click target
    page.locator('[data-test="pw-precheck"]').click()
    expect(page.locator('[data-test="pw-gate-result"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
    page.locator('[data-test="pw-next"]').click()
    expect(page.locator('[data-test="pw-step-confirm"]')).to_be_visible()
    page.locator('[data-test="pw-submit"]').click()
