"""SE-3 acceptance: the inventory compare pickers read version chains on the server.

A contract keeps one version per import, so its chain grows without bound. When
the compare drawer opened it hauled the whole chain and both pickers offered a
bounded newest window — a version that fell outside that window could not be
named at all, on either side of the compare.

This journey imports VERSION_COUNT versions of one contract (each version owns a
distinct path, so every upload is a real new version), pins their creation
stamps to one fixed second-free-of-the-digit-one value so a version-number
keyword stays unambiguous, and then proves in a real browser:

  * both pickers open on a bounded window that cannot hold the oldest version;
  * typing its version number reaches it on either side;
  * the picked row keeps its label while the user narrows the picker again;
  * the picked row actually binds — the compare panel renders for that pair.
"""
import json

import httpx
import pytest
from playwright.sync_api import expect

from conftest import (
    MOUNT_BUDGET_MS,
    API_BASE,
    BASE_URL,
    assert_no_errors,
    assert_no_browser_issues,
    click_after_mount,
    sql_query,
)

pytestmark = pytest.mark.timeout(900)

VERSION_COUNT = 51
WINDOW = 50
# versions whose label carries the digit 1: 1, 10-19, 21, 31, 41, 51
ONE_KEYWORD_MATCHES = 15
# the previous picker opens with the second-newest version chosen (v50); the
# merge helper keeps that chosen row in the list, so its answer carries one more
PREV_PICKER_ANSWER = ONE_KEYWORD_MATCHES + 1
# every version shares this stamp; it holds no digit 1, so a "1" keyword
# matches version labels only and never the creation stamp
PINNED_STAMP = "2020-06-07 08:09:20"


def _spec_doc(index: int) -> dict:
    """Distinct endpoint per version: the upload door treats a repeated call of
    the same name as the next version, but identical bytes are rejected as a
    no-op, so each version needs its own content."""
    return {
        "openapi": "3.0.3",
        "info": {"title": f"se3-inventory-{index:02d}", "version": "1.0.0"},
        "paths": {f"/se3cmp-{index:02d}": {"get": {"responses": {"200": {"description": "ok"}}}}},
    }


def _mk_project(api, name: str, code: str) -> int:
    r = api.post("/projects", json={"name": name, "code": code})
    assert r.status_code == 200 and r.json().get("code") == "0", f"project failed: {r.text[:300]}"
    data = r.json()["data"]
    return data["id"] if isinstance(data, dict) else data


def _upload_versions(api, pid: int, name: str) -> None:
    """Import VERSION_COUNT versions of the same contract through the real door."""
    for i in range(VERSION_COUNT):
        body = json.dumps(_spec_doc(i))
        r = httpx.post(
            f"{API_BASE}/api-specs",
            data={"projectId": str(pid), "name": name},
            files={"file": (f"se3-inv-{i:02d}.json", body.encode("utf-8"), "application/json")},
            headers=api.headers,
            timeout=60,
        )
        assert r.status_code == 200, f"contract upload failed #{i}: {r.status_code} {r.text[:300]}"
        payload = r.json()
        assert str(payload.get("code")) == "0", f"contract upload rejected #{i}: {payload.get('msg')}"


def _pin_stamps(pid: int, name: str) -> None:
    """One stamp for the whole chain keeps the version-number keyword unambiguous.

    The search predicate matches the version label or the creation stamp, so a
    random stamp would answer "1" on most rows for reasons unrelated to the
    version number and the journey would prove nothing.
    """
    safe_name = name.replace("'", "''")
    sql_query(
        "UPDATE tp_api_spec SET created_at = TIMESTAMP "
        f"'{PINNED_STAMP}' WHERE project_id = {pid} AND name = '{safe_name}'"
    )
    chain = sql_query(
        "SELECT count(*) || '/' || min(spec_version) || '/' || max(spec_version) "
        f"FROM tp_api_spec WHERE project_id = {pid} AND name = '{safe_name}'"
    ).strip()
    assert chain.splitlines()[0] == f"{VERSION_COUNT}/1/{VERSION_COUNT}", f"chain seeding lost rows: {chain}"


def _pick_contract(page, name: str) -> None:
    select = page.locator('[data-test="api-inventory-filter-spec"]')
    select.click()
    box = select.locator("input").first
    expect(box).to_be_visible(timeout=8000)
    box.fill(name)
    dropdown = page.locator(".el-select-dropdown:visible").first
    expect(dropdown).to_contain_text(name, timeout=15000)
    dropdown.locator(".el-select-dropdown__item").filter(has_text=name).first.click()
    expect(page.locator('[data-test="api-inventory-coverage"]')).to_be_visible(timeout=30000)


def _open_picker(page, anchor: str):
    select = page.locator(f'[data-test="{anchor}"]')
    select.click()
    box = select.locator("input").first
    expect(box).to_be_visible(timeout=8000)
    dropdown = page.locator(".el-select-dropdown:visible").first
    return select, box, dropdown


def test_inventory_compare_pickers_reach_versions_outside_the_window(
    logged_in, collectors, api_client, uniq
):
    page = logged_in
    name = f"SE3清单契约{uniq}"
    pid = _mk_project(api_client, f"SE3清单项目{uniq}", f"INV{uniq[:5].upper()}")

    try:
        _upload_versions(api_client, pid, name)
        _pin_stamps(pid, name)

        url = f"{BASE_URL}/#/api-inventory?projectId={pid}"
        # warm the route once so its lazy chunk is compiled (P16)
        page.goto(url, wait_until="domcontentloaded")
        expect(page.locator('[data-test="api-inventory-page"]')).to_be_visible(timeout=60000)
        page.goto(url, wait_until="domcontentloaded")
        expect(page.locator('[data-test="api-inventory-page"]')).to_be_visible(timeout=30000)

        _pick_contract(page, name)
        click_after_mount(page.locator('[data-test="api-inventory-compare-btn"]'))
        expect(page.locator('[data-test="api-inventory-compare-drawer"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)

        # ---- door 1: the previous-version picker --------------------------
        prev, prev_box, dropdown = _open_picker(page, "api-inventory-compare-prev")
        # the open-time answer is capped at WINDOW newest versions, so the
        # oldest one (v1) is absent — otherwise this journey proves nothing
        expect(dropdown.locator(".el-select-dropdown__item")).to_have_count(WINDOW, timeout=15000)
        expect(dropdown).not_to_contain_text("v1 ·")

        prev_box.fill("1")
        # the narrowed page is the server's answer, not a filter over the
        # bounded window: it holds the oldest version, its siblings, and the
        # row already chosen (v50) that the merge helper keeps in place
        expect(dropdown.locator(".el-select-dropdown__item")).to_have_count(
            PREV_PICKER_ANSWER, timeout=15000)
        expect(dropdown).to_contain_text("v1 ·")
        dropdown.locator(".el-select-dropdown__item").filter(has_text="v1 ·").first.click()

        # the pick must bind: the compare panel renders for this pair
        expect(page.locator('[data-test="api-inventory-compare-counts"]')).to_be_visible(timeout=15000)
        expect(prev).to_contain_text("v1 ·")

        # a narrowed picker never drops what the user already picked
        prev, prev_box, dropdown = _open_picker(page, "api-inventory-compare-prev")
        prev_box.fill("5")
        expect(dropdown).to_contain_text("v5 ·", timeout=15000)
        expect(dropdown).to_contain_text("v1 ·", timeout=8000)

        # ---- door 2: the next-version picker -----------------------------
        page.keyboard.press("Escape")
        nxt, nxt_box, dropdown = _open_picker(page, "api-inventory-compare-next")
        nxt_box.fill("1")
        expect(dropdown.locator(".el-select-dropdown__item")).to_have_count(
            ONE_KEYWORD_MATCHES, timeout=15000)
        expect(dropdown).to_contain_text("v1 ·", timeout=8000)
        dropdown.locator(".el-select-dropdown__item").filter(has_text="v1 ·").first.click()
        expect(nxt).to_contain_text("v1 ·")
        # both sides naming the same version leaves nothing to compare: the
        # panel honestly steps out instead of rendering an empty diff
        expect(page.locator('[data-test="api-inventory-compare-counts"]')).to_have_count(0)

        # and a real pair binds again — move the previous side to the latest
        prev, prev_box, dropdown = _open_picker(page, "api-inventory-compare-prev")
        prev_box.fill("51")
        expect(dropdown).to_contain_text("v51 ·", timeout=15000)
        dropdown.locator(".el-select-dropdown__item").filter(has_text="v51 ·").first.click()
        expect(page.locator('[data-test="api-inventory-compare-counts"]')).to_be_visible(timeout=15000)

        assert_no_errors(collectors, "inventory compare pickers server search")
        assert_no_browser_issues(collectors.get("browser_issues", []),
                                 "inventory compare pickers server search")
    finally:
        api_client.delete(f"/projects/{pid}/purge?force=true")
