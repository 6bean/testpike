"""Shared entry helpers for the AI-generation journey specs (R40 single source).

test_a2_batch and test_f7_ai_generate both navigated to the AI generation page
and landed the header project context with identical executable lines; the
duplication gate flagged the pair once the a2 spec's wait lines moved onto the
shared budget key. This module owns both helpers; the specs import them and
keep only their own journey bodies.
"""
from conftest import BASE_URL, MOUNT_BUDGET_MS, nav_to
from playwright.sync_api import expect


def open_ai_gen_page(page):
    nav_to(page, "AI 生成", "/ai/generate", '[data-test="ai-gen-form"]', submenu="设计用例")  # no-cjk-keep: sidebar menu labels are the navigation targets


def select_project_via_header(page, pid, project_name):
    """Header-context posture: the in-page project selector is retired, so the
    deep link lands the id (URL priority chain) and a document reload refreshes
    the visible-domain snapshot. The landed context is read off the header
    switcher itself - it is the only context channel."""
    page.goto(f"{BASE_URL}/#/ai/generate?projectId={pid}", wait_until="domcontentloaded")
    page.reload(wait_until="domcontentloaded")
    ctx = page.locator('[data-test="project-ctx-select"]').first
    expect(ctx).to_be_visible(timeout=MOUNT_BUDGET_MS)
    expect(ctx).to_contain_text(project_name, timeout=MOUNT_BUDGET_MS)
