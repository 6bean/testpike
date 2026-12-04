"""Contextual doors into the vision analysis ledger.

Three surfaces already know which face the user came from: the failure block
of a run (attribution), the learned popup rule desk (learning) and a chat
thread (the pictures attached to it). Each door must reach the one shared
ledger drawer and narrow it to its own face on open, while the face select
stays widenable (the screen-level proof of the wiring, not just the view
template).

Every door is opened through the real UI against the real chain; the rows the
ledger shows are server facts, so the assertion anchors on the request the
drawer itself sends (feature=...) plus the drawer geometry being on screen.
"""

import pytest
from conftest import (
    BASE_URL,
    assert_no_errors,
    inject_token,
    nav_to,
    purge_project,
    sql_query,
)
from playwright.sync_api import expect

from test_aichat_session_library import _open_side_library, _set_sys_config_value

pytestmark = [pytest.mark.timeout(300), pytest.mark.xdist_group("ai-chat-exec-switch")]

# The execution detail mounts two drawers (attribution and failure-screenshot),
# so the locator names the opened one; a closed sibling stays in the DOM.
_DRAWER = '.el-drawer.open[data-test="vision-ledger-drawer"]'


def _mk_case(api, pid, title):
    r = api.post("/cases", json={
        "projectId": pid, "title": title, "precondition": "无", "expectedResult": "符合预期",
        "priority": 1, "confidence": 2, "endType": "web", "status": 7, "phase": 3,
        "steps": [{"stepNo": 1, "description": "登录演示页", "isAssert": 1}]})
    assert r.status_code == 200 and r.json().get("code") == "0", f"create case failed: {r.text[:300]}"
    return r.json()["data"]["id"]


def _mk_failed_task(pid, case_id, detail):
    sql_query("INSERT INTO tp_exec_task (project_id, case_id, status, error_type, error_detail, "
              "ai_failure_class, task_type, duration_ms, created_at, updated_at) "
              f"VALUES ({pid}, {case_id}, 4, 4, '{detail}', 1, 2, 1234, now(), now())")
    return int(sql_query(
        f"SELECT id FROM tp_exec_task WHERE case_id = {case_id} ORDER BY id DESC LIMIT 1").splitlines()[0])


def _expect_feature_request(page, feature):
    return page.expect_request(
        lambda r: "/vision/runs" in r.url and f"feature={feature}" in r.url)


def _assert_face_prefilled(page, token, label):
    """The select shows the contextual face; either the localized label or the
    raw token is acceptable while the feature list is still loading, but it
    must never be empty (an empty select would mean the door did not narrow).

    An un-filterable el-select paints the chosen label in its own span and
    keeps the inner input empty, so the proof reads the select's visible text.
    """
    sel = page.locator('[data-test="vision-ledger-feature-filter"]')
    try:
        expect(sel).to_contain_text(label, timeout=8000)
    except AssertionError:
        expect(sel).to_contain_text(token, timeout=3000)


def test_popup_rule_desk_opens_ledger_on_the_learning_face(page, collectors, api_client, uniq):
    """The learned popup rule desk knows the face: open the ledger from it and
    the drawer starts on the learning face, not on all faces."""
    pid = None
    try:
        pid = api_client.post("/projects", json={
            "name": f"视觉入口_弹窗_{uniq}", "code": f"VLPD{uniq[:6].upper()}"}).json()["data"]
        inject_token(page)
        page.goto(f"{BASE_URL}/#/appauto/popup-rules?projectId={pid}", wait_until="domcontentloaded")
        door = page.locator('[data-test="popup-rule-vision-ledger-btn"]')
        expect(door).to_be_visible(timeout=20000)
        with _expect_feature_request(page, "popup-learn"):
            door.click()
        expect(page.locator(_DRAWER)).to_be_visible(timeout=15000)
        _assert_face_prefilled(page, "popup-learn", "弹层学习")
        assert_no_errors(collectors, "popup rule desk vision ledger door")
    finally:
        if pid is not None:
            purge_project(api_client, pid)


def test_chat_thread_actions_open_ledger_on_the_user_image_face(page, collectors, api_client, uniq):
    """A chat thread carries the pictures the user attached: the thread action
    bar opens the ledger already narrowed to that face."""
    pid = None
    _set_sys_config_value("ai.chat.exec-enabled", "true")
    try:
        pid = api_client.post("/projects", json={
            "name": f"视觉入口_对话_{uniq}", "code": f"VLC{uniq[:6].upper()}"}).json()["data"]
        admin_id = int(sql_query("SELECT id FROM tp_user WHERE username='admin'").splitlines()[0])
        sql_query("INSERT INTO tp_ai_chat_session (project_id,user_id,title,source,updated_at) "
                  f"VALUES ({pid},{admin_id},'附图会话{uniq}',2,now())")
        sid = int(sql_query(
            f"SELECT id FROM tp_ai_chat_session WHERE project_id={pid} ORDER BY id DESC LIMIT 1"
        ).splitlines()[0])
        sql_query("INSERT INTO tp_ai_chat_message (session_id,role,content,status,prompt_tokens,completion_tokens) "
                  f"VALUES ({sid},'user','这张图里是什么','done',10,20)")

        _open_side_library(page, pid)
        row = page.locator('[data-test="session-row"]').filter(has_text=f"附图会话{uniq}").first
        expect(row).to_be_visible(timeout=15000)
        row.click()

        door = page.locator('[data-test="chat-vision-ledger-btn"]')
        expect(door).to_be_visible(timeout=20000)
        with _expect_feature_request(page, "user-image"):
            door.click()
        expect(page.locator(_DRAWER)).to_be_visible(timeout=15000)
        _assert_face_prefilled(page, "user-image", "用户上传图片")
        assert_no_errors(collectors, "chat thread vision ledger door")
    finally:
        _set_sys_config_value("ai.chat.exec-enabled", "true")
        if pid is not None:
            purge_project(api_client, pid)


def test_execution_failure_detail_opens_ledger_on_the_attribution_face(page, collectors, api_client, uniq):
    """A failed run knows its attribution face: the failure block opens the
    ledger on that face without the user re-asking which face to look at."""
    pid = None
    try:
        name = f"视觉入口_执行_{uniq}"
        pid = api_client.post("/projects", json={
            "name": name, "code": f"VLX{uniq[:6].upper()}"}).json()["data"]
        case_id = _mk_case(api_client, pid, f"视觉入口用例_{uniq}")
        tid = _mk_failed_task(pid, case_id, f"第 2 步断言文本与产品返回不一致_{uniq}")

        inject_token(page)
        nav_to(page, "执行与试运行", "/execution", '[data-test="execution-root"]', submenu="执行测试")
        page.locator('[data-test="project-ctx-select"]').click()
        option = page.locator(".el-select-dropdown:visible .el-select-dropdown__item:visible").filter(
            has_text=name).first
        expect(option).to_be_visible(timeout=5000)
        option.click()
        table = page.locator('[data-test="exec-task-table"]')
        expect(table).to_be_visible(timeout=15000)
        row = table.locator("tbody tr").filter(has_text=f"#{tid}").first
        expect(row).to_be_visible(timeout=20000)
        row.locator('[data-test="exec-task-detail"]').click()
        dlg = page.locator('[data-test="exec-detail-dialog"]')
        expect(dlg).to_be_visible(timeout=10000)

        door = dlg.locator('[data-test="exec-vision-ledger-btn"]')
        expect(door).to_be_visible(timeout=15000)
        with _expect_feature_request(page, "failure-attribution"):
            door.click()
        expect(page.locator(_DRAWER)).to_be_visible(timeout=15000)
        _assert_face_prefilled(page, "failure-attribution", "失败归因")
        assert_no_errors(collectors, "execution failure detail vision ledger door")
    finally:
        if pid is not None:
            purge_project(api_client, pid)
