# -*- coding: utf-8 -*-
""" repayment door: R81 zero-phantom-scrollbar gauge on the tool
management page doors (system-level + project tools, R34 union list).

Form is the single-source gauge from dialog_geom.py via the shared R81
preamble r81_doors_shared (R40 — the import block lives there, not here).

Real chain only: preview build -> admin -> core Feign -> PostgreSQL.
Doors exercised:
 1. detail door — tool-detail-drawer opened through the row command.
The empty-form create door of tool-form-dialog and the invocations /
test-run / invoke / confirm doors are measured by
test_r81_suite_mock_tool_doors_spectrum.py on main and are deliberately
not repeated here (R40 single source — that file is the one gauge home
for the tool command door family).

Three zero-tolerance checks ride every journey: 4xx/5xx, console
error/warning, browser Issues (assert_no_errors bundles all three).
"""
from conftest import hard_goto, row_cmd, MOUNT_BUDGET_MS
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


def _goto_tools(page):
    hard_goto(page, f"{BASE_URL}/#/tools")
    expect(page.locator('[data-test="tool-list-page"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)


def _search_row(page, name):
    page.fill('[data-test="tool-keyword"]', name)
    page.click('[data-test="tool-search"]')
    return page.locator('[data-test="tool-table"] tbody tr').filter(
        has_text=name).first


def _close_door(page, selector):
    page.keyboard.press("Escape")
    expect(page.locator(selector)).to_be_hidden(timeout=5000)


def _create_draft_tool(api_client, name):
    r = api_client.post("/tools", {
        "projectId": None, "name": name, "type": 1, "category": "e2e",
        "description": "R81 door repayment draft tool",
        "body": "## Purpose\nR81 geometry door fixture body\n", "submitNow": False})
    body = r.json()
    assert body["code"] == "0", f"draft tool creation failed: {body}"
    return body["data"]["id"]


def _cleanup_tool(api_client, tid):
    cur = api_client.get(f"/tools/{tid}").json()["data"]
    if cur["status"] == 3:
        rr = api_client.post(f"/tools/{tid}/retire?expectedVersion={cur['version']}").json()
        assert rr["code"] == "0", f"retire failed: {rr}"
        cur = rr["data"]
    dr = api_client.delete(f"/tools/{tid}?expectedVersion={cur['version']}").json()
    assert dr["code"] == "0", f"delete failed: {dr}"


def test_r81_tool_detail_drawer_door(page, collectors, api_client, uniq):
    suffix = uniq[:6]
    draft_name = f"R81Tool draft {suffix}"
    tid = None
    try:
        tid = _create_draft_tool(api_client, draft_name)
        inject_user_token(page, "admin", ADMIN_PASSWORD)
        _goto_tools(page)

        row = _search_row(page, draft_name)
        expect(row).to_be_visible(timeout=MOUNT_BUDGET_MS)
        row_cmd(page, row, "detail")
        drawer = page.locator('[data-test="tool-detail-drawer"]')
        expect(drawer).to_be_visible(timeout=MOUNT_BUDGET_MS)
        gauge = assert_dialog_zero_phantom_scrollbar(page, '[data-test="tool-detail-drawer"]')
        assert gauge["kind"] == "drawer", f"unexpected door kind: {gauge}"
        _close_door(page, '[data-test="tool-detail-drawer"]')

        assert_no_errors(collectors, "R81 tool detail drawer door")
    finally:
        if tid is not None:
            _cleanup_tool(api_client, tid)

