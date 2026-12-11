"""Dashboard overdue badge doubles as the review queue overdue door.

The badge and the armed segment must read the same server-side predicate
(CaseOverdueFilter): clicking the badge lands on /review?overdue=1 showing
exactly the rows it counted; a closed case and a freshly assigned case stay
out of the segment; chip close and the reset button both return to the default
queue and scrub the URL parameter. Deep-linking ?overdue=1 arms the same view.
"""
import re

from playwright.sync_api import expect

from conftest import (
    BASE_URL,
    MOUNT_BUDGET_MS,
    TESTER_PASSWORD,
    assert_no_errors,
    inject_user_token,
    mk_tester,
    pick_project_in_header,
    sql_query, click_after_mount)

OVERDUE_COUNT = 4


def _backdate(case_id):
    sql_query(
        "UPDATE tp_test_case SET assigned_at = now() - interval '80 hours' "
        f"WHERE id = {case_id}"
    )


def _create_assigned(api_client, pid, tester_id, title, overdue):
    r = api_client.post("/cases", json={
        "projectId": pid,
        "title": title,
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
    case = r.json()["data"]
    r = api_client.post(f"/cases/{case['id']}/assign", json={"assigneeId": tester_id})
    assert r.status_code == 200, r.text
    if overdue:
        _backdate(case["id"])
    return case["id"]


def _seed_overdue_pool(api_client, uniq):
    """One fresh project whose reviewer owns 4 stale, 1 fresh and 1 closed case."""
    tester_id, _nick = mk_tester(api_client, uniq, prefix="od")
    username = f"odtester_{uniq}"
    project_name = f"OverdueDoor {uniq}"

    r = api_client.post("/projects", json={
        "name": project_name, "code": f"OD{uniq[:7]}", "description": "overdue door",
    })
    assert r.status_code == 200, r.text
    payload = r.json()["data"]
    pid = payload["id"] if isinstance(payload, dict) else payload
    api_client.post(f"/projects/{pid}/members", json={"userId": tester_id, "role": 1})

    for i in range(1, OVERDUE_COUNT + 1):
        _create_assigned(api_client, pid, tester_id, f"Overdue door case {uniq}-{i}", True)
    _create_assigned(api_client, pid, tester_id, f"Fresh assigned case {uniq}", False)

    closed_id = _create_assigned(
        api_client, pid, tester_id, f"Closed overdue case {uniq}", True
    )
    r = api_client.get(f"/cases/{closed_id}")
    assert r.status_code == 200, r.text
    version = r.json()["data"]["version"]
    r = api_client.post(f"/cases/{closed_id}/review", json={"action": "pass", "version": version})
    assert r.status_code == 200, r.text
    return pid, username, project_name


def _badge_count(page):
    badge = page.locator(
        '[data-test="todo-review-card"] [data-test="review-overdue-badge"]'
    )
    expect(badge).to_be_visible(timeout=MOUNT_BUDGET_MS)
    found = re.search(r"\d+", badge.inner_text())
    assert found, f"overdue badge names no number: {badge.inner_text()!r}"
    return badge, int(found.group())


def test_overdue_badge_opens_the_named_overdue_segment(logged_in, collectors, api_client, uniq):
    """Badge count, armed rows and chip label must agree; exits scrub the URL."""
    page = logged_in
    pid, username, project_name = _seed_overdue_pool(api_client, uniq)
    try:
        inject_user_token(page, username, TESTER_PASSWORD)
        # The workbench queue (filter band and its chips) renders only inside
        # the header project context; the unassigned-door spec sets the same
        # precondition before walking through any dashboard door.
        pick_project_in_header(page, project_name)

        page.goto(f"{BASE_URL}/#/dashboard", wait_until="domcontentloaded")
        badge, badge_count = _badge_count(page)
        assert badge_count == OVERDUE_COUNT, (
            f"badge counts {badge_count}, seeded overdue pool alone is {OVERDUE_COUNT}"
        )

        click_after_mount(badge)
        page.wait_for_url("**/review**", timeout=MOUNT_BUDGET_MS)
        assert "overdue=1" in page.url, f"the door lost its parameter: {page.url}"
        expect(page.locator('[data-test="review-page"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)

        chip = page.locator('[data-test="review-overdue-filter"]')
        expect(chip).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(chip).to_contain_text(str(OVERDUE_COUNT))

        rows = page.locator('[data-test="review-table"] tbody tr')
        expect(rows).to_have_count(OVERDUE_COUNT, timeout=MOUNT_BUDGET_MS)
        expect(rows.first).to_contain_text(f"Overdue door case {uniq}-")
        page_text = page.locator('[data-test="review-table"]').inner_text()
        assert "Closed overdue case" not in page_text, (
            "a closed case walked onto the overdue door"
        )
        assert "Fresh assigned case" not in page_text, (
            "a case assigned after the threshold walked onto the overdue door"
        )

        chip.locator(".el-tag__close").click()
        expect(chip).to_have_count(0, timeout=MOUNT_BUDGET_MS)
        assert "overdue" not in page.url, f"closing the chip left the URL dirty: {page.url}"
        # The default queue keeps its established semantics (status select
        # reads "all", so every case assigned to the reviewer is on the list)
        # and the priority tie-break promises no row order. The honest proof
        # of leaving the segment is membership: fresh AND stale rows are both
        # back, which only the unarmed query can produce.
        expect(rows.filter(has_text=f"Fresh assigned case {uniq}")).to_have_count(1, timeout=MOUNT_BUDGET_MS)
        expect(rows.filter(has_text=f"Overdue door case {uniq}-1")).to_have_count(1, timeout=MOUNT_BUDGET_MS)

        page.goto(f"{BASE_URL}/#/review?overdue=1", wait_until="domcontentloaded")
        expect(chip).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(rows).to_have_count(OVERDUE_COUNT, timeout=MOUNT_BUDGET_MS)

        click_after_mount(page.locator('[data-test="review-reset"]'))
        expect(chip).to_have_count(0, timeout=MOUNT_BUDGET_MS)
        assert "overdue" not in page.url, f"reset left the URL dirty: {page.url}"

        assert_no_errors(collectors, "overdue badge opens the named overdue segment")
    finally:
        api_client.delete(f"/projects/{pid}/purge?force=true")
