"""Single-source landing of the execution page for one header project.

The exec snapshot and execution-results journeys both landed the task table
with the same token+menu+header-picker sequence; the shared wait budget
aligned their text and the duplication gate flagged the pair, so the landing
now lives here once (R40) and the header switch rides the conftest
pick_project_in_header single source (R30).
"""
from playwright.sync_api import expect

from conftest import inject_token, nav_to, pick_project_in_header


def open_exec_task_table(page, project_name):
    """Land /execution for one project and return the visible task table."""
    inject_token(page)
    nav_to(page, "执行与试运行", "/execution", '[data-test="execution-root"]', submenu="执行测试")  # no-cjk-keep: sidebar menu labels are the navigation targets
    pick_project_in_header(page, project_name)
    table = page.locator('[data-test="exec-task-table"]')
    expect(table).to_be_visible(timeout=15000)
    return table
