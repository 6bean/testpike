"""Requirement-list selection state contract (R91), real browser + real backend.

The page-level wiring landed with unit contracts; this journey pins the same
promise in a real browser:

  Leg 1  a row checked on page 1 is still checked after a trip to page 2 and
         back, and the batch bar still counts one;
  Leg 2  the bar's cancel button drops the table's own checks (bar disappears
         and no rendered row stays selected);
  Leg 3  after cancelling, walking to page 2 and back keeps every row
         unselected -- a retained check would come back with reserve-selection
         and the bar would contradict the empty table.

Fixtures live in a dedicated scratch project, created through the API and
removed by id in finally (no shipped-table writes).
"""

from conftest import (
    MOUNT_BUDGET_MS, ADMIN_PASSWORD,
    ADMIN_USERNAME,
    BASE_URL,
    assert_no_errors,
    inject_user_token,
)
from issues_monitor import assert_no_browser_issues
from playwright.sync_api import expect
from test_f2_extraction import make_project, sql

ROWS = 12
PAGE_SIZE = 10


def _mk_requirement(api, pid, title):
    r = api.post(f"/projects/{pid}/requirements", json={"source": 3, "title": title})
    assert r.status_code == 200 and r.json().get("code") == "0", \
        f"requirement create failed: {r.status_code} {r.text[:300]}"
    return r.json()["data"]


def _open_req_page(page, pid):
    """Force the page size, then deep link + reload (goto alone races SPA boot)."""
    page.add_init_script("try{localStorage.setItem('tp-reqs-page-size','10')}catch(e){}")
    inject_user_token(page, ADMIN_USERNAME, ADMIN_PASSWORD)
    page.goto(f"{BASE_URL}/#/requirements?projectId={pid}", wait_until="domcontentloaded")
    page.reload(wait_until="domcontentloaded")
    expect(page.locator('[data-test="req-page"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)


def _rows(page):
    return page.locator('[data-test="req-table"] tbody tr.el-table__row')


def _checked(page):
    """Rows the table itself marks selected (selection column only)."""
    return page.locator(
        '[data-test="req-table"] tbody tr.el-table__row '
        "td.el-table-column--selection .el-checkbox.is-checked")


def _goto_page(page, number, expected_rows):
    page.locator(f'[data-test="req-pagination"] li.number:has-text("{number}")').first.click()
    expect(_rows(page)).to_have_count(expected_rows, timeout=MOUNT_BUDGET_MS)


def test_requirement_selection_survives_page_change_and_clears_on_cancel(
        page, collectors, api_client, uniq):
    ids = []
    try:
        pid = make_project(api_client, uniq, "RS")
        created = [_mk_requirement(api_client, pid, f"sel-req{i:02d}-{uniq}") for i in range(ROWS)]
        ids = [row["id"] for row in created]

        _open_req_page(page, pid)
        expect(_rows(page)).to_have_count(PAGE_SIZE, timeout=MOUNT_BUDGET_MS)
        bar = page.locator('[data-test="req-batch-bar"]')

        # Leg 1: check the first row, walk to page 2 and back.
        _rows(page).first.locator("td.el-table-column--selection .el-checkbox").click()
        expect(_checked(page)).to_have_count(1)
        expect(bar).to_be_visible(timeout=5000)
        expect(bar).to_contain_text("1")

        page.locator('[data-test="req-pagination"] li.number:has-text("2")').first.click()
        expect(_rows(page)).to_have_count(ROWS - PAGE_SIZE, timeout=MOUNT_BUDGET_MS)
        _goto_page(page, 1, PAGE_SIZE)
        expect(_checked(page)).to_have_count(1, timeout=MOUNT_BUDGET_MS)
        expect(bar).to_be_visible()
        expect(bar).to_contain_text("1")

        # Leg 2: the bar's cancel clears the table's own checked set too.
        page.locator('[data-test="req-clear-selection-btn"]').click()
        expect(bar).to_have_count(0, timeout=5000)
        expect(_checked(page)).to_have_count(0, timeout=MOUNT_BUDGET_MS)

        # Leg 3: a cancelled pick must not resurrect through reserved selection.
        _goto_page(page, 2, ROWS - PAGE_SIZE)
        _goto_page(page, 1, PAGE_SIZE)
        expect(_checked(page)).to_have_count(0, timeout=MOUNT_BUDGET_MS)
        expect(bar).to_have_count(0)

        # Ground truth: nothing was written by any of the above.
        joined = ",".join(str(i) for i in ids)
        live = int(sql(f"SELECT count(*) FROM tp_requirement WHERE id IN ({joined}) AND deleted = 0").strip())
        assert live == ROWS, f"selection legs must not write: {live}/{ROWS} live"

        assert_no_errors(collectors, "requirement selection contract")
        assert_no_browser_issues(collectors["browser_issues"], "requirement selection contract")
    finally:
        if ids:
            sql(f"DELETE FROM tp_requirement WHERE id IN ({','.join(str(i) for i in ids)})")
