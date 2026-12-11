"""Dashboard counter line doubles as the unassigned review queue door.

The workbench card prints how many review cases are still sitting in the pool;
clicking that line must land on the review queue with the unassigned segment
armed through the existing server-side channel (no second query path), show a
filter chip that names the row count, and clear both the chip and the URL
parameter when the reviewer leaves the segment by the chip or by the reset
button.
"""
import re

from playwright.sync_api import expect

from conftest import (
    BASE_URL,
    MOUNT_BUDGET_MS,
    assert_no_errors,
    pick_project_in_header, click_after_mount)

CASE_COUNT = 9


def _seed_unassigned_pool(api_client, uniq):
    """One fresh project whose whole review pool is unassigned."""
    r = api_client.post("/projects", json={
        "name": f"QueueDoor {uniq}", "code": f"QD{uniq[:7]}", "description": "queue door",
    })
    assert r.status_code == 200, r.text
    payload = r.json()["data"]
    pid = payload["id"] if isinstance(payload, dict) else payload

    for i in range(1, CASE_COUNT + 1):
        r = api_client.post("/cases", json={
            "projectId": pid,
            "title": f"Queue door case {uniq}-{i}",
            "precondition": "none",
            "expectedResult": "as specified",
            "priority": 2,
            "confidence": 2,
            "endType": "web",
            "phase": 1,
            "source": 2,
            "status": 1,
            "steps": [{"stepNo": 1, "description": "review the case", "isAssert": 1}],
        })
        assert r.status_code == 200, r.text
    return pid, f"QueueDoor {uniq}"


def test_counter_line_opens_the_named_unassigned_segment(logged_in, collectors, api_client, uniq):
    """Click the counter line, land on the armed queue, leave it cleanly."""
    page = logged_in
    pid, project_name = _seed_unassigned_pool(api_client, uniq)
    try:
        pick_project_in_header(page, project_name)

        page.goto(f"{BASE_URL}/#/dashboard", wait_until="domcontentloaded")
        counter = page.locator(
            '[data-test="todo-review-card"] [data-test="review-unassigned-hint"]'
        )
        expect(counter).to_be_visible(timeout=MOUNT_BUDGET_MS)
        counter_text = counter.inner_text()
        found = re.search(r"\d+", counter_text)
        assert found, f"counter line names no number: {counter_text!r}"
        pool_count = int(found.group())
        assert pool_count >= CASE_COUNT, (
            f"counter line reports {pool_count}, the seeded pool alone is {CASE_COUNT}"
        )

        click_after_mount(counter)
        page.wait_for_url("**/review**", timeout=MOUNT_BUDGET_MS)
        assert "unassigned=1" in page.url, f"the door lost its parameter: {page.url}"
        expect(page.locator('[data-test="review-page"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)

        chip = page.locator('[data-test="review-unassigned-filter"]')
        expect(chip).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(chip).to_contain_text(str(CASE_COUNT))
        rows = page.locator('[data-test="review-table"] tbody tr')
        expect(rows).to_have_count(CASE_COUNT, timeout=MOUNT_BUDGET_MS)
        expect(rows.first).to_contain_text(f"Queue door case {uniq}-")

        chip.locator(".el-tag__close").click()
        expect(chip).to_have_count(0, timeout=MOUNT_BUDGET_MS)
        assert "unassigned" not in page.url, f"closing the chip left the URL dirty: {page.url}"
        expect(page.locator('[data-test="review-empty"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)

        page.goto(f"{BASE_URL}/#/review?unassigned=1", wait_until="domcontentloaded")
        expect(chip).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(rows).to_have_count(CASE_COUNT, timeout=MOUNT_BUDGET_MS)

        click_after_mount(page.locator('[data-test="review-reset"]'))
        expect(chip).to_have_count(0, timeout=MOUNT_BUDGET_MS)
        assert "unassigned" not in page.url, f"reset left the URL dirty: {page.url}"
        expect(page.locator('[data-test="review-empty"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)

        assert_no_errors(collectors, "counter line opens the named unassigned segment")
    finally:
        api_client.delete(f"/projects/{pid}/purge?force=true")
