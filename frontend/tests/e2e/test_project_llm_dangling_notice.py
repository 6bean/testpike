import pytest
from conftest import BASE_URL, MOUNT_BUDGET_MS, assert_no_errors, sql_query
from conftest import click_after_mount
from playwright.sync_api import expect

# Factory project "system built-in" (stable ASCII code) keeps a binding to a
# deleted model config. The numeric ids drift whenever the factory rows are
# re-seeded, so the journey resolves project id + dangling config id from the
# live binding row (R98 same-source) instead of literals. Read-only journey:
# asserting the notice never writes the binding.
DANGLING_PROJECT_CODE = "SYS"


def _dangling_target() -> tuple[str, str]:
    row = sql_query(
        "SELECT id || '|' || coalesce(llm_config_id::text, '') "
        f"FROM tp_project WHERE code = '{DANGLING_PROJECT_CODE}'")
    pid, _, bound = row.partition("|")
    assert pid.isdigit(), f"factory project not found by code: {row!r}"
    assert bound.isdigit(), (
        f"project {pid} must keep a deleted-config binding for this journey: {bound!r}")
    assert sql_query(f"SELECT count(*) FROM tp_llm_config WHERE id = {bound}") == "0", (
        f"bound config {bound} still exists: dangling premise broken")
    return pid, bound


@pytest.fixture
def model_tab(logged_in):
    page = logged_in
    pid, _ = _dangling_target()
    page.goto(f"{BASE_URL}/#/projects/{pid}", wait_until="domcontentloaded")
    # Web-first waits with a 30s budget: measured cold-compile+data-boot puts
    # the first paint of this route at ~12s single-shot (t+5s absent, t+12s
    # present via probe), and xdist workers share one vite dev server so the
    # first-hit compile cost lands on every worker. The budget bounds
    # cold-compile noise, not the product behaviour asserted below.
    expect(page.locator('[data-test="env-table"]')).to_be_visible(timeout=30000)
    click_after_mount(page.get_by_role("tab", name="大模型"))  # no-cjk-keep: rendered UI text is the assertion target
    expect(page.locator('[data-test="llm-config-select"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
    return page


def test_dangling_notice_names_the_missing_config(model_tab, collectors):
    _, bound = _dangling_target()
    notice = model_tab.locator('[data-test="llm-config-dangling"]')
    expect(notice).to_be_visible(timeout=8000)
    text = notice.inner_text()
    assert bound in text, f"notice must name the deleted id: {text}"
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
