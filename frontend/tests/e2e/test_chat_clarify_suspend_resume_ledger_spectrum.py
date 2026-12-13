
import json
import time

import pytest
from chat_spectrum_support import (
    BASE_URL,
    assert_no_errors,
    db_open_count,
    inject_token,
    purge_project,
    seed_project,
    sql_query,
    wait_streaming_message,
)
from conftest import MOUNT_BUDGET_MS, warm_chat_route
from playwright.sync_api import expect

# Four live streamed turns (clarify suspend + answer + plan proposal +
# resume) on the shared LLM loop.
pytestmark = [pytest.mark.timeout(720), pytest.mark.xdist_group("ai-chat-exec-switch")]

RESUME_COMMAND = "继续"  # GoalPlanLedger.RESUME_COMMAND — single source


def _goal_plan_rows(sid):
    """Newest ledger row — the same (plan_version DESC, revision DESC) door
    the reload fold uses (chat_spectrum_support.db_open_count is its sibling;
    a re-proposed plan can bump the revision on the same version)."""
    stored = sql_query(
        "SELECT steps_json FROM tp_ai_chat_goal_plan"
        f" WHERE session_id={sid}"
        " ORDER BY plan_version DESC, revision DESC LIMIT 1")
    return json.loads(stored) if stored else []


def _wait_turn_sealed(sid, budget_s):
    """Watches the newest assistant row until it leaves 'streaming'. Returns
    the last read status ('' = row never appeared). The clock matters here:
    the plan lanes persist soft/fire-and-forget, and sending the next ask
    while a turn is still streaming races the dock."""
    deadline = time.time() + budget_s
    sealed = ""
    while time.time() < deadline:
        sealed = sql_query("SELECT status FROM tp_ai_chat_message"
                           f" WHERE session_id={sid} AND role='assistant'"
                           " ORDER BY id DESC LIMIT 1")
        if sealed and sealed != "streaming":
            return sealed
        time.sleep(1)
    return sealed


def test_clarify_suspension_journals_ledger_and_resumes(page, collectors, api_client, uniq):
    """Clarify card renders on a suspended turn; a proposed ledger survives
    reload with equal open counts; the resume command reopens a streamed run."""
    pid = seed_project(api_client, uniq, "CLARIFYRESUME")
    try:
        inject_token(page)
        warm_chat_route(page, f"{BASE_URL}/#/ai/chat?projectId={pid}")
        expect(page.locator('[data-test="chat-panel"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)

        # Layer 1 — two single-tool asks, never one chained sentence. The
        # compound ask (plan first, then clarify, same turn) was measured
        # twice against the live loop and both runs drifted: r1978 sealed
        # after 18s with no clarify round at all, r1979 burned 62 tool
        # rounds and sealed without a body — the spectrum was pinning the
        # model's turn-taking luck, not the product wiring. Each built-in
        # now gets its own turn: this ask exercises the suspend door live
        # (accepted chat.clarify -> journaled clarify frame -> card, Layer
        # 2), the next ask exercises the ledger door (plan proposal reaches
        # tp_ai_chat_goal_plan, Layer 3). The same-turn "a suspended run
        # still journals the plan it proposed" invariant stays pinned at
        # L2 by GoalPlanReconcilerTest
        # .clarifySuspensionPersistsLedgerWithoutSpendingNudgeBudget —
        # one door, one owner; never re-burned against the live model.
        # Prose-only questions keep the turn on the normal finish door, so
        # the ask still pins the tool by name and forbids plain-text asking.
        page.locator('[data-test="chat-dock-input"]').fill(
            f"探针{uniq}：用澄清卡片（chat.clarify 工具）向我提问「这批用例按什么口径分组」"  # no-cjk-keep: dialog prompt payload rides the Chinese locale face
            "并停下等我回答；提问必须走澄清卡片工具，不要只在正文里问，也不要在回答之前开始执行")  # no-cjk-keep: dialog prompt payload rides the Chinese locale face
        page.locator('[data-test="chat-dock-input"]').press("Enter")

        sid, msg_id = wait_streaming_message(90, pid)

        # Layer 2 — the suspension posture: a clarify card renders from the
        # run's own journaled frame (never parked by the fixture here), and
        # the turn ends without the model executing anything.
        card = page.locator('[data-test="chat-clarify-card"]')
        expect(card.first).to_be_visible(timeout=180000)
        assert_no_errors(collectors, "clarify suspension renders its own card")

        # The suspend turn must seal before the plan ask opens (same clock
        # door Layer 4 uses below).
        sealed = _wait_turn_sealed(sid, 120)
        assert sealed and sealed != "streaming", \
            f"clarify turn never sealed (status {sealed!r}) — cannot open the plan turn"

        # Layer 2b — answer the pending clarify before the plan ask opens.
        # Measured live (r1984): with the question still hanging in the
        # session, the plan ask spent 39 ReAct steps and called chat.clarify
        # again instead of plan.propose — re-asking an unanswered question
        # is reasonable model behaviour, so the spectrum premise must clear
        # it first. This is the real send-door path (the same door Layer 5
        # resumes through), not a parked fixture: the clicked option must
        # land in the newest user row, the receipt must seal the card, and
        # the follow-up run must appear before the next ask (it is then
        # closed through the product stop door, not a wall-clock bet).
        option0 = card.locator('[data-test="chat-clarify-option-0"]')
        expect(option0).to_be_enabled(timeout=240000)
        chosen = " ".join(option0.inner_text().split())
        option0.click()
        deadline = time.time() + 60
        composed = ""
        while time.time() < deadline:
            composed = sql_query(
                "SELECT content FROM tp_ai_chat_message WHERE session_id="
                f"{sid} AND role='user' ORDER BY id DESC LIMIT 1")
            if chosen and chosen in " ".join(composed.split()):
                break
            time.sleep(1)
        assert chosen and chosen in " ".join(composed.split()), \
            f"the answered option never reached the ledger: {composed!r}"
        expect(page.locator('[data-test="chat-clarify-receipt"]')).to_be_visible(
            timeout=MOUNT_BUDGET_MS)
        # The follow-up streamed answer must exist before the plan ask rides
        # out, then it is closed through the product's own stop door.
        # Measured live (r1985): the post-answer run starts real multi-round
        # work (tool rounds after the grouping answer), so no fixed wall
        # clock pins its natural seal — the row was still streaming through
        # fresh LLM rounds when a 240s wait gave up. The stop button seals
        # the ledger row as aborted and keeps the partial answer honest,
        # which is exactly the serialization this layer needs. If the run
        # finishes on its own before the button mounts, the unconditional
        # ledger assertion below still decides (two real outcomes, never a
        # silently skipped assertion).
        deadline = time.time() + 240
        follow_id = ""
        while time.time() < deadline:
            follow_id = sql_query(
                "SELECT id FROM tp_ai_chat_message WHERE session_id="
                f"{sid} AND role='assistant' AND id>{msg_id}"
                " ORDER BY id DESC LIMIT 1")
            if follow_id:
                break
            time.sleep(1)
        assert follow_id, \
            f"the answer never opened a follow-up assistant row (asking msg {msg_id})"
        stop = page.locator('[data-test="chat-dock-stop"]')
        try:
            expect(stop.first).to_be_visible(timeout=10000)
            stop.first.click()
        except AssertionError:
            pass
        sealed = _wait_turn_sealed(sid, 180)
        assert sealed and sealed != "streaming", \
            f"the answer follow-up never sealed through the stop door (status {sealed!r})"
        assert_no_errors(collectors, "the pending clarify answers through the send door")

        # Layer 3 prelude — the plan ask rides its own turn: naming the
        # built-in (plan.propose) and the step budget keeps the proposal
        # above the plan-frame threshold while forbidding any execution.
        # The ask must also forbid a plain-text plan: a live run sealed the
        # turn in ~11s by writing the steps into the answer body, which the
        # old wording allowed while never reaching the ledger door.
        page.locator('[data-test="chat-dock-input"]').fill(
            f"探针{uniq}：给「把这批用例按分组口径整理归组」提一份三到五步的执行计划；"  # no-cjk-keep: dialog prompt payload rides the Chinese locale face
            "计划必须走计划工具（plan.propose），不要只在正文里列；提交计划后停下等我确认，"  # no-cjk-keep: dialog prompt payload rides the Chinese locale face
            "不要在确认之前开始执行")  # no-cjk-keep: dialog prompt payload rides the Chinese locale face
        page.locator('[data-test="chat-dock-input"]').press("Enter")
        wait_streaming_message(120, pid)

        # Layer 3 — the ledger door: the proposed plan reaches the DB even
        # though no step was ever executed. Retry window: the persist is
        # fire-and-forget soft.
        rows = []
        for _ in range(60):
            rows = _goal_plan_rows(sid)
            if rows:
                break
            time.sleep(1)
        open_now = db_open_count(sid)
        assert open_now >= 1, (
            f"the plan turn proposed steps but journaled no ledger rows "
            f"(session {sid}); the goal card would reload empty — INV5 defect")

        # Layer 4 first pins the CLOCK, not the snapshot: a re-proposal can
        # bump the newest revision while the turn is still streaming
        # (measured live: the ledger read 4 then 5 mid-stream while the
        # sealed card folded 7 — every version of that mismatch is the same
        # read race, not a ledger/card divergence). Wait for the assistant
        # row to seal, then read the newest row once — the door the reload
        # fold will use.
        sealed = _wait_turn_sealed(sid, 240)
        assert sealed and sealed != "streaming", \
            f"plan turn never sealed (status {sealed!r}) — cannot compare card to ledger"
        open_now = db_open_count(sid)

        # Layer 4 — reload through a real navigation: the card survives with
        # header counts equal to the sealed ledger's open steps (worst-scale
        # fold is pinned by the goal-progress spectrum; equality is here).
        page.reload(wait_until="domcontentloaded")
        goal = page.locator('[data-test="chat-goal-card"]')
        expect(goal).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(goal.locator('[data-test="chat-goal-count"]')).to_contain_text(str(open_now))
        assert_no_errors(collectors, "goal card reload keeps the proposed ledger")

        # Layer 5 — resume: the whole-prompt equality door opens a fresh
        # streamed run (the answer-from-nothing posture is the defect).
        page.locator('[data-test="chat-dock-input"]').fill(RESUME_COMMAND)
        page.locator('[data-test="chat-dock-input"]').press("Enter")
        wait_streaming_message(120, pid)
        # The resumed run must see the OPEN tail, not an empty history: the
        # ledger row is still the source after the resume turn opens.
        assert db_open_count(sid) >= 1
        assert_no_errors(collectors, "resume command reopens a streamed run on the open ledger")
    finally:
        purge_project(api_client, pid)
