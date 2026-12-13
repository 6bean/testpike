"""Defect form case picker rides the shared remote-search selector.

The previous picker preloaded one capped page (50 rows) of the project's cases,
so any case past that page could not be picked at all. This journey builds a
project whose target case sits past the first page (created first, default order
is newest first) and proves the picker still reaches it by typing.

Asserts:
- typing a keyword finds the target case (server search, not a capped preload);
- choosing it and submitting lands the defect with that case bound;
- the case option list is not silently truncated to one page.
"""

import pytest
from conftest import ADMIN_PASSWORD, BASE_URL, api_login, assert_no_errors, pick_project_in_header
from conftest import MOUNT_BUDGET_MS  # shared mount/navigate wait budget
from playwright.sync_api import expect

pytestmark = pytest.mark.timeout(300)

from conftest import (
    API_ORIGIN,
    click_after_mount,
)  # single-source admin origin (slot-aware, lane-safe
API = API_ORIGIN
FILLER_COUNT = 55


def inject_token(page):
    for attempt in (1, 2):
        token = api_login("admin", ADMIN_PASSWORD)
        page.goto(f"{BASE_URL}/#/login", wait_until="domcontentloaded")
        page.evaluate(
            f"() => {{ localStorage.setItem('tp_access_token', '{token}');"
            f" localStorage.setItem('tp_onboarding_dismissed', '1') }}"
        )
        page.goto(f"{BASE_URL}/#/dashboard", wait_until="domcontentloaded")
        try:
            expect(page.locator('[data-test="my-project-table"]').first).to_be_visible(timeout=15000)
            return page
        except AssertionError:
            if attempt == 2:
                raise


def _new_case(api, pid, title, uniq):
    r = api.post("/cases", json={
        "projectId": pid, "title": title, "precondition": "无",
        "expectedResult": "符合预期", "priority": 2, "confidence": 2,
        "endType": "web", "status": 7, "phase": 1,
        "steps": [{"stepNo": 1, "description": "步骤", "isAssert": 1}],
    })
    assert r.json().get("code") == "0", f"建用例失败: {r.text[:300]}"
    return r.json()["data"]["id"]


def _build_project(api, uniq):
    project_name = f"SE3缺陷选择项目{uniq}"
    r = api.post("/projects", json={"name": project_name, "code": f"SE3{uniq[:6].upper()}"})
    assert r.status_code == 200 and r.json().get("code") == "0", f"建项目失败: {r.text[:300]}"
    pid = r.json()["data"]
    # Target case first: the default order is newest first, so every filler
    # built afterwards pushes it past the first page of fifty.
    target_title = f"SE3目标用例{uniq}"
    target_id = _new_case(api, pid, target_title, uniq)
    for i in range(FILLER_COUNT):
        _new_case(api, pid, f"SE3填充用例{i:02d}{uniq}", uniq)
    return pid, project_name, target_title, target_id


def test_defect_case_picker_reaches_case_past_first_page(page, collectors, api_client, uniq):
    pid, project_name, target_title, target_id = _build_project(api_client, uniq)
    try:
        inject_token(page)
        page.goto(f"{BASE_URL}/#/defects", wait_until="domcontentloaded")
        expect(page.locator('[data-test="defect-list-page"]')).to_be_visible(timeout=15000)
        pick_project_in_header(page, project_name)

        click_after_mount(page.locator('[data-test="defect-create-btn"]'))
        expect(page.locator('[data-test="defect-form-title"]')).to_be_visible(timeout=5000)
        page.locator('[data-test="defect-form-title"]').fill(f"SE3关联用例缺陷{uniq}")

        picker = page.locator('[data-test="defect-form-case"] input').first
        picker.click()
        picker.fill(target_title)
        option = page.locator('.el-select-dropdown:visible .el-select-dropdown__item:visible', has_text=target_title)
        expect(option.first).to_be_visible(timeout=8000)
        option.first.click()

        page.locator('[data-test="defect-form-submit"]').click()
        expect(page.locator('[data-test="defect-table"] tbody tr')).to_have_count(1, timeout=MOUNT_BUDGET_MS)
        expect(page.locator('[data-test="defect-table"] tbody tr').first).to_contain_text(f"SE3关联用例缺陷{uniq}")

        # The bound case id is what the defect stores: read it back through the
        # list API so the assertion does not depend on column rendering.
        r = api_client.get("/defect-library", params={"projectId": pid, "page": 1, "size": 10})
        assert r.json().get("code") == "0", r.text[:300]
        rows = r.json()["data"]["list"]
        assert len(rows) == 1, rows
        assert rows[0]["caseId"] == target_id, rows[0]

        assert_no_errors(collectors, "defect case picker past first page")
    finally:
        api_client.delete(f"/projects/{pid}")
