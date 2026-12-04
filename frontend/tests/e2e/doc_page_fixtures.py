"""Shared fixtures for the documents tab of the extraction page.

Single source (R40) for the helper family that several document-page
spectra duplicated: real multipart upload plus the Element Plus dropdown,
keyword filter, batch selection and toast waits the journeys share. Any
behavior fix (e.g. the wrapper-first select toggle) lands here once and
every consumer picks it up.
"""

import time

import httpx
from playwright.sync_api import expect

from conftest import API_BASE, BASE_URL

DOC_PAGE = f"{BASE_URL}/#/extraction?tab=documents"


def upload_doc(api_token, project_id, name, body, category=None):
    """Upload one markdown document through the real multipart endpoint."""
    data = {"projectId": str(project_id)}
    if category:
        data["category"] = category
    r = httpx.post(
        f"{API_BASE}/ai/documents",
        headers={"Authorization": f"Bearer {api_token}"},
        files={"file": (name, body.encode("utf-8"), "text/markdown")},
        data=data,
        timeout=60,
    )
    assert r.status_code == 200, f"upload {name} -> {r.status_code}: {r.text[:200]}"
    payload = r.json()
    assert payload.get("code") == "0", f"upload biz error: {payload}"
    return payload["data"]


def open_select(page, sel):
    """Open an Element Plus select and wait until its options are readable.

    The toggle lives on .el-select__wrapper in the EP2 DOM; clicking the
    component root raced the teleported dropdown and read zero items, so
    the wrapper is preferred whenever it exists.
    """
    wrapper = sel.locator(".el-select__wrapper")
    if wrapper.count():
        wrapper.first.click()
    else:
        sel.first.click()
    items = page.locator(".el-select-dropdown:visible .el-select-dropdown__item")
    expect(items.first).to_be_visible(timeout=5000)
    return items


def close_select(page):
    page.keyboard.press("Escape")


def search(page):
    page.locator('[data-test="doc-search-btn"]').click()


def clear_set_filter(page):
    """Drop the owning-set filter (the set column then reads the whole pool).
    Element Plus only mounts the clear icon while the select is hovered."""
    sel = page.locator('[data-test="doc-filter-set"]')
    sel.hover()
    clear = sel.locator(".el-select__clear")
    expect(clear).to_be_visible(timeout=5000)
    clear.click()
    search(page)


def keyword_rows(page, token):
    """Filter by keyword so an exact fixture segment sits on screen."""
    kw = page.locator('[data-test="doc-filter-keyword"]')
    kw.fill("")
    kw.fill(token)
    search(page)


def select_option_by_label(page, items, label):
    for i in range(items.count()):
        item = items.nth(i)
        # Match the display-name line; options may carry a second
        # description line that closed selects never show.
        if item.inner_text().strip().split("\n")[0].strip() == label:
            item.click()
            return
    raise AssertionError(f"option {label!r} not found among {items.count()} items")


def table_rows(page):
    return page.locator('[data-test="doc-table"] tbody tr')


def select_all_rows(page):
    page.locator('[data-test="doc-table"] thead .el-checkbox').first.click()
    expect(page.locator('[data-test="doc-set-batch-bar"]')).to_be_visible(timeout=5000)


def wait_success_toast(page):
    expect(page.locator(".el-message--success").last).to_be_visible(timeout=15000)


def purge_project_documents(api_client, pid):
    """Delete every fixture document through the real API, then purge the
    throwaway project and poll the document count back to zero.

    The project purge does not cascade tp_document rows (chunk rows follow
    via FK CASCADE), and it settles asynchronously after the DELETE
    response -- one cold read has seen 31 stale rows minutes before the
    project vanished -- so the helper polls to zero instead of asserting
    on a single read (test_i6_documents teardown precedent).
    """
    r = api_client.get(f"/ai/documents?projectId={pid}&page=1&size=200")
    for d in (r.json().get("data") or {}).get("list", []):
        api_client.delete(f"/ai/documents/{d['id']}")
    api_client.delete(f"/projects/{pid}/purge?force=true")
    total = None
    for _ in range(20):
        r = api_client.get(f"/ai/documents?projectId={pid}&page=1&size=5")
        total = (r.json().get("data") or {}).get("total")
        if total == 0:
            break
        time.sleep(0.5)
    assert total == 0, f"documents survived the project purge: total={total}"
