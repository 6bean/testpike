# -*- coding: utf-8 -*-
"""Shared preamble for the R81 door-repayment spectra (R40 single source).

The spectrum files kept duplicating the same import block plus the
per-file pytest defaults, which tripped the duplication gate as a third
identical copy. This module owns that preamble; every door spectrum
imports what it needs from here and keeps only its own journey body.
"""
from conftest import MOUNT_BUDGET_MS  # shared mount visibility budget defined in conftest
import pytest
from conftest import (  # noqa: F401  (re-exported for consumers)
    ADMIN_PASSWORD,
    BASE_URL,
    add_member,
    assert_no_errors,
    inject_user_token,
    mk_tester,
)
from dialog_geom import assert_dialog_zero_phantom_scrollbar  # noqa: F401
from playwright.sync_api import expect  # noqa: F401

pytestmark = pytest.mark.timeout(300)


def open_page(page, route, anchor):
    """Hash navigation right after the boot can race the async session
    restore (URL moves, view stays on the previous route, zero
    console/network evidence). One deterministic re-navigation closes the
    race; the anchor assertion itself stays hard (no conditional wrap).
    Single source shared by every door spectrum (R40)."""
    page.goto(f"{BASE_URL}/#{route}", wait_until="domcontentloaded")
    door = page.locator(f"[data-test='{anchor}']")
    try:
        expect(door).to_be_visible(timeout=8000)
    except AssertionError:
        page.goto(f"{BASE_URL}/#{route}", wait_until="domcontentloaded")
        expect(door).to_be_visible(timeout=MOUNT_BUDGET_MS)


def dismiss_door(page, door_sel):
    """Escape closes an untouched door silently (R28 idempotent close)."""
    page.keyboard.press("Escape")
    expect(page.locator(door_sel)).not_to_be_visible(timeout=MOUNT_BUDGET_MS)


def warm_boot(page):
    """Drive the cold-start SPA boot to completion before any door.

    Right after the token inject the first hash navigation races the
    /users/me visible-project snapshot: until it lands, project-scoped
    create buttons stay disabled and guards may bounce the deep link to
    the workspace. Boot on the app root, wait for the snapshot response
    and the rendered menu, so every subsequent deep link is a fast
    same-document navigation on a mounted app.
    """
    with page.expect_response(
            lambda r: "/api/v1/users/me" in r.url and r.status == 200,
            timeout=30000):
        page.goto(f"{BASE_URL}/#/", wait_until="domcontentloaded")
    menu = page.locator('[role="menubar"], .el-menu').first
    expect(menu).to_be_visible(timeout=MOUNT_BUDGET_MS)
