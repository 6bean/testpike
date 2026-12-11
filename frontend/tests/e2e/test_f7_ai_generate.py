
import uuid

import httpx
import pytest
from playwright.sync_api import expect

from conftest import (
    MOUNT_BUDGET_MS,
    assert_no_errors,
    assert_detail_opened,
    wait_ai_task_terminal,
    wait_ai_batch_settled,
    API_BASE,
    BASE_URL,
    ADMIN_USERNAME,
    ADMIN_PASSWORD,
)
from ai_gen_page_shared import open_ai_gen_page, select_project_via_header


# AI terminal-wait shared helper deadline=1200s + UI-chain margin; pytest-timeout 1500
# (measured 2026-10-22: three concurrent generations behind the gateway took ~15min)
pytestmark = pytest.mark.timeout(1500)


def _mk_project(api, uniq):
    name = f"F7项目_{uniq}"
    code = f"F7{uniq[:6].upper()}"
    r = api.post("/projects", json={"name": name, "code": code})
    assert r.status_code == 200, f"创建项目失败: {r.status_code} {r.text[:300]}"
    body = r.json()
    assert body.get("code") == "0", f"创建项目业务失败: {body.get('msg')}"
    return body["data"], name


def _trigger_generate_api(pid, requirement):
    pass
    token = _login()
    h = {"Authorization": f"Bearer {token}"}
    r = httpx.post(f"{API_BASE}/ai/generate", json={"projectId": pid, "requirement": requirement}, headers=h, timeout=15)
    assert r.status_code == 200, f"发起生成失败: {r.status_code} {r.text[:300]}"
    task_id = r.json()["data"]["taskId"]
    return wait_ai_task_terminal(token, task_id, require_success=False)


def _login() -> str:
    r = httpx.post(f"{API_BASE}/auth/login", json={"username": ADMIN_USERNAME, "password": ADMIN_PASSWORD}, timeout=10)
    assert r.status_code == 200, f"登录失败: {r.status_code} {r.text[:300]}"
    return r.json()["data"]["accessToken"]


def test_f7_ai_generate_validation(logged_in, api_client, collectors, uniq):
    pass
    page = logged_in
    pid, pname = _mk_project(api_client, uniq)
    page.reload(wait_until="domcontentloaded")
    # T396b: honestly reach the context-less state first (clear the persisted
    # header context) so "submit disabled without a project" is not a leftover-
    # primary false green; the empty-requirement gate is asserted after landing.
    page.evaluate("() => { for (const k of Object.keys(localStorage)) "
                  "{ if (k.startsWith('tp_proj_ctx_')) localStorage.removeItem(k); } }")
    open_ai_gen_page(page)

    expect(page.locator('[data-test="ai-gen-budget-tip"]')).to_be_visible()
    expect(page.locator('[data-test="ai-gen-budget-tip"]')).to_contain_text("异步队列")
    expect(page.locator('[data-test="ai-gen-budget-tip"]')).to_contain_text("幂等拦截")

    submit = page.locator('[data-test="ai-gen-submit"]')
    expect(submit).to_be_disabled()

    select_project_via_header(page, pid, pname)
    expect(submit).to_be_disabled()

    page.locator('[data-test="ai-gen-requirement"]').fill(f"用户登录功能校验 {uniq}：输入正确账号密码可登录成功")
    expect(submit).to_be_enabled()

    req_input = page.locator('[data-test="ai-gen-requirement"]')
    expect(req_input).to_have_attribute("maxlength", "5000")

    expect(page.locator('[data-test="ai-gen-task-panel"]')).to_contain_text("提交需求后，这里将实时展示生成进度")

    assert_no_errors(collectors, "F-7 生成入口校验")


def test_f7_ai_generate_full_flow(logged_in, api_client, collectors, uniq):
    pass
    page = logged_in
    pid, pname = _mk_project(api_client, uniq)
    page.reload(wait_until="domcontentloaded")
    open_ai_gen_page(page)

    select_project_via_header(page, pid, pname)
    keyword = f"用户登录功能_{uniq}"
    page.locator('[data-test="ai-gen-requirement"]').fill(
        f"{keyword}：输入正确账号密码可登录成功；密码错误提示「账号或密码错误」；连续 5 次错误锁定账号 30 分钟"
    )
    page.locator('[data-test="ai-gen-submit"]').click()

    # Submit first enumerates the five scenario types (scenario-preview rides
    # the click), and the cost gate only opens when that enumeration settles.
    # The gate wait is therefore the enumeration budget, not the mount budget
    # (proven precedent: test_wt_auto_enumerate_journey._submit_and_capture
    # waits 600s for this exact door). Toast follows the confirmed click:
    # visible -> confirm -> hidden.
    gate = page.locator(".el-message-box")
    confirm = gate.locator('button:has-text("确认生成")')  # no-cjk-keep: rendered Chinese button label is the assertion target
    expect(confirm).to_be_visible(timeout=600_000)
    confirm.click()
    expect(gate).to_be_hidden(timeout=MOUNT_BUDGET_MS)
    expect(page.locator(".el-message").filter(has_text="生成任务已提交")).to_be_visible(timeout=MOUNT_BUDGET_MS)  # no-cjk-keep: rendered Chinese UI text is the assertion target

    # A single-line submit folds into the auto-enumeration batch door
    # (ai.generate.auto-enumerate shipped on, commit 3ee945ce2), so the
    # progress face after the confirmed cost gate is the batch panel: settle
    # is read through the shared waiter (conftest, one implementation R40)
    # and the row's own open door points at the generated case. The legacy
    # single-task card only renders via the single-mode deep link.
    panel = page.locator('[data-test="ai-gen-batch-panel"]')
    expect(panel).to_be_visible(timeout=MOUNT_BUDGET_MS)
    assert wait_ai_batch_settled(page, settle_ms=1440000)
    open_btn = page.locator('[data-test="ai-gen-batch-open-0"]')
    expect(open_btn).to_be_visible(timeout=MOUNT_BUDGET_MS)

    open_btn.click()
    expect(page.locator('[data-test="case-detail-root"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
    assert_detail_opened(page)

    assert_no_errors(collectors, "F-7 生成完整链路")


def test_f7_case_script_view(logged_in, api_client, collectors, uniq):
    pass
    page = logged_in
    pid, pname = _mk_project(api_client, uniq)
    t = _trigger_generate_api(pid, f"订单支付功能_{uniq}：选择商品加入购物车，结算支付成功，订单状态变为已支付")
    assert t["status"] == 3 and t.get("caseId"), f"生成未成功: {t}"
    case_id = t["caseId"]

    token = _login()
    r = httpx.get(f"{API_BASE}/cases/{case_id}/script", headers={"Authorization": f"Bearer {token}"}, timeout=10)
    assert r.status_code == 200 and r.json()["code"] == "0", f"脚本查询失败: {r.text[:300]}"
    script = r.json()["data"]
    assert script is not None, f"用例 {case_id} 无脚本（生成链路应自动产出 stage2 动作 JSON）"
    assert script["schemaVersion"] == "v2", f"schema 版本异常: {script['schemaVersion']}"

    page.goto(f"{BASE_URL}/#/cases/{case_id}", wait_until="domcontentloaded")
    expect(page.locator('[data-test="detail-script"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
    expect(page.locator('[data-test="detail-script"]')).to_contain_text("schema v2")
    expect(page.locator('[data-test="detail-script"]')).to_contain_text("已生成")

    json_pre = page.locator('[data-test="detail-script-json"]')
    expect(json_pre).to_be_visible(timeout=MOUNT_BUDGET_MS)
    text = json_pre.inner_text()
    assert '"version"' in text, f"actionJson 缺少 version 字段: {text[:300]}"
    assert '"steps"' in text, f"actionJson 缺少 steps 字段: {text[:300]}"

    assert_no_errors(collectors, "F-7 脚本查看")


def test_f7_notifications_badge(logged_in, api_client, collectors, uniq):
    pass
    page = logged_in
    pid, pname = _mk_project(api_client, uniq)
    t = _trigger_generate_api(pid, f"库存查询功能_{uniq}：输入商品编码查询库存数量，无库存时提示补货")
    assert t["status"] == 3, f"生成未成功: {t}"
    task_id = t["id"]

    token = _login()
    r = httpx.get(f"{API_BASE}/notifications?readFlag=0&size=50", headers={"Authorization": f"Bearer {token}"}, timeout=10)
    assert r.status_code == 200, f"通知查询失败: {r.text[:300]}"
    notifs = r.json()["data"]["list"]
    target = [n for n in notifs if n.get("dedupKey") == f"ai-gen-done:{task_id}"]
    assert target, f"未找到 ai-gen-done:{task_id} 通知（真实链路应产出站内信）"

    page.reload(wait_until="domcontentloaded")
    page.locator('[data-test="notif-bell"]').click()
    expect(page.locator('[data-test="notif-panel"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)

    panel = page.locator('[data-test="notif-panel"]')
    expect(panel).to_contain_text("AI 生成完成", timeout=MOUNT_BUDGET_MS)  # no-cjk-keep: rendered Chinese UI text is the assertion target
    expect(panel).to_contain_text("AI 用例生成完成")

    own = target[0]
    own_item = panel.locator(".notif-item", has_text=own["content"]).first
    expect(own_item).to_be_visible(timeout=MOUNT_BUDGET_MS)
    own_item.locator('[data-test="notif-detail"]').click()
    expect(page.locator(".el-message-box")).to_be_visible(timeout=MOUNT_BUDGET_MS)
    expect(page.locator(".el-message-box")).to_contain_text("AI 用例生成完成")
    page.locator(".el-message-box__btns button:has-text('知道了')").click()
    expect(page.locator(".el-message-box")).to_be_hidden(timeout=5000)

    r = httpx.get(f"{API_BASE}/notifications?size=50", headers={"Authorization": f"Bearer {token}"}, timeout=10)
    refreshed = [n for n in r.json()["data"]["list"] if n.get("dedupKey") == f"ai-gen-done:{task_id}"]
    assert refreshed and refreshed[0]["readFlag"] == 1, f"通知未持久化已读: {refreshed}"

    assert_no_errors(collectors, "F-7 站内信角标")

