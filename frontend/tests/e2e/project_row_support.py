"""Single-source projects-table row search shared by the gate specs.

Two gate journeys (inspect switch, feishu notify) searched the projects table
with the identical sequence; the wait-budget convergence aligned their text
and the duplication gate flagged the pair, so the sequence now lives here
once (R40).
"""
from playwright.sync_api import expect

from conftest import BASE_URL, MOUNT_BUDGET_MS
from conftest import fill_after_mount


def search_project_row(page, name):
    """Open the projects page, filter by name, return the matched row."""
    page.goto(f"{BASE_URL}/#/projects", wait_until="domcontentloaded")
    expect(page.locator('[data-test="project-table"]')).to_be_visible(timeout=15000)
    fill_after_mount(page.locator('input[data-test="project-search"]'), name)
    page.press('input[data-test="project-search"]', "Enter")
    row = page.locator('[data-test="project-table"] tbody tr').filter(has_text=name).first
    expect(row).to_be_visible(timeout=MOUNT_BUDGET_MS)
    return row


def submit_toggle_and_persist(page, api_client, pid, name, switch, echo_flag):
    """Flip a project gate switch on and prove the write really landed.

    Both project-gate journeys (inspect switch, feishu notify) share this
    persistence roundtrip: click the switch, submit through the PUT door,
    await the success toast, read the flag back from the server, then
    reopen the row editor. echo_flag is the domain-specific reader.
    """
    switch.click()
    assert "is-checked" in (switch.get_attribute("class") or ""), \
        "switch should flip on right after the click"
    with page.expect_response(
            lambda r: r.request.method == "PUT" and f"/api/v1/projects/{pid}" in r.url):
        page.click('button[data-test="project-submit"]')
    expect(page.locator(".el-message--success").first).to_be_visible(timeout=5000)
    assert echo_flag(api_client, pid) == 1, \
        "GET echo should read 1 after the PUT (real persist, not UI state)"
    row = search_project_row(page, name)
    row.locator('[data-test="ra-edit"]').click()
    expect(switch).to_be_visible(timeout=5000)
