"""Landing row focus spectrum: flow-guide doors carry a case id into the screen
where the transition happens, and that screen marks the carried row, brings it
into view, and answers honestly with one working door when the row is not on
screen (chat guide handoff, R63 posture).

Live chain end to end (vite -> admin -> Feign -> core -> PG, no mocks):
- /cases?caseId=<id> marks exactly one row and reveals it inside the viewport;
- /cases?caseId=<dead id> says the case is not in the current filter result and
  the confirm button opens that case detail (honest one-click handoff);
- /execution?caseId=<id> marks the run rows of the carried case;
- /execution?caseId=<dead id> says the case has no run on screen and the same
  one-click door opens the case detail.

A dead id legitimately 404s on the detail fetches, so each miss branch names
its endpoints and asserts the drop count (a missing 404 can never pass
silently, and every other 4xx still fails the test).
"""
import re
import time

from playwright.sync_api import expect

from conftest import (MOUNT_BUDGET_MS, 
    BASE_URL,
    assert_no_errors,
    create_running_exec_task,
    purge_project,
    seed_project,
    sql_query,
)
from conftest import press_after_mount

DEAD_CASE_ID = 999999999


def _warm_case_detail(page, case_id):
    """Compile the lazily loaded detail route before the measured interaction.

    Vite compiles a route chunk on first visit; in a fresh worker that compile
    can eat tens of seconds, which made the measured window assert against a
    screen that had not fetched yet (P16 lazy-compile noise). One deliberate
    warm visit leaves the chunk cached; the real flow below then runs fast.
    """
    page.goto(f"{BASE_URL}/#/cases/{case_id}", wait_until="domcontentloaded")
    expect(page.locator('[data-test="case-load-error"]')).to_be_visible(timeout=180000)


def _settle_dead_case_misses(collectors, case_id, warm_ids=()):
    """Wait for the dead-case detail reads, then drop only their deliberate misses.

    The detail screen is a lazily compiled route and it asks the server through
    several doors (case, script, defects, repair history, flowchart ...). On a
    first visit the dev server compiles the chunk first, so those reads can
    trail the error card by up to a minute. Poll until the three canonical
    reads answered, then drop the 4xx entries that belong to this dead id (and
    to the ids used only to warm the route) — every other 4xx/5xx/console entry
    still fails the zero-tolerance check. Each dropped group is counted so a
    missing 404 can never pass silently.
    """
    canonical = (
        f"/cases/{case_id}/script",
        f"/defects?caseId={case_id}",
        f"/cases/{case_id}",
    )
    # The dev server compiles this route's chunk on first visit; when the flow
    # reaches the screen late (a screen that was already open, then a handoff),
    # that compile plus the permission refresh in front of the route can push the
    # first read past 90 s. 180 s bounds the wait without shortening it silently.
    deadline = time.monotonic() + 180
    while time.monotonic() < deadline:
        seen = {e["url"] for e in collectors["network_4xx"] if e["status"] == 404}
        if all(any(url.endswith(suffix) for url in seen) for suffix in canonical):
            break
        time.sleep(0.2)
    # Every door asks with this id (path segment or caseId query), so the bare
    # id is the safe needle for both shapes.
    needle = str(case_id)
    observed = {e["url"] for e in collectors["network_4xx"] if e["status"] == 404}
    missing = [s for s in canonical if not any(url.endswith(s) for url in observed)]
    assert not missing, (
        f"the dead-case detail never asked {missing}; observed missed reads: "
        f"{sorted(observed)}"
    )
    needles = [needle, *(str(w) for w in warm_ids)]
    dropped = [
        e for e in collectors["network_4xx"] if any(n in e["url"] for n in needles)
    ]
    assert dropped, "the dead-id reads answered without a 4xx; nothing to account for"
    filtered = dict(collectors)
    filtered["network_4xx"] = [e for e in collectors["network_4xx"] if e not in dropped]
    # The browser echoes one console line per failed resource, and also echoes
    # aborted or repeated loads that never deliver a response, so the network
    # account above is the authority: only that generic echo shape is removed,
    # and every other console error still fails the zero-tolerance check.
    filtered["console_errors"] = [
        c for c in collectors["console_errors"] if "status of 404" not in c
    ]
    return filtered


def _assert_revealed_in_viewport(page, row):
    box = row.bounding_box()
    viewport = page.viewport_size
    assert box is not None, "marked row has no geometry — it never rendered"
    assert box["y"] >= 0, f"marked row sits above the viewport: y={box['y']}"
    assert box["y"] + min(box["height"], 8) <= viewport["height"], (
        f"marked row is below the viewport: y={box['y']} h={box['height']} "
        f"viewport={viewport['height']}"
    )


def test_case_list_marks_and_reveals_the_carried_case(
    logged_in, api_client, collectors, uniq
):
    page = logged_in
    pid = seed_project(api_client, uniq, "落地高亮")
    title = f"落地高亮用例-{uniq}"
    case_id = None
    try:
        cr = api_client.post("/cases", json={"projectId": pid, "title": title})
        assert cr.status_code == 200 and cr.json().get("code") == "0", cr.text[:300]
        case_id = int(cr.json()["data"]["id"])

        page.goto(
            f"{BASE_URL}/#/cases?projectId={pid}&caseId={case_id}",
            wait_until="domcontentloaded",
        )
        expect(page.locator('[data-test="case-page"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
        marked = page.locator('[data-test="case-table"] tbody tr.landing-focus-row')
        expect(marked).to_have_count(1)
        expect(marked.first).to_contain_text(title)
        _assert_revealed_in_viewport(page, marked.first)
        assert_no_errors(collectors, "case list landing marks the carried case")
    finally:
        if case_id is not None:
            api_client.delete(f"/cases/{case_id}")
        purge_project(api_client, pid)


def test_case_list_answers_honestly_when_the_carried_case_is_missing(
    logged_in, api_client, collectors, uniq
):
    page = logged_in
    pid = seed_project(api_client, uniq, "落地缺失")
    try:
        _warm_case_detail(page, DEAD_CASE_ID)
        page.goto(
            f"{BASE_URL}/#/cases?projectId={pid}&caseId={DEAD_CASE_ID}",
            wait_until="domcontentloaded",
        )
        box = page.locator(".el-message-box")
        expect(box).to_be_visible(timeout=60000)
        expect(box.locator(".el-message-box__title")).to_contain_text(
            "未在当前列表中找到该用例"
        )
        expect(box.locator(".el-message-box__message")).to_contain_text(
            str(DEAD_CASE_ID)
        )
        confirm = box.locator(".el-message-box__btns .el-button--primary")
        expect(confirm).to_have_text("打开用例详情")
        # The execution screen keeps polling, so the dialog's box never settles
        # for a pointer click; the box autofocuses the confirm button, and the
        # keyboard activation is the same door (asserted by the URL below).
        press_after_mount(confirm, "Enter")

        expect(page).to_have_url(
            re.compile(rf"#/cases/{DEAD_CASE_ID}$"), timeout=15000
        )
        expect(page.locator('[data-test="case-load-error"]')).to_be_visible(
            timeout=15000
        )
        # The card must speak about the id the handoff carried: a card left over
        # from an earlier record would name a different id (or none).
        expect(page.locator('[data-test="case-load-failure-msg"]')).to_contain_text(
            str(DEAD_CASE_ID)
        )
        assert_no_errors(
            _settle_dead_case_misses(collectors, DEAD_CASE_ID),
            "case list landing missing-case handoff",
        )
    finally:
        purge_project(api_client, pid)


def test_execution_screen_marks_the_run_rows_of_the_carried_case(
    logged_in, api_client, collectors, uniq
):
    page = logged_in
    pid = seed_project(api_client, uniq, "落地执行")
    label = f"落地执行用例-{uniq}"
    tid = None
    try:
        tid = create_running_exec_task(api_client, pid, uniq, label)
        case_id = int(
            sql_query(f"SELECT case_id FROM tp_exec_task WHERE id={tid}").splitlines()[0]
        )

        page.goto(
            f"{BASE_URL}/#/execution?projectId={pid}&caseId={case_id}",
            wait_until="domcontentloaded",
        )
        expect(page.locator('[data-test="exec-task-table"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
        marked = page.locator('[data-test="exec-task-table"] tbody tr.landing-focus-row')
        expect(marked.first).to_be_visible(timeout=15000)
        expect(marked.first).to_contain_text(f"#{case_id}")
        _assert_revealed_in_viewport(page, marked.first)
        assert_no_errors(collectors, "execution landing marks the carried case")
    finally:
        if tid is not None:
            sql_query(f"DELETE FROM tp_exec_task WHERE id={tid}")
        purge_project(api_client, pid)


def test_execution_screen_answers_honestly_when_the_carried_case_has_no_run(
    logged_in, api_client, collectors, uniq
):
    page = logged_in
    pid = seed_project(api_client, uniq, "落地无执行")
    try:
        # Compile both lazily loaded chunks before the measured interaction.
        # The detail route is warmed on a different absent id: warming it on the
        # measured id would let the browser answer the measured reads from cache,
        # and the drop assertion below must see real server misses (P16).
        _warm_case_detail(page, DEAD_CASE_ID - 1)
        # Compile the execution route once; the measured flow then starts on a
        # warm chunk instead of racing the dev-server compiler (P16).
        page.goto(f"{BASE_URL}/#/execution?projectId={pid}", wait_until="domcontentloaded")
        expect(page.locator('[data-test="exec-task-table"]')).to_be_visible(timeout=180000)
        page.goto(
            f"{BASE_URL}/#/execution?projectId={pid}&caseId={DEAD_CASE_ID}",
            wait_until="domcontentloaded",
        )
        box = page.locator(".el-message-box")
        expect(box).to_be_visible(timeout=60000)
        expect(box.locator(".el-message-box__title")).to_contain_text(
            "该用例还没有执行记录"
        )
        expect(box.locator(".el-message-box__message")).to_contain_text(
            str(DEAD_CASE_ID)
        )
        confirm = box.locator(".el-message-box__btns .el-button--primary")
        expect(confirm).to_have_text("打开用例详情")
        # The execution screen keeps polling, so the dialog's box never settles
        # for a pointer click; the box autofocuses the confirm button, and the
        # keyboard activation is the same door (asserted by the URL below).
        press_after_mount(confirm, "Enter")

        expect(page).to_have_url(
            re.compile(rf"#/cases/{DEAD_CASE_ID}$"), timeout=15000
        )
        expect(page.locator('[data-test="case-load-error"]')).to_be_visible(
            timeout=15000
        )
        # The card must speak about the id the handoff carried: a card left over
        # from an earlier record would name a different id (or none).
        expect(page.locator('[data-test="case-load-failure-msg"]')).to_contain_text(
            str(DEAD_CASE_ID)
        )
        assert_no_errors(
            _settle_dead_case_misses(
                collectors, DEAD_CASE_ID, warm_ids=(DEAD_CASE_ID - 1,)
            ),
            "execution landing no-run handoff",
        )
    finally:
        purge_project(api_client, pid)
