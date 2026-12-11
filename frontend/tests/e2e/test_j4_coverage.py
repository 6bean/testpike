
import re
import uuid

import httpx
import pytest
from conftest import (
    ADMIN_PASSWORD,
    ADMIN_USERNAME,
    API_BASE,
    BASE_URL,
    MOUNT_BUDGET_MS,
    assert_no_errors,
    click_after_mount,
    pick_project_in_header,
)
from playwright.sync_api import expect


def _mk_project(api):
    uniq = uuid.uuid4().hex[:8]
    name = f"J4矩阵_{uniq}"
    code = f"J4{uniq[:6].upper()}"
    r = api.post("/projects", json={"name": name, "code": code, "language": "zh-CN", "priority": "P1"})
    assert r.status_code == 200 and r.json().get("code") == "0", f"创建项目失败: {r.text[:300]}"
    return r.json()["data"], name


def _mk_requirement(api, pid, title, chapter):
    r = api.post(f"/projects/{pid}/requirements", json={
        "source": 3, "title": title, "acceptanceCriteria": f"{title}验收标准", "chapter": chapter,
    })
    assert r.status_code == 200 and r.json().get("code") == "0", f"创建需求失败: {r.text[:300]}"
    data = r.json()["data"]
    return data["id"] if isinstance(data, dict) else data


def _mk_case(api, pid, title):
    r = api.post("/cases", json={
        "projectId": pid, "title": title, "precondition": "前置", "expectedResult": "通过",
        "priority": 0, "confidence": 2, "endType": "web", "steps": [],
    })
    assert r.status_code == 200 and r.json().get("code") == "0", f"创建用例失败: {r.text[:300]}"
    data = r.json()["data"]
    return data["id"] if isinstance(data, dict) else data


def _link_case(api, req_id, case_id):
    r = api.post(f"/requirements/{req_id}/cases", json={"caseIds": [case_id]})
    assert r.status_code == 200 and r.json().get("code") == "0", f"关联用例失败: {r.text[:300]}"


@pytest.fixture
def prep_matrix(api_client):
    pass
    pid, name = _mk_project(api_client)
    req_a = _mk_requirement(api_client, pid, "需求A-登录", "认证")
    _mk_requirement(api_client, pid, "需求B-结算", "交易")
    case_id = _mk_case(api_client, pid, "用例-手机号登录")
    _link_case(api_client, req_a, case_id)
    return pid, name, req_a, case_id


def test_coverage_matrix_page(logged_in, collectors, prep_matrix):
    pass
    page = logged_in
    pid, name, req_a, case_id = prep_matrix
    test_name = "J4 覆盖矩阵页"

    page.goto(f"{BASE_URL}/#/coverage", wait_until="domcontentloaded")

    expect(page.locator('[data-test="coverage-page"]')).to_be_visible(timeout=15000)
    pick_project_in_header(page, name)

    expect(page.locator('[data-test="matrix-total"]')).to_have_text("2", timeout=15000)
    expect(page.locator('[data-test="matrix-covered"]')).to_have_text("1")
    expect(page.locator('[data-test="matrix-uncovered"]')).to_have_text("1")

    expect(page.locator('[data-test="matrix-table"] tbody tr')).to_have_count(4, timeout=15000)
    chapter_cells = page.locator('[data-test="matrix-table"] .matrix-chapter-cell').all_text_contents()
    assert any("认证" in c for c in chapter_cells), f"章节组缺失 认证: {chapter_cells}"
    assert any("交易" in c for c in chapter_cells), f"章节组缺失 交易: {chapter_cells}"
    assert page.locator('.matrix-case-header').count() == 1, "用例列应为 1 列"

    covered_row = page.locator('[data-test="matrix-table"] tbody tr:has-text("需求A-登录")')
    expect(covered_row.locator(".matrix-cell-check")).to_have_count(1, timeout=MOUNT_BUDGET_MS)
    uncovered_row = page.locator('[data-test="matrix-table"] tbody tr:has-text("需求B-结算")')
    uncovered_cls = " ".join(uncovered_row.get_attribute("class").split())
    assert "matrix-row-uncovered" in uncovered_cls, f"未覆盖行缺黄色高亮 class: {uncovered_cls}"
    expect(uncovered_row.locator('[data-test="matrix-generate-btn"]')).to_be_visible()

    click_after_mount(page.locator('[data-test="matrix-chapter-filter"]'))
    page.locator('.el-select-dropdown:visible .el-select-dropdown__item:has-text("交易")').first.click()
    expect(page.locator('[data-test="matrix-table"] .matrix-chapter-cell:has-text("认证")')).to_have_count(0, timeout=MOUNT_BUDGET_MS)  # no-cjk-keep: rendered Chinese UI text is the assertion target
    expect(page.locator('[data-test="matrix-table"] .matrix-chapter-cell:has-text("交易")').first).to_be_visible()
    page.locator('[data-test="matrix-chapter-filter"]').hover()
    page.locator('[data-test="matrix-chapter-filter"] .el-select__clear').click()
    expect(page.locator('[data-test="matrix-table"] .matrix-chapter-cell:has-text("认证")').first).to_be_visible(timeout=MOUNT_BUDGET_MS)  # no-cjk-keep: rendered Chinese UI text is the assertion target
    expect(page.locator('[data-test="matrix-table"] .matrix-chapter-cell:has-text("交易")').first).to_be_visible()

    page.locator('[data-test="matrix-priority-filter"]').click()
    page.locator('.el-select-dropdown:visible .el-select-dropdown__item:has-text("P0")').first.click()
    expect(page.locator('.matrix-case-header')).to_have_count(1, timeout=MOUNT_BUDGET_MS)
    page.locator('[data-test="matrix-priority-filter"]').hover()
    page.locator('[data-test="matrix-priority-filter"] .el-select__clear').click()
    expect(page.locator('.matrix-case-header')).to_have_count(1, timeout=MOUNT_BUDGET_MS)

    page.locator('[data-test="matrix-endtype-filter"]').click()
    page.locator('.el-select-dropdown:visible .el-select-dropdown__item:has-text("Web")').first.click()
    expect(page.locator('.matrix-case-header')).to_have_count(1, timeout=MOUNT_BUDGET_MS)
    page.locator('[data-test="matrix-endtype-filter"]').hover()
    page.locator('[data-test="matrix-endtype-filter"] .el-select__clear').click()
    expect(page.locator('.matrix-case-header')).to_have_count(1, timeout=MOUNT_BUDGET_MS)

    auth_group = page.locator('[data-test="matrix-table"] tbody tr:has-text("认证")').first
    auth_group.locator('[data-test="matrix-group-toggle"]').click()
    expect(page.locator('[data-test="matrix-table"] tbody tr:has-text("需求A-登录")')).to_have_count(0, timeout=MOUNT_BUDGET_MS)  # no-cjk-keep: rendered Chinese UI text is the assertion target
    auth_group.locator('[data-test="matrix-group-toggle"]').click()
    expect(page.locator('[data-test="matrix-table"] tbody tr:has-text("需求A-登录")')).to_have_count(1, timeout=MOUNT_BUDGET_MS)  # no-cjk-keep: rendered Chinese UI text is the assertion target

    uncovered_row = page.locator('[data-test="matrix-table"] tbody tr:has-text("需求B-结算")')
    uncovered_row.locator('[data-test="matrix-generate-btn"]').click()
    page.wait_for_url(f"**/#/ai/generate**", timeout=15000)
    expect(page.locator('[data-test="ai-gen-form"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
    # T396b + 2026-12-01: project lands via the header context deep link (the
    # in-page selector and the echo row both retired) — reload refreshes the
    # visible-domain snapshot, so the header selector itself carries the name.
    page.reload(wait_until="domcontentloaded")
    expect(page.locator('[data-test="project-ctx-select"]')).to_contain_text(name, timeout=MOUNT_BUDGET_MS)
    expect(page.locator('[data-test="owner-echo"]')).to_have_count(0)
    expect(page.locator('[data-test="ai-gen-requirement-select"]')).to_contain_text("需求B-结算", timeout=MOUNT_BUDGET_MS)  # no-cjk-keep: rendered Chinese UI text is the assertion target

    page.goto(f"{BASE_URL}/#/coverage", wait_until="domcontentloaded")
    pick_project_in_header(page, name)
    expect(page.locator('[data-test="matrix-total"]')).to_have_text("2", timeout=15000)
    expect(page.locator('[data-test="matrix-covered"]')).to_have_text("1")
    expect(page.locator('[data-test="matrix-uncovered"]')).to_have_text("1")

    assert_no_errors(collectors, test_name)


def test_coverage_matrix_grade_disclosure(logged_in, collectors, prep_matrix, api_client):
    """Evidence-grade disclosure: the fixed 0..3 distribution strip and the
    per-column header badge must agree with the matrix payload cell by cell,
    and the strip must shrink together with the filtered column set."""
    page = logged_in
    pid, name, req_a, case_id = prep_matrix
    test_name = "J4 覆盖矩阵证据分级披露"

    r = api_client.get(f"/projects/{pid}/coverage")
    assert r.status_code == 200 and r.json().get("code") == "0", f"覆盖矩阵接口失败: {r.text[:300]}"
    payload = r.json()["data"]
    dist = payload["gradeDistribution"]
    assert [d["grade"] for d in dist] == [0, 1, 2, 3], f"分级向量必须固定 0..3 补零: {dist}"
    assert sum(d["caseCount"] for d in dist) == len(payload["cases"]), f"分级合计应等于列数: {dist}"
    assert "evidenceGrade" in payload["cases"][0], f"用例列缺 evidenceGrade: {payload['cases'][0]}"

    page.goto(f"{BASE_URL}/#/coverage", wait_until="domcontentloaded")
    expect(page.locator('[data-test="coverage-page"]')).to_be_visible(timeout=15000)
    pick_project_in_header(page, name)
    expect(page.locator('[data-test="matrix-total"]')).to_have_text("2", timeout=15000)

    strip = page.locator('[data-test="matrix-grade-distribution"]')
    expect(strip).to_be_visible()
    for d in dist:
        chip = strip.locator(f'[data-test="matrix-grade-chip-{d["grade"]}"]')
        expect(chip).to_be_visible(timeout=5000)
        assert chip.inner_text().strip().endswith(str(d["caseCount"])), (
            f"分级格 {d['grade']} 文案应落账 {d['caseCount']}: {chip.inner_text()!r}")

    badge = page.locator('[data-test="matrix-grade-badge"]').first
    expect(badge).to_be_visible()
    assert badge.inner_text().strip(), "列头分级徽标不应为空"
    badge_cls = badge.get_attribute("class") or ""
    assert "el-tag--danger" in badge_cls, (
        f"新建立案 grade=0 应走红标（单源型别映射）: {badge_cls}")

    # Filter by an end type with no case: columns shrink (chapter filters
    # only rows), the vector keeps its 0..3 shape and every bucket is zero.
    r2 = api_client.get(f"/projects/{pid}/coverage", params={"endType": "mobile"})
    assert r2.status_code == 200 and r2.json().get("code") == "0", f"端型筛选接口失败: {r2.text[:300]}"
    dist2 = r2.json()["data"]["gradeDistribution"]
    assert [d["grade"] for d in dist2] == [0, 1, 2, 3], f"筛选后分级向量形态应守恒: {dist2}"
    assert all(d["caseCount"] == 0 for d in dist2), f"无列筛选下各档应为 0: {dist2}"

    click_after_mount(page.locator('[data-test="matrix-endtype-filter"]'))
    page.locator('.el-select-dropdown:visible .el-select-dropdown__item:has-text("Mobile")').first.click()
    # Wait for the filtered payload to land (skeleton up, then the vector
    # itself shrinks). Reading chip text before the reload completes reads
    # the pre-filter vector, which is a sync gap, not a product defect.
    expect(strip.locator('[data-test="matrix-grade-chip-0"]')).to_have_text(
        re.compile(r"0$"), timeout=MOUNT_BUDGET_MS)
    expect(page.locator('[data-test="matrix-grade-badge"]')).to_have_count(0, timeout=MOUNT_BUDGET_MS)
    for d in dist2:
        chip = strip.locator(f'[data-test="matrix-grade-chip-{d["grade"]}"]')
        expect(chip).to_be_visible(timeout=5000)
        assert chip.inner_text().strip().endswith("0"), (
            f"收缩后分级格 {d['grade']} 应归零: {chip.inner_text()!r}")
    page.locator('[data-test="matrix-endtype-filter"]').hover()
    page.locator('[data-test="matrix-endtype-filter"] .el-select__clear').click()
    expect(page.locator('[data-test="matrix-grade-badge"]')).to_have_count(1, timeout=MOUNT_BUDGET_MS)

    assert_no_errors(collectors, test_name)
