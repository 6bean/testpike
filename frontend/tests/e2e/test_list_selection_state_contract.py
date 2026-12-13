"""Selection-state contract for list pages (R91).

Real chain only: admin -> core -> PostgreSQL -> the Vue app under test. Each
journey seeds its own project through the API, drives the page in a real
browser, and reads the table's own checkbox state back instead of trusting the
batch-bar text alone (the defect these assertions guard against is a bar that
says zero while rows still render checked).

Covered legs:
  1. cross-page retention — a row checked on page 1 stays checked after a trip
     to page 2 and back, and the menu count still reports one;
  2. derived count — the count the page shows is read off the checked set
     (checking/unchecking a row moves it in lockstep);
  3. scope change clears — a filter change drops both the count and the
     rendered checks, because the picked set belonged to the previous scope;
  4. reset clears — resetting the queue clears the table instance, not only the
     picked array.

  5. batch-bar cancel — the clear button on a bar drops the table's own
     checks, not only the picked array;
  6. same-parameter re-read — refreshing with unchanged filters keeps the
     checked rows and the derived count.

The tab-switch leg rides the case list page, whose tabbed selection store is
owned by the batch-delete batch; its journey ships with that page.
"""
import re

import pytest
from playwright.sync_api import expect

from conftest import (
    ADMIN_PASSWORD,
    TESTER_PASSWORD,
    api_login,
    assert_no_errors,
    inject_user_token,
    mk_tester,
    nav_to,
    pick_project_in_header,
)
from conftest import click_after_mount
from doc_page_fixtures import DOC_PAGE, purge_project_documents, upload_doc

pytestmark = pytest.mark.timeout(900)

DEFECT_ROWS = 25
DEFECT_PAGE_SIZE = 20
VISIBLE_OPTS = ".el-select-dropdown:visible .el-select-dropdown__item:visible"


def _ok(resp, what):
    assert resp.status_code == 200 and str(resp.json().get("code")) == "0", \
        f"{what}: {resp.text[:300]}"
    return resp.json()["data"]


def _mk_project(api, uniq):
    pid = _ok(api.post("/projects", json={"name": f"选态项目_{uniq}", "code": f"SEL{uniq[:6].upper()}"}),
              "创建项目失败")
    return pid, f"选态项目_{uniq}"


def _mk_defect(api, pid, uniq, idx):
    return _ok(api.post("/defect-library", json={
        "projectId": pid,
        "title": f"选态缺陷{idx:02d}_{uniq}",
        "description": f"选态回归_{uniq}",
        "severity": (idx % 4) + 1,
    }), "创建缺陷失败")


def _mk_case(api, pid, uniq, idx):
    return _ok(api.post("/cases", json={
        "projectId": pid,
        "title": f"选态用例{idx:02d}_{uniq}",
        "precondition": f"前置_{uniq}",
        "expectedResult": f"预期_{uniq}",
        "priority": idx % 3,
        "confidence": 2,
        "endType": "web",
        "status": 1,
        "steps": [{"stepNo": 1, "description": "打开页面", "isAssert": 0}],
    }), "创建用例失败")


def _checked_rows(page, table_test):
    """Rows the table itself marks selected, not row-scoped switches (usage, pins).

    The selection column is the only affordance whose state means "picked"; a
    row can carry unrelated toggle checkboxes that are also checked.
    """
    return page.locator(
        f'[data-test="{table_test}"] tbody tr.el-table__row td.el-table-column--selection .el-checkbox.is-checked')


def _export_count(page):
    """Open the export menu just long enough to read its selection count."""
    page.locator('[data-test="defect-export-btn"]').click()
    item = page.locator('[data-test="defect-export-ids"]')
    expect(item).to_be_visible()
    text = item.inner_text()
    page.keyboard.press("Escape")
    return text


def test_defect_selection_survives_page_change_and_clears_on_scope_change(
        logged_in, api_client, collectors, uniq):
    page = logged_in
    pid, pname = _mk_project(api_client, uniq)
    for i in range(DEFECT_ROWS):
        _mk_defect(api_client, pid, uniq, i)
    try:
        page.reload(wait_until="domcontentloaded")
        nav_to(page, "缺陷库", "/defects", '[data-test="defect-list-page"]', submenu="结果与缺陷")
        pick_project_in_header(page, pname)

        rows = page.locator('[data-test="defect-table"] tbody tr.el-table__row')
        expect(rows).to_have_count(DEFECT_PAGE_SIZE, timeout=15000)

        first_row = rows.first
        first_row.locator("td.el-table-column--selection .el-checkbox").click()
        expect(_checked_rows(page, "defect-table")).to_have_count(1)
        assert "1" in _export_count(page), "勾选后菜单计数应为 1"

        # Leg 1: walk to page 2 and back; the checked row must survive both
        # the rebuild and the round trip.
        page.locator('[data-test="defect-pagination"] li.number:has-text("2")').first.click()
        expect(rows).to_have_count(DEFECT_ROWS - DEFECT_PAGE_SIZE, timeout=15000)
        page.locator('[data-test="defect-pagination"] li.number:has-text("1")').first.click()
        expect(rows).to_have_count(DEFECT_PAGE_SIZE, timeout=15000)
        expect(_checked_rows(page, "defect-table")).to_have_count(1, timeout=5000)
        assert "1" in _export_count(page), "跨页返回后菜单计数应仍为 1"

        # Leg 2: the count follows the checked set both ways.
        rows.nth(1).locator("td.el-table-column--selection .el-checkbox").click()
        expect(_checked_rows(page, "defect-table")).to_have_count(2)
        assert "2" in _export_count(page), "再勾一行后菜单计数应为 2"
        rows.nth(1).locator("td.el-table-column--selection .el-checkbox").click()
        expect(_checked_rows(page, "defect-table")).to_have_count(1)
        assert "1" in _export_count(page), "取消一行后菜单计数应回到 1"

        # Leg 3: a filter change narrows the scope, so the picked set must go.
        page.locator('[data-test="defect-filter-status"]').click()
        page.locator(VISIBLE_OPTS).first.click()
        expect(_checked_rows(page, "defect-table")).to_have_count(0, timeout=8000)
        page.locator('[data-test="defect-export-btn"]').click()
        item = page.locator('[data-test="defect-export-ids"]')
        expect(item).to_be_visible()
        assert "0" in item.inner_text(), "筛选变更后菜单计数应归零"
        expect(item).to_have_class(re.compile(r"\bis-disabled\b"))
        page.keyboard.press("Escape")

        assert_no_errors(collectors, "缺陷库选态契约")
    finally:
        api_client.delete(f"/projects/{pid}/purge?force=true")


def test_document_batch_cancel_and_same_parameter_refresh(
        logged_in, api_client, collectors, uniq):
    page = logged_in
    pid, _ = _mk_project(api_client, uniq)
    token = api_login("admin", ADMIN_PASSWORD)
    for i in range(3):
        upload_doc(token, pid, f"sel-doc-{i}-{uniq}.md",
                   f"# selection doc {i} {uniq}\n\nselection regression sample {uniq} part {i}.\n")
    try:
        inject_user_token(page, "admin", ADMIN_PASSWORD)
        page.goto(f"{DOC_PAGE}&projectId={pid}", wait_until="domcontentloaded")
        page.reload(wait_until="domcontentloaded")
        expect(page.locator('[data-test="doc-list-page"]')).to_be_visible(timeout=15000)

        rows = page.locator('[data-test="doc-table"] tbody tr.el-table__row')
        expect(rows).to_have_count(3, timeout=15000)
        bar = page.locator('[data-test="doc-set-batch-bar"]')

        # Leg 5: the cancel button on the batch bar drops the rendered checks.
        for idx in (0, 1):
            click_after_mount(rows.nth(idx).locator("td.el-table-column--selection .el-checkbox"))
        expect(_checked_rows(page, "doc-table")).to_have_count(2)
        expect(bar).to_be_visible()
        assert "2" in bar.inner_text(), f"batch bar count should be 2: {bar.inner_text()!r}"

        page.locator('[data-test="doc-clear-selection-btn"]').click()
        expect(bar).to_have_count(0)
        expect(_checked_rows(page, "doc-table")).to_have_count(0, timeout=8000)

        # Leg 6: refreshing with the same filters is a re-read, not a scope
        # change — the pick and the count must survive it.
        rows.nth(0).locator("td.el-table-column--selection .el-checkbox").click()
        expect(_checked_rows(page, "doc-table")).to_have_count(1)
        page.locator('[data-test="doc-refresh-btn"]').click()
        expect(rows).to_have_count(3, timeout=15000)
        expect(_checked_rows(page, "doc-table")).to_have_count(1, timeout=8000)
        expect(bar).to_be_visible()
        assert "1" in bar.inner_text(), f"count should stay 1 after the same-filter re-read: {bar.inner_text()!r}"

        assert_no_errors(collectors, "document list selection contract")
    finally:
        purge_project_documents(api_client, pid)


def test_review_reset_clears_the_rendered_selection(logged_in, api_client, collectors, uniq):
    page = logged_in
    pid, pname = _mk_project(api_client, uniq)
    tid, _ = mk_tester(api_client, uniq, "sel")
    username = f"seltester_{uniq}"
    cases = [_mk_case(api_client, pid, uniq, i) for i in range(3)]
    try:
        _ok(api_client.post(f"/projects/{pid}/members", json={"userId": tid, "role": 2}),
            "负责人入项失败")
        for c in cases:
            _ok(api_client.post(f"/cases/{c['id']}/assign", json={"assigneeId": tid}),
                "分配失败")

        inject_user_token(page, username, TESTER_PASSWORD)
        nav_to(page, "评审工作台", "/review", '[data-test="review-page"]', submenu="设计用例")
        pick_project_in_header(page, pname)

        rows = page.locator('[data-test="review-table"] tbody tr.el-table__row')
        expect(rows).to_have_count(3, timeout=15000)
        rows.nth(0).locator(".el-checkbox").click()
        rows.nth(1).locator(".el-checkbox").click()
        expect(_checked_rows(page, "review-table")).to_have_count(2)
        expect(page.locator('[data-test="review-batch-pass"]')).to_contain_text("2")

        # Reset reloads the same queue: the table instance must drop the checks
        # too, otherwise the rows come back drawn as selected.
        page.locator('[data-test="review-reset"]').click()
        expect(rows).to_have_count(3, timeout=15000)
        expect(_checked_rows(page, "review-table")).to_have_count(0, timeout=8000)
        expect(page.locator('[data-test="review-batch-pass"]')).not_to_contain_text("（2）")

        assert_no_errors(collectors, "评审工作台选态契约")
    finally:
        api_client.delete(f"/projects/{pid}/purge?force=true")
        api_client.delete(f"/users/{tid}")
