"""SE-3 acceptance: contract-version pickers search on the server.

A project with more contract versions than one page (51 > the 50-row page) must
still reach every version by name. Both doors are exercised in a real browser:
the shared stub wizard's contract table and the bulk data-enrichment dialog's
version picker. Before the keyword travelled to the server, the row created
first (oldest, page two) could not be reached at all.
"""
import json

import httpx
import pytest
from playwright.sync_api import expect

from conftest import (
    API_BASE,
    BASE_URL,
    assert_no_errors,
    assert_no_browser_issues,
)
from conftest import (
    MOUNT_BUDGET_MS,
    click_after_mount,
)  # shared mount/navigate wait budget
from test_mock_workbench_contract_import import _mk_project, _mk_space, _publish

pytestmark = pytest.mark.timeout(900)

SPEC_COUNT = 51

SPEC_DOC = {
    "openapi": "3.0.3",
    "info": {"title": "se3-contract", "version": "1.0.0"},
    "paths": {
        "/ping": {
            "get": {
                "responses": {"200": {"description": "ok"}},
            }
        }
    },
}


def _spec_doc(index: int) -> dict:
    """Distinct endpoint per contract: the upload door rejects a second
    contract defining an operation already taken, so 51 versions need 51 paths.
    """
    doc = json.loads(json.dumps(SPEC_DOC))
    doc["paths"] = {f"/se3-{index:02d}": doc["paths"]["/ping"]}
    return doc


def _upload_specs(api_client, pid: int) -> list[str]:
    """File SPEC_COUNT contract versions through the real upload door.

    Names carry the index so the journey can name the row that page one cannot
    hold: the list orders by updated_at DESC, so the first upload is the one
    that falls outside the 50-row page.
    """
    names = []
    for i in range(SPEC_COUNT):
        name = f"SE3契约{i:02d}"
        body = json.dumps(_spec_doc(i))
        r = httpx.post(
            f"{API_BASE}/api-specs",
            data={"projectId": str(pid), "name": name},
            files={"file": (f"se3-{i:02d}.json", body.encode("utf-8"), "application/json")},
            headers=api_client.headers,
            timeout=60,
        )
        assert r.status_code == 200, f"契约上传失败 #{i}: {r.status_code} {r.text[:300]}"
        payload = r.json()
        assert str(payload.get("code")) == "0", f"契约上传业务失败 #{i}: {payload.get('msg')}"
        names.append(name)
    return names


def test_contract_pickers_reach_versions_beyond_the_first_page(
    logged_in, collectors, api_client, uniq
):
    page = logged_in
    pid = _mk_project(api_client, f"SE3契约 {uniq}", f"SE3{uniq[:6].upper()}")
    space_name = f"se3-space-{uniq}"
    space_id = _mk_space(api_client, pid, space_name, f"se3-{uniq}")
    _publish(api_client, space_id)
    names = _upload_specs(api_client, pid)
    target = names[0]

    page.goto(
        f"{BASE_URL}/#/mock/spaces/{space_id}?projectId={pid}&tab=docs",
        wait_until="domcontentloaded",
    )
    expect(page.locator('[data-test="mock-docs-page"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)

    # ---- door 1: the stub wizard's contract table -------------------------
    click_after_mount(page.locator('[data-test="mock-docs-import-contract"]'))
    dialog = page.locator('[data-test="stub-direct-dialog"]')
    expect(dialog).to_be_visible(timeout=8000)
    expect(dialog.locator('[data-test="stub-direct-spec-search"]')).to_be_visible(timeout=8000)

    table = dialog.locator('[data-test="stub-direct-spec-table"]')
    expect(table).to_be_visible(timeout=15000)
    # The oldest version is page two: it must NOT be visible before searching,
    # otherwise this journey proves nothing about the server.
    expect(table).not_to_contain_text(target)

    # el-input forwards fall-through attributes to the inner <input> itself,
    # so the data-test hook is the field, not a wrapper around it.
    search = dialog.locator('input[data-test="stub-direct-spec-search"]')
    search.fill(target)
    expect(table).to_contain_text(target, timeout=15000)
    # The narrowed page is the answer, not a local filter over 50 stale rows.
    expect(table.locator('.el-table__body tr')).to_have_count(1, timeout=15000)
    dialog.locator('[data-test="stub-direct-spec-table"] .el-table__body tr').first.click()
    expect(dialog.locator('[data-test="stub-direct-spec-table"] .el-radio.is-checked')).to_have_count(
        1, timeout=8000
    )

    # A keyword with no match says so instead of claiming the project is empty.
    search.fill("no-such-contract-name")
    expect(dialog.locator('[data-test="stub-direct-spec-no-match"]')).to_be_visible(timeout=15000)
    expect(dialog.locator('[data-test="stub-direct-no-specs"]')).to_have_count(0)

    dialog.locator('[data-test="stub-direct-dialog"] [aria-label="Close"], .el-dialog__headerbtn').first.click()
    expect(dialog).to_be_hidden(timeout=8000)

    # ---- door 2: the bulk enrichment dialog's version picker --------------
    page.locator('[data-test="mock-docs-ai-bulk"]').click()
    bulk = page.locator('[data-test="mock-ai-bulk-dialog"]')
    expect(bulk).to_be_visible(timeout=8000)
    picker = bulk.locator('[data-test="mock-ai-bulk-spec"]')
    expect(picker).to_be_visible(timeout=15000)

    picker.click()
    input_box = picker.locator("input").first
    input_box.fill(target)
    # Remote search answers with the row that the open-time page could not hold.
    dropdown = page.locator(".el-select-dropdown:visible")
    expect(dropdown).to_contain_text(target, timeout=15000)
    dropdown.locator(".el-select-dropdown__item").filter(has_text=target).first.click()
    expect(bulk.locator('[data-test="mock-ai-bulk-spec-summary"]')).to_be_visible(timeout=8000)

    assert_no_errors(collectors, "contract pickers server search")
    assert_no_browser_issues(collectors.get("browser_issues", []), "contract pickers server search")
