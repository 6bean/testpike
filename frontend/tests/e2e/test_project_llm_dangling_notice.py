import pytest
from conftest import BASE_URL, MOUNT_BUDGET_MS, assert_no_errors
from playwright.sync_api import expect

# Factory project "system built-in" keeps a binding to a deleted model config;
# the dangling ledger lists it as project 201037 -> config 4732. Read-only
# journey: asserting the notice never writes the binding.
DANGLING_PROJECT = 201037
DANGLING_CONFIG_ID = "4732"


@pytest.fixture
def model_tab(logged_in):
    page = logged_in
    page.goto(f"{BASE_URL}/#/projects/{DANGLING_PROJECT}", wait_until="domcontentloaded")
    # Web-first waits with a 30s budget: measured cold-compile+data-boot puts
    # the first paint of this route at ~12s single-shot (t+5s absent, t+12s
    # present via probe), and xdist workers share one vite dev server so the
    # first-hit compile cost lands on every worker. The budget bounds
    # cold-compile noise, not the product behaviour asserted below.
    expect(page.locator('[data-test="env-table"]')).to_be_visible(timeout=30000)
    page.get_by_role("tab", name="大模型").click()
    expect(page.locator('[data-test="llm-config-select"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
    return page


def test_dangling_notice_names_the_missing_config(model_tab, collectors):
    notice = model_tab.locator('[data-test="llm-config-dangling"]')
    expect(notice).to_be_visible(timeout=8000)
    text = notice.inner_text()
    assert DANGLING_CONFIG_ID in text, f"notice must name the deleted id: {text}"
    assert "已被删除" in text, f"notice must state the cause: {text}"
    assert_no_errors(collectors, "dangling notice names the config")


def test_dangling_notice_fix_action_reaches_the_reselect_door(model_tab, collectors):
    fix = model_tab.locator('[data-test="llm-config-dangling-fix"]')
    expect(fix).to_be_visible(timeout=8000)
    fix.click()
    # The guidance sentence says "reselect in the dropdown above"; the button
    # must actually focus that dropdown (R63: a pointed path must be walkable).
    model_tab.wait_for_function(
        "() => document.activeElement && document.activeElement.closest("
        "'[data-test=\"llm-config-select\"]') !== null",
        timeout=5000,
    )
    assert_no_errors(collectors, "dangling notice fix action")


def test_dangling_branch_renders_once_without_the_healthy_branch(model_tab, collectors):
    # Branch guard: the dangling span appears exactly once and the healthy
    # name span is not rendered beside it (v-if/v-else-if mutual exclusion).
    expect(model_tab.locator('[data-test="llm-config-dangling"]')).to_have_count(1)
    expect(model_tab.locator('[data-test="llm-config-name"]')).to_have_count(0)
    assert_no_errors(collectors, "dangling branch isolation")
