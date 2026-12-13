from playwright.sync_api import expect

from conftest import (
    ADMIN_PASSWORD,
    api_login,
    assert_no_errors,
    click_after_mount,
    inject_user_token,
)
from doc_page_fixtures import (
    DOC_PAGE,
    clear_set_filter,
    close_select,
    keyword_rows,
    open_select,
    purge_project_documents,
    search,
    select_all_rows,
    select_option_by_label,
    table_rows,
    upload_doc,
    wait_success_toast,
)
from issues_monitor import assert_no_browser_issues
from dialog_geom import gauge_dialog


def clear_set_filter(page):
    """Drop the owning-set filter (the set column then reads the whole pool).
    Element Plus only mounts the clear icon while the select is hovered."""
    sel = page.locator('[data-test="doc-filter-set"]')
    sel.hover()
    clear = sel.locator(".el-select__clear")
    expect(clear).to_be_visible(timeout=5000)
    clear.click()
    search(page)


def test_docset_journey_spectrum(page, collectors, api_client, uniq):
    """Document-set list-page journey at worst scale: owning column, one-click
    bundling into a brand-new set (one step), URL-restored set filter, and the
    confirmed detach — every step through the real UI over real uploads."""
    pid = None
    set_name = f"E2E集{uniq}"
    try:
        r = api_client.post(
            "/projects",
            json={"name": f"E2E文档集{uniq}", "code": f"DS{uniq[:8]}"},
        )
        assert r.json().get("code") == "0", f"create project failed: {r.text[:300]}"
        pid = r.json()["data"]

        token = api_login("admin", ADMIN_PASSWORD)
        # 32 rows = worst-scale segment; the token prefixes split the families
        # so each assertion below sees an exact, small row count.
        plans = (
            [f"e2e-dsA-{i}-{uniq}.md" for i in range(2)]
            + [f"e2e-dsB-0-{uniq}.md"]
            + [f"e2e-dsN-{i}-{uniq}.md" for i in range(29)]
        )
        for name in plans:
            body = (
                f"# {name}\n\n"
                f"Unique token {name}-{uniq}. Section one: ordering service "
                "checkout flow with a 15 minute payment timeout.\n\n"
                "## Section two\n\nRefund within 7 days is allowed.\n"
            )
            upload_doc(token, pid, name, body, "REFERENCE")

        inject_user_token(page, "admin", ADMIN_PASSWORD)
        page.goto(f"{DOC_PAGE}&projectId={pid}", wait_until="domcontentloaded")
        page.reload(wait_until="domcontentloaded")
        expect(page.locator('[data-test="doc-list-page"]')).to_be_visible(timeout=15000)

        # -- family 2 (column presence): every row names its owning set, not a
        # blank cell; total shows behind pagination. Uploads land in the
        # project's default set, so the invariant is "never blank" rather than
        # "ungrouped label" (the ungrouped label only appears after a detach).
        pagination = page.locator('[data-test="doc-pagination"]')
        expect(pagination).to_contain_text(str(len(plans)))
        expect(page.locator('[data-test="doc-set-none"]')).to_have_count(0)
        expect(page.locator('[data-test="doc-set-tag"]')).to_have_count(table_rows(page).count())

        # -- family 4 (new set one step): filter the two A rows, select them,
        # bundle them into a brand-new set typed straight into the dialog.
        keyword_rows(page, "e2e-dsA-")
        expect(table_rows(page)).to_have_count(2)
        select_all_rows(page)
        click_after_mount(page.locator('[data-test="doc-set-assign-btn"]'))
        dialog = page.locator('[data-test="doc-assign-dialog"]')
        expect(dialog).to_be_visible(timeout=5000)
        gauge_dialog(page, '[data-test="doc-assign-dialog"]', "doc-assign-dialog")
        dialog.locator('[data-test="doc-assign-newname"]').fill(set_name)
        dialog.locator('[data-test="doc-assign-confirm"]').click()
        wait_success_toast(page)
        expect(dialog).to_be_hidden(timeout=15000)
        # server reload lands quietly: both rows now show the owning-set tag
        set_tags = page.locator('[data-test="doc-set-tag"]')
        expect(set_tags).to_have_count(2, timeout=15000)
        assert set_name in set_tags.first.inner_text(), (
            f"owning column shows the wrong set: {set_tags.first.inner_text()!r}"
        )

        # -- family 1 (URL restore): picking the set in the filter writes
        # setId into the query; a reload restores the same two-row segment.
        items = open_select(page, page.locator('[data-test="doc-filter-set"]'))
        select_option_by_label(page, items, set_name)
        close_select(page)
        search(page)
        assert "setId=" in page.url, f"set filter never reached the URL: {page.url}"
        page.reload(wait_until="domcontentloaded")
        expect(table_rows(page)).to_have_count(2, timeout=15000)
        expect(page.locator('[data-test="doc-set-tag"]')).to_have_count(2)

        # -- family 3 (detach is confirmed): the batch unassign button opens a
        # message box naming the count; accepting returns rows to ungrouped.
        select_all_rows(page)
        page.locator('[data-test="doc-set-unassign-btn"]').click()
        box = page.locator(".el-message-box")
        expect(box).to_be_visible(timeout=5000)
        assert "2" in box.inner_text(), f"confirm text lost the row count: {box.inner_text()!r}"
        box.locator(".el-message-box__btns .el-button--primary").click()
        wait_success_toast(page)
        expect(page.locator('[data-test="doc-set-tag"]')).to_have_count(0, timeout=15000)
        # The list re-reads itself with no manual refresh, so the two rows leave
        # the set-filtered view the moment they stop belonging to that set.
        expect(table_rows(page)).to_have_count(0, timeout=15000)
        # Clearing the set filter is what shows them again: both rows are back in
        # the ungrouped pool and the owning column names that state.
        clear_set_filter(page)
        expect(table_rows(page)).to_have_count(2, timeout=15000)
        expect(page.locator('[data-test="doc-set-none"]')).to_have_count(2)

        # -- pick channel: bundling the B row into the existing set updates
        # the live count inside the dialog option (server single source).
        keyword_rows(page, "e2e-dsB-")
        expect(table_rows(page)).to_have_count(1)
        select_all_rows(page)
        page.locator('[data-test="doc-set-assign-btn"]').click()
        dialog = page.locator('[data-test="doc-assign-dialog"]')
        expect(dialog).to_be_visible(timeout=5000)
        pick_items = open_select(page, dialog.locator('[data-test="doc-assign-pick"]'))
        select_option_by_label(page, pick_items, f"{set_name} (0)")
        close_select(page)
        dialog.locator('[data-test="doc-assign-confirm"]').click()
        wait_success_toast(page)
        owned = page.locator('[data-test="doc-set-tag"]')
        expect(owned).to_have_count(1, timeout=15000)
        # The list re-reads itself after the assignment, so poll the cell text:
        # the count above is already satisfied by the pre-assignment row, and a
        # single inner_text() read would race that silent re-read.
        expect(owned.first).to_contain_text(set_name, timeout=15000)

        # -- three zero-tolerance monitors over the whole journey
        assert_no_errors(collectors, "docset journey spectrum")
        assert_no_browser_issues(collectors["browser_issues"], "docset journey spectrum")
    finally:
        if pid:
            # Sets first (delete keeps docs, detach semantics); the shared
            # purge helper then drops every fixture document through the
            # real API and polls the project purge to zero.
            r = api_client.get(f"/ai/doc-sets?projectId={pid}&page=1&size=200")
            for s in (r.json().get("data") or {}).get("list", []):
                api_client.delete(f"/ai/doc-sets/{s['id']}")
            purge_project_documents(api_client, pid)
