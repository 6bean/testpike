"""Survey dialog test console journey: the pre-dispatch test door sends the
request being edited, the dialog follows every exchange frame in place, and the
finished run stays reachable through the dialog's own test history.

Real chain: vite dev -> admin -> core Feign -> PostgreSQL -> the real target
(local core health endpoint for the accepted answer, a closed port for the
transport failure). No collection starts and no ledger row is written, so the
scratch project keeps only its own test-face frames, swept by the finalizer.
"""
import time
import uuid

import psycopg2

from web_element_ledger_kit import dsn
from conftest import (
    assert_no_errors,
    nav_to,
    pick_project_in_header,
    seed_project,
)
from conftest import MOUNT_BUDGET_MS
from conftest import core_base_url
from issues_monitor import assert_no_browser_issues
from playwright.sync_api import expect

LEDGER_PAGE = "[data-test='web-element-ledger-page']"
DIALOG = "[data-test='ledger-survey-dialog']"
CONSOLE = "[data-test='ledger-survey-try-console']"
ACCEPT_URL = f"{core_base_url()}/actuator/health"
CLOSED_PORT_URL = "http://127.0.0.1:9/test-console"


def _survey_field(page, attr_expr):
    target = page.locator(
        f"input[{attr_expr}], textarea[{attr_expr}], "
        f"[{attr_expr}] input, [{attr_expr}] textarea"
    )
    expect(target).to_have_count(1)
    return target


def _purge(project_id):
    with psycopg2.connect(dsn()) as conn, conn.cursor() as cur:
        cur.execute(
            "DELETE FROM tp_ai_task_event WHERE job_kind = 'web-element-survey-try'"
            " AND job_ref = %s",
            (f"survey-try-{project_id}",),
        )
        cur.execute("DELETE FROM tp_explore_session WHERE project_id = %s", (project_id,))
        cur.execute("DELETE FROM tp_ai_chat_draft WHERE project_id = %s", (project_id,))
        cur.execute("DELETE FROM tp_user_project WHERE project_id = %s", (project_id,))
        cur.execute("DELETE FROM tp_project WHERE id = %s", (project_id,))
        conn.commit()


def _open_dialog(page, project_name):
    nav_to(page, "页面元素库", "/web-elements", LEDGER_PAGE, submenu="设计用例")  # no-cjk-keep: rendered zh locale labels are the assertion subject
    pick_project_in_header(page, project_name)
    door = page.locator("[data-test='ledger-survey-btn']")
    expect(door).to_be_enabled(timeout=15000)
    door.click()
    expect(page.locator(DIALOG)).to_be_visible()


def _wait_terminal(page, timeout_ms=30000):
    console = page.locator(CONSOLE)
    deadline = time.time() + timeout_ms / 1000
    while time.time() < deadline:
        if console.locator("[data-test^='task-tail-row-']").count() > 0:
            last = console.locator("[data-test^='task-tail-row-']").last
            if "测试结束" in last.inner_text():
                return
        page.wait_for_timeout(300)
    raise AssertionError(
        "test console never showed the terminal frame: "
        + console.inner_text()[:800]
    )


def test_survey_dialog_test_console_follows_request_then_replays_from_history(
    logged_in, api_client, uniq, collectors
):
    page = logged_in
    suffix = uuid.uuid4().hex[:8]
    project_name = f"e2e-ywtry-{suffix}"[:20]
    project_id = seed_project(api_client, suffix, "YWTRY", display_name=project_name)
    try:
        _open_dialog(page, project_name)
        _survey_field(page, "data-test='ledger-survey-url'").fill(ACCEPT_URL)

        page.locator("[data-test='ledger-survey-test']").click()

        # The console opens before the round trip and keeps the process window
        # inside the dialog (no survey dispatch, dialog never closes).
        expect(page.locator(CONSOLE)).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(page.locator(DIALOG)).to_be_visible()
        _wait_terminal(page)

        console = page.locator(CONSOLE)
        text = console.inner_text()
        assert "请求行：GET " + ACCEPT_URL in text, text[:800]
        assert "HTTP 状态：200" in text, text[:800]
        assert "响应体" in text, text[:800]
        # The exchange frames stay expandable: request parameters and the full
        # response body are readable, not just a verdict line.
        response_row = console.locator("[data-test^='task-tail-row-']").filter(
            has_text="HTTP 状态：200"
        ).first
        response_row.locator(".trail-toggle").click()
        expect(console.locator("[data-test^='trail-detail-']").first).to_be_visible()

        # A changed form says so instead of letting the old frames look current.
        _survey_field(page, "data-test='ledger-survey-url'").fill(CLOSED_PORT_URL)
        expect(page.locator("[data-test='ledger-survey-try-dirty']")).to_be_visible()

        # A transport failure still closes the window honestly.
        page.locator("[data-test='ledger-survey-test']").click()
        _wait_terminal(page)
        failed = page.locator(CONSOLE).inner_text()
        assert "请求未能送达目标" in failed, failed[:800]

        # Revisit entry: the project's test history lists both runs, and
        # picking the older one replays its frames into the same console.
        history = page.locator("[data-test='ledger-survey-try-history']")
        history.click()
        options = page.locator(
            ".el-select-dropdown:visible .el-select-dropdown__item:visible"
        )
        expect(options).to_have_count(2, timeout=MOUNT_BUDGET_MS)
        options.last.click()
        page.wait_for_timeout(1200)
        replayed = page.locator(CONSOLE).inner_text()
        assert "HTTP 状态：200" in replayed, replayed[:800]
        # The footer keeps a door to the history that does not depend on the
        # console already being open.
        expect(page.locator("[data-test='ledger-survey-try-history-open']")).to_be_visible()

        page.locator("[data-test='ledger-survey-cancel']").click()
        assert_no_errors(collectors, "survey test console")
        assert_no_browser_issues(collectors["browser_issues"], "survey test console")
    finally:
        _purge(project_id)
