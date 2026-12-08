"""Repair question card on the case detail face, in both screen languages.

The script repair loop no longer dead-ends into a handed-to-a-human sentence
when it cannot decide by itself: it parks on a question card on the shared
process stream, and the repair panel of the case detail page folds that stream
into a card the operator answers. This window proves the whole road on real
doors:

* the panel reads the question window through the real admin/core read door
  (`GET /api/v1/script-repairs/cases/{caseId}/process-events`), whose rows are
  seeded in SQL with the exact layout the repair loop writes
  (`job_kind='steps-repair'`, `level='ask'`, detail `kind=clarify-ask`,
  run token `repair:<sourceTaskId>:<round>`) so no LLM round is burned;
* the repair row itself is a real ledger row (`tp_script_repair`) with a
  source execution task that no longer exists, so the resumed message is
  skipped outside the gate instead of starting another round;
* the answer press rides the real admin answer door
  (`POST /api/v1/script-repairs/answer`) into core, which appends the answer
  frame on the same process stream and republishes the resume event.

The card body is server content (question/options), while the card chrome,
the panel heading and the receipt speak the screen language: both locales are
walked so a hard-coded Chinese string cannot pass as localized.

Three zero-tolerance checks (4xx/5xx + console error/warning + Issues panel)
run on every face; `--headless=new` comes from conftest.
"""

import json
import uuid

import pytest
from conftest import BASE_URL, assert_no_errors, sql_query, MOUNT_BUDGET_MS
from issues_monitor import assert_no_browser_issues
from playwright.sync_api import expect

JOB_KIND = "steps-repair"
SOURCE_TASK_ID = 999000781
ROUND = 1

FACES = {
    "zh-CN": {
        "question": "修复后仍然失败，接下来怎么处理？",
        "options": ["继续自动修复下一轮", "交给我手工改写"],
        "card_title": "需要你确认一点",
        "panel_title": "AI 修复记录",
        "receipt_marker": "已把",
    },
    "en-US": {
        "question": "The repaired script still fails. What now?",
        "options": ["Run one more automatic repair round", "Hand it to me to rewrite"],
        "card_title": "One point needs your call",
        "panel_title": "AI repair records",
        "receipt_marker": "Answered with",
    },
}


def _create_dataset(api, tag: str) -> tuple[int, int]:
    name = f"追问卡{tag}{uuid.uuid4().hex[:6]}"
    r = api.post("/projects", json={"name": name,
                                    "code": f"RC{tag}{uuid.uuid4().hex[:4]}"[:10].upper()})
    assert r.status_code == 200 and r.json().get("code") == "0", \
        f"create project failed: {r.text[:300]}"
    pid = r.json()["data"]
    r = api.post("/cases", json={
        "projectId": pid, "title": f"修复追问卡用例{tag}{uuid.uuid4().hex[:4]}",
        "precondition": "无", "expectedResult": "符合预期", "priority": 1,
        "confidence": 2, "endType": "web", "status": 3, "phase": 2,
        "steps": [{"stepNo": 1, "description": "打开演示页验证欢迎语", "isAssert": 1}],
    })
    assert r.status_code == 200 and r.json().get("code") == "0", \
        f"create case failed: {r.text[:300]}"
    return pid, r.json()["data"]["id"]


def _run_token() -> str:
    return f"repair:{SOURCE_TASK_ID}:{ROUND}"


def _seed_repair_ask(case_id: int, pid: int, spec: dict) -> None:
    proposal = "旧提案：补一条等待断言"
    sql_query(
        "INSERT INTO tp_script_repair (project_id, case_id, source_task_id,"
        " trial_task_id, round, proposal_summary, outcome, fail_note)"
        f" VALUES ({pid}, {case_id}, {SOURCE_TASK_ID}, NULL, {ROUND},"
        f" '{proposal}', 2, '试运行仍失败，交了人工')")
    detail = json.dumps({
        "kind": "clarify-ask",
        "question": spec["question"],
        "options": spec["options"],
        "slot": "repair.nextAction",
        "stepSeq": 1,
    }, ensure_ascii=False).replace("'", "''")
    summary = spec["question"].replace("'", "''")
    sql_query(
        "INSERT INTO tp_ai_task_event (job_kind, job_ref, run_token, level, summary, detail)"
        f" VALUES ('{JOB_KIND}', '{case_id}', '{_run_token()}', 'ask',"
        f" '{summary}', '{detail}')")


def _cleanup(api, case_id: int, pid: int) -> None:
    for statement in (
        f"DELETE FROM tp_ai_task_event WHERE job_kind = '{JOB_KIND}' AND job_ref = '{case_id}'",
        f"DELETE FROM tp_script_repair WHERE case_id = {case_id}",
    ):
        try:
            sql_query(statement)
        except Exception:
            pass
    for url in (f"/cases/{case_id}", f"/projects/{pid}", f"/projects/{pid}/purge?force=true"):
        try:
            api.delete(url)
        except Exception:
            pass


def _open_case_detail(page, locale: str, case_id: int) -> None:
    page.evaluate("(l) => localStorage.setItem('tp-locale', l)", locale)
    # A fresh document load at the detail URL: a same-document hash hop races
    # the router's first navigation right after login and lands back on the
    # dashboard, so the query string forces a real load whose initial route is
    # already the case detail.
    page.goto(f"{BASE_URL}/?e2e={uuid.uuid4().hex[:6]}#/cases/{case_id}",
              wait_until="domcontentloaded")
    expect(page.locator('[data-test="case-detail-root"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
    expect(page.locator('[data-test="repair-block"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)


def _watch_receipt(page) -> None:
    page.evaluate(
        """() => {
            window.__tpRepairReceipt = '';
            const grab = () => {
                const el = document.querySelector('[data-test="chat-clarify-receipt"]');
                if (el && el.textContent) window.__tpRepairReceipt = el.textContent.trim();
            };
            new MutationObserver(grab).observe(document.body,
                { subtree: true, childList: true, characterData: true });
            grab();
        }""")


@pytest.mark.parametrize("locale", list(FACES))
def test_repair_clarify_card_answer(locale, logged_in, collectors, api_client):
    """The parked repair question shows, localizes, and clears on one press."""
    spec = FACES[locale]
    page = logged_in
    pid, case_id = _create_dataset(api_client, locale[:2].upper())
    try:
        _seed_repair_ask(case_id, pid, spec)
        _open_case_detail(page, locale, case_id)

        card = page.locator('[data-test="case-repair-ask-card"]')
        expect(card).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(page.locator('[data-test="chat-clarify-question"]')).to_have_text(spec["question"])
        options = page.locator('[data-test^="chat-clarify-option-"]')
        expect(options).to_have_count(len(spec["options"]))
        expect(options.nth(0)).to_have_text(spec["options"][0])
        expect(card.locator(".chat-clarify-title")).to_have_text(spec["card_title"])
        expect(page.locator('[data-test="repair-block"] h3')).to_contain_text(spec["panel_title"])

        # Change the ledger row behind the panel: the silent re-read after the
        # answer must bring the new proposal text without any user reload.
        updated = "更新提案：等待态改由事件流表达"
        sql_query(f"UPDATE tp_script_repair SET proposal_summary = '{updated}'"
                  f" WHERE case_id = {case_id}")

        _watch_receipt(page)
        options.nth(0).click()
        expect(card).to_be_hidden(timeout=MOUNT_BUDGET_MS)

        receipt = page.evaluate("() => window.__tpRepairReceipt")
        assert receipt, f"the card must seal with a receipt in {locale}"
        assert spec["options"][0] in receipt, f"receipt must name the pressed option: {receipt!r}"
        assert spec["receipt_marker"] in receipt, \
            f"receipt must speak the screen language ({locale}): {receipt!r}"

        answered = sql_query(
            "SELECT detail FROM tp_ai_task_event"
            f" WHERE job_kind = '{JOB_KIND}' AND job_ref = '{case_id}'"
            " AND detail LIKE '%clarify-answer%' ORDER BY id DESC LIMIT 1")
        assert spec["options"][0] in answered, \
            f"the answer frame must land through the real door: {answered!r}"

        expect(page.locator('[data-test="repair-proposal"]').first).to_contain_text(
            updated, timeout=MOUNT_BUDGET_MS)

        assert_no_errors(collectors, f"repair clarify card {locale}")
        assert_no_browser_issues(collectors["browser_issues"], f"repair clarify card {locale}")
    finally:
        _cleanup(api_client, case_id, pid)
