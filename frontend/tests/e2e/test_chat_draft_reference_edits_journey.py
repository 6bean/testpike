"""Draft-card reference-edit journey E2E (card-side undo + one-click form pick).

Chain under test: a case-write draft lands through the orchestrator's own frame
door; the server weaves plain catalog tokens in step descriptions into the
canonical reference dialect, lists unique hits as per-entry undo rows and
ambiguous tokens as candidate proposals. The human then revokes one automatic
completion and confirms one candidate form on the card; the write-back travels
PATCH /ai/chat/drafts/{id}/reference-edits BEFORE the apply ticket opens (a
refusal must not burn the ticket), survives a full page reload, and finally
reaches the applied case row.

Why a browser spectrum: the revoke/confirm door is exactly the one-click
confirmation surface; only the page proves the undo restores the ORIGINAL
wording (not a silently dropped reference), the pick replaces with the chosen
canonical only, and the ledger re-read after reload renders revoked entries as
a plain tag, never a fake second button.

Pinned pitfalls: a) CORE_BASE comes from the environment (slot ports), never a
hard-coded main-slot dial; b) the catalog rows must really reach the live
database before any assertion reads them (an empty catalog passes vacuously);
c) the ambiguous token stays plain text until a human picks, so the pre-edit
payload pins both shapes at once; d) scratch rows (env, credential, drafts,
case) are swept in the tail through the project purge door.
"""
import json
import os
import re
import time

import pytest
from conftest import (MOUNT_BUDGET_MS, BASE_URL, _set_sys_config_value,
                      fill_after_mount,
                      assert_no_errors, inject_token, land_draft_frame,
                      pick_project_in_header, sql_query)
from playwright.sync_api import expect
from test_ai_chat_page import (_purge_project, _seed_project,
                               _wait_streaming_message)

pytestmark = [pytest.mark.timeout(420), pytest.mark.xdist_group("draft-ref-edits")]

CORE_BASE = os.environ.get("TP_E2E_CORE_BASE") or \
    f"http://localhost:{os.environ.get('CORE_PORT', '8083')}"


def _draft_payload(draft_id: str) -> dict:
    raw = sql_query(f"SELECT payload_json::text FROM tp_ai_chat_draft WHERE id={draft_id}")
    return json.loads(raw)


def _step_one(payload: dict) -> dict:
    return payload["steps"][0]


def _wait_turn_sealed(msg_id: int) -> str:
    """Wait until the assistant turn leaves the streaming state.

    The sealed-history door joins draft rows onto finished turns only (design
    seam, see ChatFrameServiceImpl): while a turn is unsealed a reload shows
    the resume door instead of the card, so the reload assertions must run
    after sealing. Budget is hot-tunable via TP_E2E_SEAL_WAIT_S (seconds).
    """
    budget = float(os.environ.get("TP_E2E_SEAL_WAIT_S", "180"))
    deadline = time.time() + budget
    status = ""
    while time.time() < deadline:
        status = sql_query(
            f"SELECT status FROM tp_ai_chat_message WHERE id={msg_id}")
        if status and status != "streaming":
            return status
        time.sleep(2)
    raise AssertionError(
        f"assistant turn {msg_id} not sealed within {budget}s (last status: {status!r})")


def test_draft_reference_undo_and_pick_survive_reload(page, collectors, api_client, uniq):
    u = re.sub(r"[^a-z0-9]", "", uniq.lower())[:8]
    env_only = f"envonly{u}"          # unique ENV hit -> automatic decoration
    shared = f"shared{u}"             # same token in ENV + CRED -> candidate
    case_title = f"引用编辑旅程用例{uniq}"  # no-cjk-keep: functional zh case name is the entity under test
    pid = _seed_project(api_client, uniq, "DREF")
    pname = sql_query(f"SELECT name FROM tp_project WHERE id={pid}")
    _set_sys_config_value("ai.chat.exec-enabled", "true")
    _set_sys_config_value("ai.chat.case-draft.enabled", "true")

    # ---- catalog seed through the real doors, pinned to the live rows -----
    env_body = api_client.post(f"/projects/{pid}/envs", json={
        "name": f"drefEnv{u}", "envType": 2,
        "baseUrl": "http://localhost:8899",
        "configJson": json.dumps({env_only: "1", shared: "2"})}).json()
    assert env_body.get("code") == "0", f"env seed rejected: {env_body}"
    cred_body = api_client.post(f"/appauto/credentials?projectId={pid}", json={
        "projectId": pid, "name": f"dref cred {u}",
        "credKey": shared, "secret": "e2e-placeholder"}).json()
    assert cred_body.get("code") == "0", f"credential seed rejected: {cred_body}"
    env_row = sql_query(
        "SELECT config_json::text FROM tp_project_env WHERE project_id=%s" % pid)
    assert env_row and set(json.loads(env_row)) == {env_only, shared}, \
        f"env catalog rows not live: {env_row[:120]}"
    cred_row = sql_query(
        "SELECT count(*) FROM tp_credential WHERE project_id=%s AND cred_key='%s' AND status=1"
        % (pid, shared))
    assert cred_row == "1", f"credential catalog row not live: {cred_row}"

    new_case_id = ""
    try:
        # ---- a real streamed turn, so the card sits in a genuine ledger ----
        inject_token(page)
        page.goto(f"{BASE_URL}/#/ai/chat?projectId={pid}", wait_until="domcontentloaded")
        pick_project_in_header(page, pname)
        expect(page.locator('[data-test="chat-panel"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
        inp = page.locator('[data-test="chat-dock-input"]')
        fill_after_mount(inp, f"用例草案引用编辑探针{uniq}")  # no-cjk-keep: functional zh chat turn text
        inp.press("Enter")
        sid, msg_id = _wait_streaming_message(90, pid)

        step_desc = f"打开登录页并以 {env_only} 记录环境地址，随后用 {shared} 取得凭据"  # no-cjk-keep: zh step text carrying the plain reference tokens is the input under test
        action = {
            "title": case_title,
            "precondition": "存在有效测试账号",  # no-cjk-keep: functional zh draft field content
            "expectedResult": "登录后 3 秒内进入首页工作台",  # no-cjk-keep: functional zh draft field content
            "priority": 2, "confidence": 3, "endType": "web",
            "steps": [{"stepNo": 1, "description": step_desc, "isAssert": 0},
                      {"stepNo": 2, "description": "首页工作台可见", "isAssert": 1}],  # no-cjk-keep: functional zh step text (untouched sibling)
        }
        meta = {"executionId": 930000 + (sum(ord(c) for c in u) % 10000),
                "objectType": "CASE_WRITE", "caseId": 0, "baseVersion": 0,
                "toolName": "case.create", "model": "e2e-probe-model",
                "actionJson": json.dumps(action, ensure_ascii=False),
                "summary": f"引用编辑旅程草案：{case_title}", "schemaVersion": "v2"}  # no-cjk-keep: functional zh draft summary line
        draft_id = land_draft_frame(
            CORE_BASE, sid, msg_id, f"新建用例草案：引用编辑旅程 {uniq}", meta)  # no-cjk-keep: functional zh frame payload text

        # ---- server-side weave landed BEFORE any human action -------------
        payload = _draft_payload(draft_id)
        step = _step_one(payload)
        refs = step.get("autoRefs") or []
        assert len(refs) == 1, f"one unique hit expected, got: {refs}"
        assert refs[0]["family"] == "ENV" and refs[0]["key"] == env_only \
            and refs[0]["token"] == env_only and refs[0]["revoked"] is False, \
            f"unexpected autoRef shape: {refs[0]}"
        assert "{{ENV:%s}}" % env_only in step["description"], step["description"]
        assert shared in step["description"], "ambiguous token must stay plain until picked"
        cands = payload.get("refCandidates") or []
        assert len(cands) == 1 and cands[0]["token"] == shared \
            and sorted(cands[0]["proposals"]) == [f"{{{{CRED:{shared}}}}}",
                                                  f"{{{{ENV:{shared}}}}}"], \
            f"candidate proposals wrong: {cands}"

        # ---- card surface: one undo row + two proposal buttons -------------
        card = page.locator('[data-test="chat-draft-card"]')
        expect(card).to_be_visible(timeout=30000)
        expect(card.locator('[data-test="chat-draft-ref"]')).to_have_count(1)
        zone = card.locator('[data-test="chat-draft-ref-candidates"]')
        expect(zone).to_be_visible(timeout=MOUNT_BUDGET_MS)
        picks = zone.locator('[data-test="chat-draft-ref-pick"]')
        expect(picks).to_have_count(2)

        # ---- human edits: revoke the automatic hit, pick the CRED form -----
        card.locator('[data-test="chat-draft-ref-undo"]').click()
        picks.filter(has_text=f"{{{{CRED:{shared}}}}}").click()

        # Open the ticket: the write-back runs BEFORE the ticket is minted, so
        # a refused PATCH would leave no apply button here.
        confirm = card.locator('[data-test="chat-draft-confirm"]')
        expect(confirm).to_be_enabled(timeout=90000)
        confirm.click()
        apply_btn = card.locator('[data-test="chat-draft-apply"]')
        expect(apply_btn).to_be_visible(timeout=MOUNT_BUDGET_MS)

        # ---- write-back landed on the ledger -------------------------------
        payload = _draft_payload(draft_id)
        step = _step_one(payload)
        refs = {r["family"] + ":" + r["key"]: r for r in step.get("autoRefs") or []}
        assert f"ENV:{env_only}" in refs and refs[f"ENV:{env_only}"]["revoked"] is True, \
            f"revocation flag not stored: {refs}"
        assert f"CRED:{shared}" in refs and refs[f"CRED:{shared}"]["revoked"] is False, \
            f"confirmed pick not folded into a revocable entry: {refs}"
        desc = step["description"]
        assert env_only in desc and "{{ENV:%s}}" % env_only not in desc, \
            f"undone reference did not restore the original wording: {desc}"
        assert "{{CRED:%s}}" % shared in desc and "{{ENV:%s}}" % shared not in desc, \
            f"confirmed form missing or wrong family chosen: {desc}"
        assert not payload.get("refCandidates"), \
            f"consumed candidate must leave the proposal list: {payload.get('refCandidates')}"

        # ---- full reload: the ledger re-read shows the tag, not a fake button.
        # Seal the live turn first: the history door joins drafts only onto
        # finished turns, an unsealed turn reloads to the resume door instead.
        _wait_turn_sealed(msg_id)
        page.reload(wait_until="domcontentloaded")
        expect(page.locator('[data-test="chat-panel"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
        card = page.locator('[data-test="chat-draft-card"]').first
        expect(card).to_be_visible(timeout=30000)
        expect(card.locator('[data-test="chat-draft-ref-undone"]')).to_have_count(1)
        # Step wording renders in the step block; the fields block only carries
        # case-level scalars, so reading it never shows the edited description.
        steps_text = card.locator('[data-test="chat-draft-steps"]').inner_text()
        assert env_only in steps_text, \
            f"reload lost the restored original wording: {steps_text[:200]}"
        assert "{{CRED:%s}}" % shared in steps_text, \
            f"reload lost the confirmed canonical form: {steps_text[:200]}"
        assert "{{ENV:%s}}" % shared not in steps_text, \
            f"reload folded the wrong family for the shared token: {steps_text[:200]}"

        # ---- apply lands the edited text into the real case row -----------
        card.locator('[data-test="chat-draft-confirm"]').click()
        apply_btn = card.locator('[data-test="chat-draft-apply"]')
        expect(apply_btn).to_be_visible(timeout=MOUNT_BUDGET_MS)
        apply_btn.click()
        receipt = card.locator('[data-test="chat-draft-receipt"]')
        expect(receipt).to_be_visible(timeout=25000)

        new_case_id = sql_query(f"SELECT target_id FROM tp_ai_chat_draft WHERE id={draft_id}")
        assert new_case_id and new_case_id != "0", "apply produced no case row"
        step_desc_db = sql_query(
            "SELECT description FROM tp_case_step WHERE case_id=%s ORDER BY step_no LIMIT 1"
            % new_case_id)
        assert env_only in step_desc_db and "{{ENV:%s}}" % env_only not in step_desc_db \
            and "{{CRED:%s}}" % shared in step_desc_db, \
            f"applied case lost the edits: {step_desc_db[:200]}"
        assert sql_query(
            f"SELECT status FROM tp_ai_chat_draft WHERE id={draft_id}") == "2", \
            "the ledger row must flip to applied through the same door the page used"

        assert_no_errors(collectors, "draft reference edits journey")
    finally:
        if new_case_id:
            sql_query("DELETE FROM tp_case_step WHERE case_id=%s" % new_case_id)
            sql_query("DELETE FROM tp_test_case WHERE id=%s" % new_case_id)
        sql_query("DELETE FROM tp_ai_chat_draft WHERE session_id IN "
                  "(SELECT id FROM tp_ai_chat_session WHERE project_id=%s)" % pid)
        sql_query("DELETE FROM tp_credential WHERE project_id=%s" % pid)
        sql_query("DELETE FROM tp_project_env WHERE project_id=%s" % pid)
        _purge_project(api_client, pid)
        assert sql_query(f"SELECT count(*) FROM tp_project WHERE id={pid}") == "0", \
            "scratch project must not survive the probe"
