
import re
import time

from playwright.sync_api import expect
import pytest

from conftest import pick_project_in_header, BASE_URL, assert_no_errors, nav_to, sql_query, MOUNT_BUDGET_MS


GEN_SETTLE_TIMEOUT = 300000


def _mk_project(api, uniq):
    name = f"A3闭环_{uniq}"
    code = f"A3C{uniq[:6].upper()}"
    r = api.post("/projects", json={"name": name, "code": code})
    assert r.status_code == 200 and r.json().get("code") == "0", f"创建项目失败: {r.text[:300]}"
    return r.json()["data"], name


def _mk_requirement(api, pid, title, chapter, criteria):
    r = api.post(f"/projects/{pid}/requirements", json={
        "source": 3, "title": title, "acceptanceCriteria": criteria, "chapter": chapter,
    })
    assert r.status_code == 200 and r.json().get("code") == "0", f"创建需求失败: {r.text[:300]}"
    data = r.json()["data"]
    return data["id"] if isinstance(data, dict) else data


def _to_coverage(page):
    pass
    # merge: the matrix now rides the reports page as a tab.
    nav_to(page, "统计报表", "/report", '[data-test="report-page-tabs"]', submenu="结果与缺陷")
    page.locator('[data-test="report-tab-coverage"]').first.click()
    expect(page.locator('[data-test="coverage-page"]')).to_be_visible(timeout=15000)


def _select_project(page, name):
    expect(page.locator('[data-test="coverage-page"]')).to_be_visible(timeout=15000)
    pick_project_in_header(page, name)
    expect(page.locator('[data-test="matrix-total"]')).to_have_text("1", timeout=15000)


def _retry3(fn, timeout=20):
    pass
    deadline = time.time() + timeout
    last = None
    while time.time() < deadline:
        try:
            return fn()
        except AssertionError as e:
            last = e
            time.sleep(1)
    raise last


@pytest.mark.timeout(480)
def test_a3_matrix_generate_loop(logged_in, api_client, collectors, uniq):
    pass
    page = logged_in
    pid, pname = _mk_project(api_client, uniq)
    req_title = f"用户登录功能校验-{uniq}"
    rid = _mk_requirement(api_client, pid, req_title, "认证",
                          "输入正确账号密码可登录成功")

    try:
        page.reload(wait_until="domcontentloaded")
        _to_coverage(page)
        _select_project(page, pname)
        expect(page.locator('[data-test="matrix-covered"]')).to_have_text("0")
        expect(page.locator('[data-test="matrix-uncovered"]')).to_have_text("1")

        uncovered_row = page.locator(f'[data-test="matrix-table"] tbody tr:has-text("{req_title}")')
        gen_btn = uncovered_row.locator('[data-test="matrix-generate-btn"]').first
        expect(gen_btn).to_be_visible(timeout=MOUNT_BUDGET_MS)
        gen_btn.click()
        page.wait_for_url("**/#/ai/generate**", timeout=15000)
        expect(page.locator('[data-test="ai-gen-form"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
        # The header project segment is the single context channel; the page-level
        # ownership echo retired, so the landed context is read off the header
        # switcher itself (reload refreshes the visible-domain snapshot).
        page.reload(wait_until="domcontentloaded")
        ctx = page.locator('[data-test="project-ctx-select"]').first
        expect(ctx).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(ctx).to_contain_text(pname, timeout=MOUNT_BUDGET_MS)
        expect(page.locator('[data-test="ai-gen-requirement-select"]')).to_contain_text(req_title, timeout=MOUNT_BUDGET_MS)

        submit = page.locator('[data-test="ai-gen-submit"]')
        expect(submit).to_be_enabled(timeout=MOUNT_BUDGET_MS)
        submit.click()
        # Batch submit enumerates the five scenario types first and then opens
        # the cost-confirmation gate, which a person still confirms.
        cost_gate = page.locator(".el-message-box")
        expect(cost_gate).to_be_visible(timeout=90000)
        cost_gate.locator(".el-message-box__btns button").filter(has_text="确认生成").first.click()
        expect(cost_gate).to_be_hidden(timeout=MOUNT_BUDGET_MS)
        expect(page.locator(".el-message").filter(has_text="生成任务已提交")).to_be_visible(timeout=15000)
        # Batch submit settles in the batch panel: the single-task status tag and
        # its open-case/back buttons live in the single-mode panel only, so the
        # settled verdict is read off the batch progress line (contract source:
        # AiGenerateView.vue — panel switch by mode, batch progress count anchor).
        expect(page.locator('[data-test="ai-gen-batch-panel"]')).to_be_visible(timeout=15000)
        progress = page.locator('[data-test="ai-gen-batch-progress-count"]')
        expect(progress).to_be_visible(timeout=30000)
        settled = None
        deadline = time.time() + GEN_SETTLE_TIMEOUT / 1000
        while time.time() < deadline:
            found = re.search(r"(\d+)/(\d+)", progress.inner_text())
            if found and int(found.group(2)) > 0 and found.group(1) == found.group(2):
                settled = found.group(0)
                break
            page.wait_for_timeout(2000)
        assert settled, f"批次未收敛：{progress.inner_text()}"
        expect(page.locator('[data-test="ai-gen-batch-panel"]')).to_contain_text(
            re.compile(r"失败 0\b"), timeout=15000)

        link = _retry3(lambda: _requirement_case_link(rid))
        case_id, case_no = link

        # merge: /coverage now resolves to the reports page coverage tab.
        page.goto(f"{BASE_URL}/#/report?projectId={pid}&tab=coverage", wait_until="domcontentloaded")
        expect(page).to_have_url(re.compile(rf".*/#/report\?projectId={pid}&tab=coverage$"))
        _select_project_no_drift(page, pid, pname)
        expect(page.locator('[data-test="matrix-covered"]')).to_have_text("1", timeout=20000)
        expect(page.locator('[data-test="matrix-uncovered"]')).to_have_text("0", timeout=20000)
        expect(page.locator('[data-test="matrix-table"]')).to_contain_text(case_no, timeout=15000)
        row = page.locator(f'[data-test="matrix-table"] tbody tr:has-text("{req_title}")')
        check = row.locator('[data-test="matrix-cell-check"]').first
        expect(check).to_be_visible(timeout=MOUNT_BUDGET_MS)

        page.reload(wait_until="domcontentloaded")
        expect(page.locator('[data-test="coverage-page"]')).to_be_visible(timeout=15000)
        ctx = page.locator('[data-test="project-ctx-select"]').first
        expect(ctx).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(ctx).to_contain_text(pname, timeout=MOUNT_BUDGET_MS)
        expect(page.locator('[data-test="matrix-covered"]')).to_have_text("1", timeout=15000)
        expect(row.locator('[data-test="matrix-cell-check"]').first).to_be_visible(timeout=MOUNT_BUDGET_MS)

        tid = _task_id_of_case(case_id)
        page.goto(f"{BASE_URL}/#/ai/generate?task={tid}", wait_until="domcontentloaded")
        page.reload(wait_until="domcontentloaded")
        expect(page.locator('[data-test="ai-gen-task-status"]')).to_contain_text("已完成", timeout=15000)
        expect(page.locator('[data-test="ai-gen-open-case"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(page.locator('[data-test="ai-gen-back-matrix"]')).to_have_count(0)

        assert_no_errors(collectors, "A3 覆盖补齐回跳闭环")
    finally:
        api_client.delete(f"/projects/{pid}/purge?force=true")


def _requirement_case_link(req_id):
    pass
    out = sql_query(
        f"SELECT c.id || '|' || c.case_no FROM tp_case_requirement cr "
        f"JOIN tp_test_case c ON c.id = cr.case_id "
        f"WHERE cr.requirement_id = {req_id} AND c.deleted = 0 ORDER BY c.id"
    ).strip()
    rows = [line for line in out.splitlines() if "|" in line]
    # The batch submit enumerates the five scenario types, so one requirement
    # point links to one case per scenario; the journey reads the first case as
    # its anchor and requires the whole set to hang off this same requirement.
    assert rows, f"自动建链应有至少 1 行，实得: {out!r}"
    cid, cno = rows[0].split("|")
    return int(cid), cno


def _select_project_no_drift(page, pid, pname):
    pass
    # Header switcher is the single context channel; the page-level ownership
    # echo retired, so the landed context is read off the switcher itself.
    expect(page.locator('[data-test="coverage-page"]')).to_be_visible(timeout=15000)
    ctx = page.locator('[data-test="project-ctx-select"]').first
    expect(ctx).to_be_visible(timeout=MOUNT_BUDGET_MS)
    expect(ctx).to_contain_text(pname, timeout=MOUNT_BUDGET_MS)


def _task_id_of_case(case_id):
    pass
    out = sql_query(f"SELECT id FROM tp_ai_task WHERE case_id = {case_id} ORDER BY id DESC LIMIT 1").strip()
    assert out.isdigit(), f"用例 {case_id} 未反查到生成任务: {out!r}"
    return int(out)
