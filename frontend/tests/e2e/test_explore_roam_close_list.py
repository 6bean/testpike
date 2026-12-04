"""Roam anomaly close list journey on the explore session detail page.

Real doors (strict-testing-standards): project and session creation ride the
full admin->core->PG gate chain (confirm=true, no SQL bypass); only the roam
run / anomaly ledger rows are seeded in SQL, following the tail-window
precedent so no real LLM roam run is burned. The browser then rides the real
read door GET /explore/sessions/{id}/roam (admin bridge -> core attribution)
and the real write doors (batch defect drafts / anomaly-to-case), which mint
drafts and one pending-review case server-side.

Spectrum:
T1 close list render: session + seeded run + 3 open anomalies -> section
   head, run line, table rows, per-row open status tags.
T2 anomaly to case: row action with one confirm click -> success receipt
   carrying the new case id -> the case row is verified persisted in PG.
T3 defect drafts batch: batch action with one confirm click -> receipt
   counts both anomalies -> silent re-read flips both status tags without
   any manual refresh click.
T4 no-run empty: session without any roam run -> honest guidance text on
   the empty face, run line absent (hard count assertion).

Three zero-tolerance checks (4xx/5xx + console error/warning + Issues panel)
run on every face; --headless=new posture comes from conftest.
"""

import re
import uuid

from conftest import BASE_URL, assert_no_errors, sql_query
from issues_monitor import assert_no_browser_issues
from playwright.sync_api import expect

RUN_STATUSES = ("console", "network", "layout")


def _make_project(api, tag: str) -> int:
    name = f"RoamClose_{tag}_{uuid.uuid4().hex[:6]}"
    r = api.post("/projects", json={
        "name": name,
        "code": f"RC{tag}{uuid.uuid4().hex[:4]}"[:10].upper(),
    })
    assert r.status_code == 200, f"create project failed: {r.text[:200]}"
    return r.json()["data"]


def _make_session(api, pid: int) -> int:
    r = api.post("/explore/sessions", json={
        "projectId": pid,
        "goalText": f"漫游异常处置验证 {uuid.uuid4().hex[:8]}",
        "startUrl": f"{BASE_URL}/#/login",
        "confirm": True,
    })
    assert r.status_code == 200, f"create session failed: {r.text[:200]}"
    sid = r.json()["data"]["session"]["id"]
    # Close the dispatch window right away: a done session is never claimed
    # by the resident executor, so no real roam run is burned behind this
    # fixture. The close-list read door keys on the ledger rows, not status.
    sql_query(f"UPDATE tp_explore_session SET status = 2 WHERE id = {sid}")
    return sid


def _seed_run(pid: int, sid: int) -> int:
    sql_query(
        f"DELETE FROM tp_roam_run WHERE explore_session_id = {sid}")
    rows = sql_query(
        "INSERT INTO tp_roam_run (project_id, explore_session_id, target_text,"
        " start_url, status) VALUES"
        f" ({pid}, {sid}, '处置清单验证', '{BASE_URL}/#/login', 'running')"
        " RETURNING id")
    # sql_query hands back raw psql stdout (a plain string), so the id must be
    # taken from the first LINE, not by [row][col] tuple indexing -- tuple
    # indexing silently returned one character of a two-digit id here.
    return int(rows.splitlines()[0])


def _seed_anomalies(run_id: int, pid: int, sid: int, kinds) -> list[int]:
    ids = []
    for kind in kinds:
        rows = sql_query(
            "INSERT INTO tp_roam_anomaly (roam_run_id, project_id,"
            " explore_session_id, anomaly_kind, page_url, dedup_hash, evidence)"
            " VALUES"
            f" ({run_id}, {pid}, {sid}, '{kind}',"
            f"  '{BASE_URL}/#/cases/{uuid.uuid4().hex[:6]}',"
            f"  '{uuid.uuid4().hex}', '{{\"note\": \"fixture\"}}'::jsonb)"
            " RETURNING id")
        ids.append(int(rows.splitlines()[0]))
    return ids


def _cleanup(pid: int, sid: int) -> None:
    sql_query(
        "DELETE FROM tp_roam_anomaly WHERE explore_session_id ="
        f" {sid}")
    sql_query(
        f"DELETE FROM tp_roam_run WHERE explore_session_id = {sid}")
    # Children of the fixture's cases must go first (plain FK, no cascade):
    # the receipt journey turns an anomaly into a case that carries steps.
    sql_query(
        "DELETE FROM tp_case_step WHERE case_id IN"
        f" (SELECT id FROM tp_test_case WHERE project_id = {pid})")
    sql_query(
        "DELETE FROM tp_case_requirement WHERE case_id IN"
        f" (SELECT id FROM tp_test_case WHERE project_id = {pid})")
    sql_query(
        "DELETE FROM tp_review_log WHERE case_id IN"
        f" (SELECT id FROM tp_test_case WHERE project_id = {pid})")
    sql_query(
        "DELETE FROM tp_script WHERE case_id IN"
        f" (SELECT id FROM tp_test_case WHERE project_id = {pid})")
    sql_query(
        "DELETE FROM tp_case_defect WHERE case_id IN"
        f" (SELECT id FROM tp_test_case WHERE project_id = {pid})")
    sql_query(f"DELETE FROM tp_defect WHERE project_id = {pid}")
    sql_query(f"DELETE FROM tp_ai_chat_draft WHERE project_id = {pid}")
    sql_query(f"DELETE FROM tp_test_case WHERE project_id = {pid}")
    sql_query(f"DELETE FROM tp_explore_step WHERE session_id = {sid}")
    sql_query(f"DELETE FROM tp_explore_session WHERE id = {sid}")
    sql_query(f"DELETE FROM tp_user_project WHERE project_id = {pid}")
    sql_query(f"DELETE FROM tp_project WHERE id = {pid}")


def _open_detail(page, sid: int):
    page.goto(f"{BASE_URL}/#/explore/{sid}", wait_until="domcontentloaded")
    expect(page.locator('[data-test="explore-detail-page"]')).to_be_visible(
        timeout=15000)


def _confirm_dialog(page):
    box = page.locator(".el-message-box")
    expect(box).to_be_visible(timeout=5000)
    box.locator(".el-message-box__btns button.el-button--primary").click()


def test_roam_close_list_render(logged_in, collectors, api_client, uniq):
    """T1: seeded run + 3 open anomalies render the close list with tags."""
    page = logged_in
    pid = _make_project(api_client, "t1")
    sid = _make_session(api_client, pid)
    try:
        run_id = _seed_run(pid, sid)
        aids = _seed_anomalies(run_id, pid, sid, RUN_STATUSES)
        _open_detail(page, sid)

        expect(page.locator('[data-test="roam-close-head"]')).to_be_visible()
        run_line = page.locator('[data-test="roam-run-line"]')
        expect(run_line).to_be_visible()
        expect(run_line).to_contain_text(f"漫游 #{run_id}")
        expect(page.locator('[data-test="roam-anomaly-table"]')).to_be_visible()

        for aid in aids:
            tag = page.locator(f'[data-test="roam-anomaly-status-{aid}"]')
            expect(tag).to_be_visible()
            # Open anomalies render amber (settling state); red stays reserved
            # for error-kind columns per the status-tone narrowing.
            expect(tag).to_have_class(re.compile(r"el-tag--warning"))
        assert (page.locator('[data-test^="roam-anomaly-status-"]').count()
                == len(aids)), "close list must render exactly the seeded rows"

        assert_no_errors(collectors, "roam close list render")
        assert_no_browser_issues(collectors["browser_issues"],
                                 "roam close list render")
    finally:
        _cleanup(pid, sid)


def test_roam_anomaly_to_case_receipt(logged_in, collectors, api_client, uniq):
    """T2: one row action + one confirm mints a pending-review case for real."""
    page = logged_in
    pid = _make_project(api_client, "t2")
    sid = _make_session(api_client, pid)
    try:
        run_id = _seed_run(pid, sid)
        aids = _seed_anomalies(run_id, pid, sid, ["network"])
        aid = aids[0]
        _open_detail(page, sid)

        page.locator(f'[data-test="roam-to-case-{aid}"]').click()
        _confirm_dialog(page)

        msg = page.locator(".el-message--success")
        expect(msg).to_be_visible(timeout=15000)
        text = msg.inner_text()
        m = re.search(r"已生成回归用例 #(\d+)", text)
        assert m, f"receipt must carry the new case id, got: {text}"
        case_id = int(m.group(1))

        rows = sql_query(
            "SELECT status FROM tp_test_case WHERE id ="
            f" {case_id}")
        assert len(rows) == 1, (
            f"case {case_id} claimed by the receipt is not persisted")

        assert_no_errors(collectors, "roam anomaly to case")
        assert_no_browser_issues(collectors["browser_issues"],
                                 "roam anomaly to case")
    finally:
        _cleanup(pid, sid)


def test_roam_defect_drafts_batch(logged_in, collectors, api_client, uniq):
    """T3: batch action raises drafts for both anomalies and flips the ledger."""
    page = logged_in
    pid = _make_project(api_client, "t3")
    sid = _make_session(api_client, pid)
    try:
        run_id = _seed_run(pid, sid)
        aids = _seed_anomalies(run_id, pid, sid, ["console", "layout"])
        _open_detail(page, sid)

        page.locator('[data-test="roam-defect-drafts"]').click()
        _confirm_dialog(page)

        msg = page.locator(".el-message--success")
        expect(msg).to_be_visible(timeout=15000)
        # Locale key layout.roamDraftsDone renders the settled Chinese wording
        # (classifier fixed in the wording pass); assert live contract text.
        expect(msg).to_contain_text("已创建 2 条缺陷草案")

        # Silent re-read contract: status tags flip to the settled tone with
        # ZERO manual refresh clicks from the operator.
        for aid in aids:
            tag = page.locator(f'[data-test="roam-anomaly-status-{aid}"]')
            expect(tag).to_have_class(re.compile(r"el-tag--info"),
                                      timeout=15000)

        assert_no_errors(collectors, "roam defect drafts batch")
        assert_no_browser_issues(collectors["browser_issues"],
                                 "roam defect drafts batch")
    finally:
        _cleanup(pid, sid)


def test_roam_no_run_empty_guidance(logged_in, collectors, api_client, uniq):
    """T4: session without a roam run shows the honest guidance, not an error."""
    page = logged_in
    pid = _make_project(api_client, "t4")
    sid = _make_session(api_client, pid)
    try:
        _open_detail(page, sid)

        empty = page.locator('[data-test="roam-anomaly-empty"]')
        expect(empty).to_be_visible()
        expect(empty).to_contain_text("没有漫游记录")
        assert (page.locator('[data-test="roam-run-line"]').count() == 0), (
            "run line must stay absent when no roam run exists")

        assert_no_errors(collectors, "roam no-run empty")
        assert_no_browser_issues(collectors["browser_issues"],
                                 "roam no-run empty")
    finally:
        _cleanup(pid, sid)
