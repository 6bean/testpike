"""Requirement batch delete spectrum (three journeys, real browser + real backend).

The admin bridge and the core per-row delete already landed; this file pins the
page face end to end with a genuine write path (no mocks):

S1  check three rows -> batch bar -> "Batch delete" -> confirm gate counts the
    selection -> success toast -> reload shows only the untouched rows, and the
    database ground truth is `deleted = 1` for exactly the three picked ids
    while the remaining row stays `deleted = 0`.
S2  cancelling the confirm gate writes nothing: the row count and the database
    flag stay exactly as before (cancel != delete).
S3  a partially stale selection reports per row: one of the two checked points
    is deleted through the API first, then the batch call moves the other and
    opens the per-row reason list instead of a plain success toast.

Fixtures live in a dedicated scratch project and are cleaned by id in finally
(R37: no shipped-table writes, no TRUNCATE).
"""

from conftest import MOUNT_BUDGET_MS, BASE_URL, ADMIN_PASSWORD, ADMIN_USERNAME, assert_no_errors, inject_user_token
from issues_monitor import assert_no_browser_issues
from playwright.sync_api import expect
from test_f2_extraction import make_project, sql


def _mk_requirement(api, pid, title):
    r = api.post(f"/projects/{pid}/requirements", json={"source": 3, "title": title})
    assert r.status_code == 200, f"requirement create failed: {r.status_code} {r.text[:300]}"
    body = r.json()
    assert body.get("code") == "0", f"requirement create business failure: {body.get('msg')}"
    return body["data"]


def _open_req_page(page, pid):
    """Deep link + reload (goto alone races the SPA boot on hash routes)."""
    inject_user_token(page, ADMIN_USERNAME, ADMIN_PASSWORD)
    page.goto(f"{BASE_URL}/#/requirements?projectId={pid}", wait_until="domcontentloaded")
    page.reload(wait_until="domcontentloaded")
    expect(page.locator('[data-test="req-page"]')).to_be_visible(timeout=15000)


def _rows(page):
    return page.locator('[data-test="req-table"] tbody tr.el-table__row')


def _check_row(page, title):
    _rows(page).filter(has_text=title).first.locator(".el-checkbox").click()


def _deleted_count(ids):
    joined = ",".join(str(i) for i in ids)
    return int(sql(f"SELECT count(*) FROM tp_requirement WHERE id IN ({joined}) AND deleted = 1").strip())


def _live_count(ids):
    joined = ",".join(str(i) for i in ids)
    return int(sql(f"SELECT count(*) FROM tp_requirement WHERE id IN ({joined}) AND deleted = 0").strip())


def test_batch_delete_moves_checked_rows_to_recycle_bin(page, collectors, api_client, uniq):
    """S1: three checked points move to the recycle bin; the untouched row stays."""
    ids = []
    try:
        pid = make_project(api_client, uniq, "BD1")
        created = [_mk_requirement(api_client, pid, f"批量删除需求{i}_{uniq}") for i in range(1, 5)]
        ids = [row["id"] for row in created]
        picked_titles = [row["title"] for row in created[:3]]

        _open_req_page(page, pid)
        expect(_rows(page)).to_have_count(4, timeout=15000)
        for title in picked_titles:
            _check_row(page, title)

        bar = page.locator('[data-test="req-batch-bar"]')
        expect(bar).to_be_visible(timeout=5000)
        expect(bar).to_contain_text("3")
        bar.locator('[data-test="req-batch-delete"]').click()

        box = page.locator(".el-message-box")
        expect(box).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(box).to_contain_text("3")  # the gate counts the selection
        box.locator(".el-message-box__btns .el-button--primary").click()
        expect(page.locator(".el-message--success").last).to_be_visible(timeout=15000)

        page.reload(wait_until="domcontentloaded")
        expect(_rows(page)).to_have_count(1, timeout=15000)
        expect(_rows(page)).to_contain_text(created[3]["title"])
        # Hard DB ground truth: the three picked rows are soft-deleted, the
        # untouched one is still live (reload alone could hide rows client side).
        assert _deleted_count(ids[:3]) == 3, f"picked rows not soft-deleted: {sql_log(ids)}"
        assert _live_count([ids[3]]) == 1, "the untouched row must stay live"

        assert_no_errors(collectors, "requirement batch delete S1")
        assert_no_browser_issues(collectors["browser_issues"], "requirement batch delete S1")
    finally:
        if ids:
            sql(f"DELETE FROM tp_requirement WHERE id IN ({','.join(str(i) for i in ids)})")


def test_batch_delete_cancel_writes_nothing(page, collectors, api_client, uniq):
    """S2: cancelling the confirm gate leaves rows and database untouched."""
    ids = []
    try:
        pid = make_project(api_client, uniq, "BD2")
        created = [_mk_requirement(api_client, pid, f"取消删除需求{i}_{uniq}") for i in range(1, 3)]
        ids = [row["id"] for row in created]

        _open_req_page(page, pid)
        expect(_rows(page)).to_have_count(2, timeout=15000)
        _check_row(page, created[0]["title"])
        page.locator('[data-test="req-batch-bar"] [data-test="req-batch-delete"]').click()

        box = page.locator(".el-message-box")
        expect(box).to_be_visible(timeout=MOUNT_BUDGET_MS)
        box.locator(".el-message-box__btns button:has-text(\"取消\")").click()
        expect(box).to_be_hidden(timeout=5000)
        # Nothing moved: the selection is still counted and the DB flag is 0.
        expect(page.locator('[data-test="req-batch-bar"]')).to_be_visible(timeout=5000)
        expect(_rows(page)).to_have_count(2)
        assert _deleted_count(ids) == 0, "cancel must not write"

        assert_no_errors(collectors, "requirement batch delete S2")
        assert_no_browser_issues(collectors["browser_issues"], "requirement batch delete S2")
    finally:
        if ids:
            sql(f"DELETE FROM tp_requirement WHERE id IN ({','.join(str(i) for i in ids)})")


def test_batch_delete_partial_stale_selection_lists_failures(page, collectors, api_client, uniq):
    """S3: one stale id in the selection -> per-row failure list, the other row moves."""
    ids = []
    try:
        pid = make_project(api_client, uniq, "BD3")
        created = [_mk_requirement(api_client, pid, f"部分失败需求{i}_{uniq}") for i in range(1, 3)]
        ids = [row["id"] for row in created]

        _open_req_page(page, pid)
        expect(_rows(page)).to_have_count(2, timeout=15000)
        for row in created:
            _check_row(page, row["title"])

        # One row is deleted behind the page's back (stale selection, real race).
        r = api_client.delete(f"/projects/{pid}/requirements/{created[0]['id']}")
        assert r.status_code == 200 and r.json().get("code") == "0", f"pre-delete failed: {r.text[:300]}"

        page.locator('[data-test="req-batch-bar"] [data-test="req-batch-delete"]').click()
        box = page.locator(".el-message-box")
        expect(box).to_be_visible(timeout=MOUNT_BUDGET_MS)
        box.locator(".el-message-box__btns .el-button--primary").click()

        dialog = page.locator('[data-test="req-batch-delete-result"]')
        expect(dialog).to_be_visible(timeout=15000)
        expect(page.locator('[data-test="req-batch-delete-summary"]')).to_contain_text("1")
        failed_rows = page.locator('[data-test="req-batch-delete-failed-table"] tbody tr')
        expect(failed_rows).to_have_count(1, timeout=5000)
        expect(failed_rows.first).to_contain_text(str(created[0]["id"]))
        # Recycle-bin semantics on the DB: the second point really moved.
        assert _deleted_count(ids) == 2, f"expected both rows soft-deleted: {sql_log(ids)}"

        page.locator('[data-test="req-batch-delete-close"]').click()
        expect(dialog).to_be_hidden(timeout=5000)

        assert_no_errors(collectors, "requirement batch delete S3")
        assert_no_browser_issues(collectors["browser_issues"], "requirement batch delete S3")
    finally:
        if ids:
            sql(f"DELETE FROM tp_requirement WHERE id IN ({','.join(str(i) for i in ids)})")


def sql_log(ids):
    """Diagnostic helper: current flags for the fixture ids."""
    joined = ",".join(str(i) for i in ids)
    return sql(f"SELECT id, deleted FROM tp_requirement WHERE id IN ({joined}) ORDER BY id").strip()
