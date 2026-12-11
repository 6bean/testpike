"""Shared browser helpers for the API Token page suites (R40 single source).

Two suites (detail/edit/rotate journey and the tool-pin spectrum) open the
same page and match the same table row; keeping one definition here stops the
journey anchors from drifting apart.
"""
from conftest import MOUNT_BUDGET_MS, nav_to
from playwright.sync_api import expect

PAGE_ANCHOR = '[data-test="api-token-page"]'
TABLE = '[data-test="token-table"]'


def open_token_page(page):
    nav_to(page, "API Token", "/api-tokens", PAGE_ANCHOR, submenu="系统管理")  # no-cjk-keep: product menu label is the click anchor
    expect(page.locator(TABLE)).to_be_visible(timeout=MOUNT_BUDGET_MS)


def token_row(page, name):
    return page.locator(f"{TABLE} tbody tr").filter(has_text=name).first
