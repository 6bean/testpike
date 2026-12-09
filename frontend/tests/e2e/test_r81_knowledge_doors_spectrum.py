# -*- coding: utf-8 -*-
""" repayment door: R81 zero-phantom-scrollbar gauge on the knowledge
base page doors: detail drawer + rebuild-result dialog.

Form is the single-source gauge from dialog_geom.py via the shared R81
preamble r81_doors_shared (R40 — import block lives there, not here).

Real chain only: preview build -> admin 8081 -> core Feign -> ai-service
reconcile -> PostgreSQL. Fixture hygiene follows test_v02_knowledge_detail
(unique-prefixed seeds, own-prefix purge, no factory-table truncation):

 1. detail drawer — kb-detail-drawer seeded with two chunks and three
 hit rows so the body renders a real, sizable content set before the
 gauge measures it (drawer branch: a reserved gutter while the body
 fits is the defect form);
 2. rebuild-result dialog — kb-rebuild-result-dialog, gated behind
 TP_R81_KB_REBUILD_DOOR=1 because a full rebuild re-embeds every
 ACTIVE ledger row (~847 at booking time). The door is measured once
 in a dedicated background window and stays opt-out of the routine
 suite so no window pays that tax repeatedly (R57 cost discipline;
 the opt-out is booked in PROGRESS, not silent).

Three zero-tolerance checks ride each journey: 4xx/5xx, console
error/warning, browser Issues (assert_no_errors bundles all three).
"""
import os

from conftest import hard_goto, sql_query, MOUNT_BUDGET_MS, chunk_vector_dims
from r81_doors_shared import (  # noqa: F401  (single-source preamble)
    ADMIN_PASSWORD,
    BASE_URL,
    assert_dialog_zero_phantom_scrollbar,
    assert_no_errors,
    expect,
    inject_user_token,
    pytest,
    pytestmark,
)

_FULL_TEXT = "Login regression notes: " + "check username and password are not empty, then verify the captcha stays valid for five minutes, " \
    "finally lock the account for fifteen minutes after five consecutive failures. " * 2


def _seed_doc(pid: int, case_id: int, uniq: str) -> int:
    doc_id = int(sql_query(
        "INSERT INTO tp_knowledge_doc (project_id,pack_id,source_type,source_ref,title,content,status)"
        f" VALUES ({pid},0,'TEST_CASE',{case_id},'R81KBdoc_{uniq}','{_FULL_TEXT}','INACTIVE')"
        " RETURNING id").strip().splitlines()[0])
    for idx in (0, 1):
        sql_query(
            "INSERT INTO knowledge.tp_knowledge_chunk (id,content,metadata,embedding)"
            f" VALUES (gen_random_uuid(),'Chunk body {idx}-R81KB-{uniq}',"
            f"'{{\"doc_id\":\"{doc_id}\",\"case_id\":\"{case_id}\",\"source_type\":\"TEST_CASE\","
            f"\"project_id\":\"{pid}\",\"title\":\"R81KBdoc_{uniq}\",\"chunk_index\":\"{idx}\","
            f"\"lang\":\"java\",\"status\":\"ACTIVE\",\"pack_id\":\"0\",\"excellent\":false}}'::jsonb,"
            f"('[0' || repeat(',0',{chunk_vector_dims() - 1}) || ']')::vector)")
    for _ in range(3):
        sql_query(
            "INSERT INTO tp_knowledge_hit (doc_id,task_id,scene,chunk_ids)"
            f" VALUES ({doc_id},NULL,'STYLE_FEW_SHOT','[]'::jsonb)")
    return doc_id


def _purge(doc_id: int, uniq: str) -> None:
    sql_query(f"DELETE FROM tp_knowledge_hit WHERE doc_id={doc_id}")
    sql_query(f"DELETE FROM knowledge.tp_knowledge_chunk WHERE metadata->>'doc_id'='{doc_id}'")
    sql_query(f"DELETE FROM tp_knowledge_doc WHERE title LIKE 'R81KB%_{uniq}'")


def _goto_kb(page):
    hard_goto(page, f"{page.url.split('#')[0]}#/knowledge")
    expect(page.locator('[data-test="knowledge-page"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)


def test_r81_knowledge_detail_drawer_door(page, collectors, api_client, uniq):
    suffix = uniq[:6]
    doc_id = None
    seed_uniq = f"r81kb{suffix}"
    pid = None
    try:
        prj = api_client.post("/projects", json={
            "name": f"R81KB {suffix}", "code": f"RK{suffix.upper()}"})
        assert prj.json().get("code") == "0", f"project creation failed: {prj.text[:300]}"
        data = prj.json()["data"]
        pid = data["id"] if isinstance(data, dict) else data
        case = api_client.post("/cases", json={
            "projectId": pid, "title": f"R81KB source case {seed_uniq}",
            "precondition": "signed in", "expectedResult": "success",
            "priority": 2, "confidence": 2, "endType": "web", "status": 1,
            "steps": [{"stepNo": 1, "description": "open /login", "isAssert": 0}]})
        assert case.json().get("code") == "0", f"case creation failed: {case.text[:300]}"
        case_id = case.json()["data"]["id"]
        doc_id = _seed_doc(pid, case_id, seed_uniq)

        inject_user_token(page, "admin", ADMIN_PASSWORD)
        _goto_kb(page)
        row = page.locator(
            '[data-test="kb-table"] .el-table__body tbody tr.el-table__row'
        ).filter(has_text=f"R81KBdoc_{seed_uniq}")
        expect(row).to_have_count(1, timeout=MOUNT_BUDGET_MS)
        row.locator(f'[data-test="kb-detail-open-{doc_id}"]').click()
        drawer = page.locator('[data-test="kb-detail-drawer"]')
        expect(drawer).to_be_visible(timeout=MOUNT_BUDGET_MS)
        # Body must be rendered (content + chunk collapse + hit rows seeded)
        # before the gauge judges it.
        expect(page.locator('[data-test="kb-detail-content"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(page.locator('[data-test="kb-hits-table"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
        gauge = assert_dialog_zero_phantom_scrollbar(
            page, '[data-test="kb-detail-drawer"]')
        assert gauge["kind"] == "drawer", f"unexpected door kind: {gauge}"
        page.keyboard.press("Escape")
        expect(drawer).to_be_hidden(timeout=5000)

        assert_no_errors(collectors, "R81 knowledge detail drawer")
    finally:
        if doc_id is not None:
            _purge(doc_id, seed_uniq)
        if pid is not None:
            api_client.delete(f"/projects/{pid}")


@pytest.mark.skipif(
    os.environ.get("TP_R81_KB_REBUILD_DOOR") != "1",
    reason="full rebuild re-embeds every ACTIVE ledger row; measured in a "
           "dedicated opt-in window (booked in PROGRESS, R57 cost discipline)")
@pytest.mark.timeout(900)
def test_r81_knowledge_rebuild_result_dialog_door(page, collectors, api_client):
    inject_user_token(page, "admin", ADMIN_PASSWORD)
    _goto_kb(page)
    page.locator('[data-test="kb-rebuild-open"]').click()
    box = page.locator(".el-message-box")
    expect(box).to_be_visible(timeout=MOUNT_BUDGET_MS)
    box.locator(".el-message-box__btns button.el-button--primary").click()
    expect(box).to_be_hidden(timeout=5000)
    # The launch answers at once with a run token: the progress window follows
    # the run's frames, and the summary dialog opens when the run reaches its
    # closing frame (no request held open for the whole rebuild).
    expect(page.locator('[data-test="kb-rebuild-run-dialog"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
    result = page.locator('[data-test="kb-rebuild-result-dialog"]')
    expect(result).to_be_visible(timeout=620000)
    expect(page.locator('[data-test="kb-rebuild-close"]')).to_be_visible(timeout=5000)
    gauge = assert_dialog_zero_phantom_scrollbar(
        page, '[data-test="kb-rebuild-result-dialog"]')
    assert gauge["kind"] == "dialog", f"unexpected door kind: {gauge}"
    page.locator('[data-test="kb-rebuild-close"]').click()
    expect(result).to_be_hidden(timeout=5000)

    assert_no_errors(collectors, "R81 knowledge rebuild result dialog")
