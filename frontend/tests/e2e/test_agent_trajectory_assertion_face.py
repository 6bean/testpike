# E2E journey for the agent-trajectory assertion face (four row types).
# Covers: locale-rendered vocabulary, save-gate rejection of a malformed bound,
# accepted save, persistence round-trip and the stored JSON shape.
import json

import pytest
from playwright.sync_api import expect

from conftest import (
    click_after_mount,
    pick_apitest_collection,
    pick_apitest_request,
    pick_project_in_header,
)

from conftest import (
    BASE_URL,
    assert_no_errors,
    nav_to,
)
from conftest import MOUNT_BUDGET_MS

pytestmark = pytest.mark.timeout(300)


def _api_ok(r):
    assert r.status_code == 200 and str(r.json().get("code")) == "0", f"API failed: {r.text[:300]}"
    return r.json()["data"]


def _select(page, anchor, option_text):
    # Let any previous dropdown finish its fade-out first: while it is still
    # fading it matches ":visible" and `.first` may resolve into the stale
    # popup whose option turns invisible mid-click (flake seen on run 2).
    expect(page.locator(".el-select-dropdown:visible")).to_have_count(0, timeout=MOUNT_BUDGET_MS)
    page.locator(f'[data-test="{anchor}"]').click()
    option = page.locator(".el-select-dropdown:visible .el-select-dropdown__item:visible").filter(
        has_text=option_text
    ).first
    expect(option).to_be_visible(timeout=MOUNT_BUDGET_MS)
    option.click()


@pytest.fixture
def traj_project_collection(api_client, uniq):
    data = _api_ok(api_client.post("/projects", json={
        "name": f"TrajFace{uniq}", "code": f"TRJ{uniq.upper()}"}))
    pid = data["id"] if isinstance(data, dict) else data
    coll = _api_ok(api_client.post("/apitest/collections", json={
        "projectId": pid, "parentId": 0, "name": f"Coll{uniq}", "tags": ""}))
    yield pid, coll["id"]
    api_client.delete(f"/apitest/collections/{coll['id']}")
    api_client.delete(f"/projects/{pid}")


def test_trajectory_assertion_face_journey(logged_in, collectors, api_client, uniq, traj_project_collection):
    page = logged_in
    pid, coll_id = traj_project_collection

    # The fixture creates the project after the token was injected; a reload
    # re-runs loadMe so the header visible-project snapshot includes it.
    page.goto(f"{BASE_URL}/#/dashboard", wait_until="domcontentloaded")
    page.reload(wait_until="domcontentloaded")
    nav_to(page, "API 测试", "/api-test", '[data-test="api-test-page"]', submenu="执行测试")  # no-cjk-keep: rendered zh locale labels are the assertion subject

    project_name = f"TrajFace{uniq}"
    pick_project_in_header(page, project_name)
    pick_apitest_collection(page, f"Coll{uniq}")

    click_after_mount(page.locator('[data-test="apitest-new-request-btn"]'))
    page.locator('[data-test="apitest-request-name"]').fill(f"agent-chat-{uniq}")
    page.locator('[data-test="apitest-url-path"]').fill("/ai/agent/chat")

    # Row 0: tool_called. Vocabulary must come from the locale (label in the
    # dropdown + resolved example line), never a raw i18n key on screen.
    page.locator('[data-test="assertion-add-btn"]').click()
    _select(page, "assertion-type-0", "调用了指定工具")  # no-cjk-keep: rendered zh locale labels are the assertion subject
    expect(page.locator('[data-test="assertion-example-0"]')).to_contain_text("query_orders")
    page.locator('[data-test="assertion-expect-0"]').fill("query_orders")

    # Row 1: call_order with a pasted JSON array.
    page.locator('[data-test="assertion-add-btn"]').click()
    _select(page, "assertion-type-1", "工具调用顺序")  # no-cjk-keep: rendered zh locale labels are the assertion subject
    page.locator('[data-test="assertion-expect-1"]').fill('["search","quote"]')

    # Row 2: call_count_max, first with a bad bound (negative gate).
    page.locator('[data-test="assertion-add-btn"]').click()
    _select(page, "assertion-type-2", "工具调用次数上限")  # no-cjk-keep: rendered zh locale labels are the assertion subject
    page.locator('[data-test="assertion-expect-2"]').fill("abc")
    # Blur the focused control so the row validation runs; the neutral click
    # target that used to stand here (page description line) is gone.
    page.keyboard.press("Tab")
    err = page.locator('[data-test="assertion-error-2"]')
    expect(err).to_be_visible(timeout=5000)
    expect(err).to_contain_text("必须是不小于 0 的整数")  # no-cjk-keep: rendered zh locale sentence is the assertion subject (R83 UI language track)

    # Save must be blocked while the violation stands (error stays on screen).
    page.locator('[data-test="apitest-save-btn"]').click()
    expect(err).to_be_visible(timeout=3000)

    # Positive gate: fix the bound, add the terminal row, errors clear.
    page.locator('[data-test="assertion-expect-2"]').fill("5")
    page.locator('[data-test="assertion-add-btn"]').click()
    _select(page, "assertion-type-3", "终态无未闭合调用")  # no-cjk-keep: rendered zh locale labels are the assertion subject
    # Dismiss the select popper and leave the last control, as the retired
    # description-line click did.
    page.keyboard.press("Escape")
    for i in range(4):
        expect(page.locator(f'[data-test="assertion-error-{i}"]')).to_have_count(0)

    page.locator('[data-test="apitest-save-btn"]').click()
    expect(page.locator('.el-message:has-text("已保存")').first).to_be_visible(timeout=MOUNT_BUDGET_MS)  # no-cjk-keep: rendered zh locale labels are the assertion subject

    # Persistence round-trip through a cold reload.
    page.goto(f"{BASE_URL}/#/dashboard", wait_until="domcontentloaded")
    nav_to(page, "API 测试", "/api-test", '[data-test="api-test-page"]', submenu="执行测试")  # no-cjk-keep: rendered zh locale labels are the assertion subject
    pick_project_in_header(page, project_name)
    pick_apitest_collection(page, f"Coll{uniq}")
    pick_apitest_request(page, f"agent-chat-{uniq}")
    expect(page.locator('[data-test="assertion-row-3"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
    expect(page.locator('[data-test="assertion-type-0"]')).to_contain_text("调用了指定工具")  # no-cjk-keep: rendered zh locale labels are the assertion subject
    expect(page.locator('[data-test="assertion-expect-0"]')).to_have_value("query_orders")
    expect(page.locator('[data-test="assertion-expect-2"]')).to_have_value("5")

    reqs = _api_ok(api_client.get(f"/apitest/requests?collectionId={coll_id}"))
    assert len(reqs) == 1, f"expected 1 request in the collection, got {len(reqs)}"
    rid = reqs[0]["id"]
    detail = _api_ok(api_client.get(f"/apitest/requests/{rid}"))
    rows = json.loads(detail["assertionsJson"])
    by_type = {r["type"]: r for r in rows}
    assert len(rows) == 4, f"expected 4 persisted assertion rows, got: {rows}"
    assert by_type["tool_called"]["expect"] == "query_orders", rows
    assert by_type["call_order"]["expect"] == ["search", "quote"], rows
    assert by_type["call_count_max"]["expect"] == 5, rows
    assert "expect" not in by_type["terminal_closed"], rows

    _api_ok(api_client.delete(f"/apitest/requests/{rid}"))

    assert_no_errors(collectors, "trajectory assertion face E2E")
