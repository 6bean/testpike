"""Boot-gap acceptance for the header project selector render window.

The app shell mounts one ProjectSelect bound to the full visible-project
snapshot (an admin sees the whole catalog). Before the render-window fix the
selector bulk-mounted every snapshot row into el-select, whose option
registration is quadratic in the row count, so the synchronous mount froze
the shell for seconds — the pinned root cause of the site-wide navigation
timeout family (profiled 2026-12-09, vue.runtime/element-plus self time only,
application code under 100ms).

Contracts pinned here:
1. a cold boot of a data page under the shell paints its table within the
   wall-clock budget (a warm access first removes the vite lazy-compile
   artifact from the measurement);
2. the header selector popper never mounts more rows than the render window
   (default cap 100 plus selected rows, hard bound 150);
3. the standard monitors stay clean (4xx/5xx, console, Issues panel).
"""
import time

import pytest
from conftest import BASE_URL, MOUNT_BUDGET_MS, assert_no_errors
from conftest import click_after_mount
from playwright.sync_api import expect

pytestmark = pytest.mark.timeout(300)

POPPER_ROW_LIMIT = 150


def test_configs_boot_paints_within_budget_and_header_select_is_windowed(logged_in, page, collectors):
    # Warm pass: first hit on a route may sit in vite lazy-chunk compile,
    # which is a probe artifact (P16), not the settled boot cost.
    page.goto(f"{BASE_URL}/#/configs", wait_until="domcontentloaded")
    expect(page.locator(".el-table").first).to_be_visible(timeout=MOUNT_BUDGET_MS)

    # Measured pass: fresh document, cold shell mount. The hard bound is the
    # repo-wide mount budget: the pinned pathology was a 14s synchronous stall
    # (bulk-mounted selector snapshot), while the fixed shape measures 3.6-4.9s
    # for dev-server boot plus the page's own data fetch.
    page.goto("about:blank", wait_until="domcontentloaded")
    start = time.monotonic()
    page.goto(f"{BASE_URL}/#/configs", wait_until="domcontentloaded")
    expect(page.locator(".el-table").first).to_be_visible(timeout=MOUNT_BUDGET_MS)
    boot_ms = int((time.monotonic() - start) * 1000)
    assert boot_ms <= MOUNT_BUDGET_MS, f"shell boot to table took {boot_ms}ms (budget {MOUNT_BUDGET_MS}ms)"

    header_select = page.locator('[data-test="project-ctx-select"]')
    expect(header_select.locator(".el-select__wrapper")).to_be_visible()
    click_after_mount(header_select.locator(".el-select__wrapper"))
    # The shell also owns a program-context select whose closed popper keeps
    # hidden option rows in the body — count only the visible popper.
    popper_rows = page.locator("li.el-select-dropdown__item:visible")
    expect(popper_rows.first).to_be_visible()
    mounted = popper_rows.count()
    assert 0 < mounted <= POPPER_ROW_LIMIT, (
        f"header selector mounted {mounted} option rows, render window breached"
    )

    assert_no_errors(collectors, "project select render window")
