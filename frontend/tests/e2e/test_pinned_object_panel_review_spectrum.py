
import json
import re
import httpx
import pytest
from conftest import (
    MOUNT_BUDGET_MS,
    BASE_URL,
    TESTER_PASSWORD,
    add_member,
    assert_no_errors,
    click_after_mount,
    core_base_url,
    inject_token,
    inject_user_token,
    land_draft_frame,
    mk_tester,
    purge_project,
    seed_project,
    sql_query,
)
from conftest import press_after_mount
from playwright.sync_api import expect
from test_selection_ask_and_palette_ask import _seed_case
from test_landing_row_focus_spectrum import DEAD_CASE_ID, _warm_case_detail

pytestmark = [pytest.mark.timeout(600)]

CASE_COUNT = 32  # worst-scale fixture: >= 30 rows per the display-scale law


def _journal_three_drafts_on(core: str, sid: int, case_id: int, token: str) -> None:
    """Open three assistant turns and journal one CASE_WRITE draft card per
    turn through the frame door — one frame, one card (post-V363 contract),
    so the same target legitimately carries three pending cards."""
    for i in range(3):
        opened = httpx.post(f"{core}/internal/ai-chat/sessions/{sid}/messages",
                            json={"role": "assistant", "content": f"fixture turn {token}-{i}"},
                            timeout=30).json()
        assert opened.get("code") == "0", opened
        msg_id = int(opened["data"])
        meta = {"objectType": "CASE_WRITE", "targetId": case_id,
                "actionJson": json.dumps({"title": f"钉住面板草案{token}{i}"}, ensure_ascii=False)}
        land_draft_frame(core, sid, msg_id, f"未提交改动草案 {token}-{i}", meta)


def test_pinned_panel_badge_counts_undecided_and_one_key_reaches_review(page, collectors, api_client, uniq):
    """TC-ITR-09 core half: 3 pending cards badge exactly 3; one key focuses the case."""
    pid = seed_project(api_client, uniq, "PINPANEL")
    token = uniq[:6].lower()
    core = core_base_url()
    # The workbench queue only shows cases assigned to the signed-in reviewer,
    # and the assign door rejects admin (requireTester guard, 40301) — so the
    # whole journey rides a dedicated tester session (q4/o8 pattern, single source).
    # The list door is data-scope=self for testers (created_by OR assignee), so
    # every seeded row goes to the tester too — the worst-scale panel and the
    # deep-link hit branch then share one honest session.
    tester_id, _nick = mk_tester(api_client, uniq, prefix="pin")
    tester_username = f"pintester_{uniq}"
    add_member(api_client, pid, tester_id)
    titles = [f"钉住面板{token}甲{i:02d}" for i in range(CASE_COUNT)]
    ids = [_seed_case(api_client, pid, t) for t in titles]
    target_id, target_title = ids[0], titles[0]
    for cid in ids:
        rr = api_client.post(f"/cases/{cid}/assign", json={"assigneeId": tester_id})
        assert rr.status_code == 200 and rr.json().get("code") == "0", rr.text[:200]
    sess = httpx.post(f"{core}/internal/ai-chat/sessions",
                      json={"projectId": pid, "userId": tester_id,
                            "title": f"pinned-fixture-{token}", "source": 1},
                      timeout=30).json()
    assert sess.get("code") == "0", sess
    sid_data = sess["data"]
    sid = int(sid_data["id"] if isinstance(sid_data, dict) else sid_data)
    _journal_three_drafts_on(core, sid, target_id, token)
    try:
        inject_user_token(page, tester_username, TESTER_PASSWORD)
        page.goto(f"{BASE_URL}/#/cases?projectId={pid}", wait_until="domcontentloaded")
        expect(page.locator('[data-test="case-table"]')).to_be_visible(timeout=15000)

        # Show every seeded row at once, then check them all through the
        # header select-all (the panel must survive the worst scale).
        click_after_mount(page.locator('[data-test="case-pagination"] .el-pagination__sizes .el-select'))
        # Scope to the open dropdown only: a page-wide item locator also
        # matches stale hidden options of other selects (they carry
        # aria-selected=true), which never become visible and stall the click.
        page.locator('.el-select-dropdown:visible .el-select-dropdown__item').filter(has_text="50").first.click()
        expect(page.locator('[data-test="case-table"] .el-table__body tr.el-table__row')).to_have_count(CASE_COUNT, timeout=15000)
        # EP renders the header through table.el-table__header (the former
        # `.el-table__head` path never existed on the DOM); select-all parks
        # every row at once for the worst-scale panel.
        page.locator('[data-test="case-table"] .el-table__header .el-checkbox').first.click()
        expect(page.locator('[data-test="case-ask-ai"]')).to_be_visible(timeout=5000)
        page.locator('[data-test="case-ask-ai"]').click()

        expect(page.locator('[data-test="ai-chat-dock"]')).to_be_visible(timeout=5000)
        expect(page.locator('[data-test="chat-chip-case"]')).to_have_count(CASE_COUNT, timeout=MOUNT_BUDGET_MS)
        expect(page.locator('[data-test="pinned-object-panel"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(page.locator('[data-test="pinned-object-row"]')).to_have_count(CASE_COUNT, timeout=MOUNT_BUDGET_MS)
        assert_no_errors(collectors, "pinned panel: worst-scale rows parked")

        target_row = page.locator('[data-test="pinned-object-row"]').filter(has_text=target_title)
        expect(target_row.locator('[data-test="pinned-pending-count"]')).to_have_text(f"未提交改动 3", timeout=15000)

        # The count is a read of the draft ledger — the review state machine
        # must not have moved (the case is still awaiting review).
        g = api_client.get(f"/cases/{target_id}")
        assert int(g.json()["data"]["status"]) == 1, "undecided drafts must not touch the review status"

        # One key into the review workbench, deep-link focused on that case.
        target_row.locator('[data-test="pinned-submit-review"]').click()
        # The deep link keeps its params (caseId/projectId must survive the
        # navigation, R24) — match the route head, not an exact URL.
        expect(page).to_have_url(re.compile(r"#/review\?"), timeout=MOUNT_BUDGET_MS)
        expect(page.locator('[data-test="review-page"]')).to_be_visible(timeout=15000)
        expect(page.locator('.quick-active-row')).to_be_visible(timeout=15000)
        assert target_title in page.locator('.quick-active-row').inner_text(), \
            "the deep-link must focus exactly the case the panel spoke of"
        assert_no_errors(collectors, "pinned panel: one key to the focused review row")
    finally:
        purge_project(api_client, pid)
        # Dedicated tester identity is fixture-owned: sweep zero residue (q4 pattern).
        sql_query(f"DELETE FROM tp_user_role WHERE user_id = {tester_id}")
        sql_query(f"DELETE FROM tp_user_project WHERE user_id = {tester_id}")
        sql_query(f"DELETE FROM tp_user WHERE id = {tester_id}")


def test_review_second_handoff_rearms_focus_on_the_open_workbench(page, collectors, api_client, uniq):
    """A second guide door onto the already-open workbench must move the focus.

    The chat dock pushes the screen the user is already on with a new case id
    (same path, new query). The workbench reads the deep link once at setup, so
    without re-arming every new id the first focused case stays highlighted and
    the user believes the second handoff was ignored. The address-bar navigation
    below is a same-document route update: it reuses this very component
    instance, exactly like the dock's own push.
    """
    pid = seed_project(api_client, uniq, "PINREARM")
    token = uniq[:6].lower()
    tester_id, _nick = mk_tester(api_client, uniq, prefix="pinre")
    tester_username = f"pinretester_{uniq}"
    add_member(api_client, pid, tester_id)
    title_a = f"落地复核甲{token}"
    title_b = f"落地复核乙{token}"
    try:
        ids = [_seed_case(api_client, pid, t) for t in (title_a, title_b)]
        for cid in ids:
            rr = api_client.post(f"/cases/{cid}/assign", json={"assigneeId": tester_id})
            assert rr.status_code == 200 and rr.json().get("code") == "0", rr.text[:200]
        inject_user_token(page, tester_username, TESTER_PASSWORD)
        page.goto(
            f"{BASE_URL}/#/review?projectId={pid}&caseId={ids[0]}",
            wait_until="domcontentloaded",
        )
        expect(page.locator('[data-test="review-page"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
        active = page.locator('.quick-active-row')
        expect(active).to_be_visible(timeout=15000)
        assert title_a in active.inner_text(), "the first handoff must focus its own case"

        target = f"/#/review?projectId={pid}&caseId={ids[1]}"
        page.evaluate(
            "(url) => { window.history.replaceState({}, '', url);"
            " window.dispatchEvent(new PopStateEvent('popstate')); }",
            target,
        )
        expect(page).to_have_url(re.compile(rf"caseId={ids[1]}"), timeout=MOUNT_BUDGET_MS)
        active_b = page.locator('.quick-active-row')
        expect(active_b).to_contain_text(title_b, timeout=15000)
        assert_no_errors(collectors, "review workbench: second handoff re-arms focus")
    finally:
        purge_project(api_client, pid)
        sql_query(f"DELETE FROM tp_user_role WHERE user_id = {tester_id}")
        sql_query(f"DELETE FROM tp_user_project WHERE user_id = {tester_id}")
        sql_query(f"DELETE FROM tp_user WHERE id = {tester_id}")


def _drop_dead_id_misses(collectors, missing_id, *extra_ids):
    """Drop only the deliberate misses of the absent ids, counting the drop.

    The detail screen asks several doors and the order/timing differs when the
    route was already warm, so this branch asserts the honest shape instead of a
    fixed endpoint list: at least one miss must have been answered (a missing
    404 can never pass silently), every 4xx of the absent ids is dropped, and
    every other 4xx/5xx/console entry still fails the zero-tolerance check.
    """
    needles = [str(missing_id)] + [str(i) for i in extra_ids]
    dropped = [
        e for e in collectors["network_4xx"] if any(n in e["url"] for n in needles)
    ]
    assert dropped, "the absent ids were answered without a single 4xx"
    filtered = dict(collectors)
    filtered["network_4xx"] = [
        e for e in collectors["network_4xx"] if e not in dropped
    ]
    filtered["console_errors"] = [
        c for c in collectors["console_errors"] if "status of 404" not in c
    ]
    return filtered


def test_review_deep_link_names_a_missing_case_honestly(page, collectors, api_client, uniq):
    """Deep-link miss branch: an id outside the reviewer segment gets the
    named reason plus the one door that still works (open the case detail) —
    never a silent no-op and never a dead-end instruction to search a list that
    cannot hold the case."""
    pid = seed_project(api_client, uniq, "PINMISS")
    token = uniq[:6].lower()
    seeded = _seed_case(api_client, pid, f"钉住面板{token}乙01")
    # Never assigned to admin, so it cannot be in the reviewer's queue; the
    # query id below cannot match any row at all.
    missing_id = seeded + 10 ** 9
    try:
        inject_token(page)
        _warm_case_detail(page, DEAD_CASE_ID)
        page.goto(f"{BASE_URL}/#/review?projectId={pid}&caseId={missing_id}",
                  wait_until="domcontentloaded")
        expect(page.locator('[data-test="review-page"]')).to_be_visible(timeout=15000)
        box = page.locator(".el-message-box")
        expect(box).to_be_visible(timeout=60000)
        expect(box.locator(".el-message-box__title")).to_contain_text(
            "未在当前列表中找到该用例")
        expect(box.locator(".el-message-box__message")).to_contain_text(
            "该用例不在当前列表中")
        expect(box.locator(".el-message-box__message")).to_contain_text(str(missing_id))
        confirm = box.locator(".el-message-box__btns .el-button--primary")
        expect(confirm).to_have_text("打开用例详情")
        press_after_mount(confirm, "Enter")
        expect(page).to_have_url(
            re.compile(rf"#/cases/{missing_id}$"), timeout=15000)
        expect(page.locator('[data-test="case-load-error"]')).to_be_visible(timeout=15000)
        assert_no_errors(
            _drop_dead_id_misses(collectors, missing_id, DEAD_CASE_ID),
            "review deep link: honest miss notice with a working door",
        )
    finally:
        purge_project(api_client, pid)
