"""Parked clarification card on the AI generation page (single face).

The generation stage-1 tool loop can stop on a question instead of guessing; the
page renders that question as one card under the status block and the card is
the only door that resumes the run. This window proves the cold-load face end
to end, riding real doors throughout (strict-testing-standards):

* the parked status is a real row of the task ledger (`tp_ai_task`), reached by
  the real generation door (`POST /api/v1/ai/generate`) and then flipped to the
  awaiting state exactly the way the park door does;
* the question frame is seeded in SQL with the same layout the server bridge
  writes (`job_kind='steps-gen'`, `level='ask'`, detail `kind=clarify-ask`) —
  seeding keeps a real LLM run from being burned, the browser still reads it
  through the real cursor/SSE tail (`/api/v1/ai/tasks/{id}/process-events`);
* the answer press rides the real admin answer door into core, which moves the
  row back to queued and appends the answer frame through that same door.

No event channel, status transition or answer path is stubbed.

Spectrum:
T1 cold load: a parked task opened by deep link shows the card with the
   question and its options (nothing is streaming), and the status block reads
   as awaiting.
T2 answer press: one click on an option seals the card, the task row returns to
   queued through the common state machine, and the answer frame lands in the
   task ledger carrying the chosen option.

Three zero-tolerance checks (4xx/5xx + console error/warning + Issues panel)
run on every face; --headless=new posture comes from conftest.
"""

import json
import uuid

from conftest import (BASE_URL, assert_no_errors, pick_project_in_header,
                     purge_project_child_rows, sql_query, MOUNT_BUDGET_MS)
from issues_monitor import assert_no_browser_issues
from playwright.sync_api import expect

JOB_KIND = "steps-gen"
ASK_QUESTION = "这批需求要不要顺带生成界面用例？"
ASK_OPTIONS = ["只生成接口用例", "接口与界面用例都生成"]
AWAITING_TEXT = "生成任务已暂停，等待你回答一个问题后继续"


def _make_project(api, tag: str) -> tuple[int, str]:
    name = f"B9追问_{tag}{uuid.uuid4().hex[:6]}"
    r = api.post("/projects", json={"name": name, "code": f"Q{tag}{uuid.uuid4().hex[:6]}"[:10].upper()})
    assert r.status_code == 200, f"create project failed: {r.text[:200]}"
    return r.json()["data"], name


def _create_task(api, pid: int) -> int:
    requirement = f"追问卡接线验证 {uuid.uuid4().hex[:8]}：登录后查询工单列表"
    r = api.post("/ai/generate", json={"projectId": pid, "requirement": requirement})
    assert r.status_code == 200, f"create gen task failed: {r.text[:200]}"
    row = sql_query(f"SELECT max(id) FROM tp_ai_task WHERE project_id = {pid}")
    assert row.strip().isdigit(), f"the generation door must land a task row: {row!r}"
    return int(row.strip())


def _seed_ask(task_id: int) -> None:
    detail = json.dumps(
        {"kind": "clarify-ask", "question": ASK_QUESTION,
         "options": ASK_OPTIONS, "slot": "gen.interface-only"},
        ensure_ascii=False,
    ).replace("'", "''")
    sql_query(
        "INSERT INTO tp_ai_task_event (job_kind, job_ref, run_token, level, summary, detail)"
        f" VALUES ('{JOB_KIND}', '{task_id}', '{task_id}', 'ask', 'clarify-ask', '{detail}')"
    )


def _cleanup(task_id: int, pid: int) -> None:
    sql_query(f"DELETE FROM tp_ai_task_event WHERE job_kind = '{JOB_KIND}' AND job_ref = '{task_id}'")
    sql_query(f"DELETE FROM tp_ai_task WHERE id = {task_id}")
    purge_project_child_rows(pid)


def _open_parked_task(page, name: str, task_id: int):
    page.goto(f"{BASE_URL}/#/ai/generate", wait_until="domcontentloaded")
    pick_project_in_header(page, name)
    page.goto(f"{BASE_URL}/#/ai/generate?task={task_id}", wait_until="domcontentloaded")
    return page


def test_ai_gen_parked_card_cold_load(logged_in, collectors, api_client, uniq):
    """A parked generation task shows its question card on a cold deep link."""
    page = logged_in
    pid, name = _make_project(api_client, "ask")
    task_id = _create_task(api_client, pid)
    try:
        _seed_ask(task_id)
        sql_query(f"UPDATE tp_ai_task SET status = 6 WHERE id = {task_id}")

        _open_parked_task(page, name, task_id)

        card = page.locator('[data-test="ai-gen-ask-card"]')
        expect(card).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(page.locator('[data-test="chat-clarify-question"]')).to_have_text(ASK_QUESTION)
        expect(page.locator('[data-test^="chat-clarify-option-"]')).to_have_count(len(ASK_OPTIONS))
        # the status block names the parked state in the user's words
        expect(page.locator(".task-awaiting")).to_contain_text(AWAITING_TEXT)

        assert_no_errors(collectors, "ai gen parked card cold load")
        assert_no_browser_issues(collectors["browser_issues"], "ai gen parked card cold load")
    finally:
        _cleanup(task_id, pid)


def test_ai_gen_parked_card_answer_resumes(logged_in, collectors, api_client, uniq):
    """One press on an option rides the real answer door and un-parks the task."""
    page = logged_in
    pid, name = _make_project(api_client, "ans")
    task_id = _create_task(api_client, pid)
    try:
        _seed_ask(task_id)
        sql_query(f"UPDATE tp_ai_task SET status = 6 WHERE id = {task_id}")

        _open_parked_task(page, name, task_id)
        card = page.locator('[data-test="ai-gen-ask-card"]')
        expect(card).to_be_visible(timeout=MOUNT_BUDGET_MS)

        page.locator('[data-test="chat-clarify-option-0"]').click()
        expect(card).to_be_hidden(timeout=MOUNT_BUDGET_MS)

        resumed = sql_query(f"SELECT status FROM tp_ai_task WHERE id = {task_id}").strip()
        # Parked=6; 1=queued, 2=running. One press must move the task out of the
        # parked state through the state machine; landing straight in running is
        # the worker picking it up, not a defect.
        assert resumed in ("1", "2"), (
            f"one option press must un-park the task into the queue or running, "
            f"never leave it parked: {resumed!r}")
        answered = sql_query(
            "SELECT count(*) FROM tp_ai_task_event"
            f" WHERE job_kind = '{JOB_KIND}' AND job_ref = '{task_id}'"
            f" AND summary = 'clarify-answer' AND detail LIKE '%{ASK_OPTIONS[0]}%'")
        assert answered.strip() == "1", f"the answer frame must land through the real door: {answered!r}"

        # silent re-read: the awaiting block is gone without any user reload
        expect(page.locator(".task-awaiting")).to_have_count(0, timeout=MOUNT_BUDGET_MS)

        assert_no_errors(collectors, "ai gen parked card answer")
        assert_no_browser_issues(collectors["browser_issues"], "ai gen parked card answer")
    finally:
        _cleanup(task_id, pid)
