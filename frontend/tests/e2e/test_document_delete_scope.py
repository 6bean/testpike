"""Document delete scope E2E: the confirmation dialog offers derived-asset
choices (knowledge always removed, requirement points and linked cases opt-in
with live counts) and the chosen scope lands on the server and database.

Two journeys share one throwaway project:
1. A document with derived requirement point + linked case (with step) +
   knowledge copies is deleted with both optional choices ticked: requirement
   soft-deleted, case soft-deleted, link gone, knowledge ledger/vector gone.
2. A second document with the same derived shape is deleted with no optional
   choice ticked: requirement and case stay active, knowledge copies still
   leave with the document.
"""
import json
import uuid

import httpx
from playwright.sync_api import expect

from conftest import (API_BASE, ADMIN_PASSWORD, ADMIN_USERNAME, BASE_URL,
                      MOUNT_BUDGET_MS, api_login, assert_no_errors,
                      chunk_vector_dims, click_after_mount, inject_user_token,
                      row_cmd, sql_query)
from doc_page_fixtures import upload_doc


def sql(q: str) -> str:
    return sql_query(q)


def _q(value: str) -> str:
    return value.replace("'", "''")


def _vector_literal() -> str:
    dims = chunk_vector_dims()
    return "[" + ",".join(["0"] * dims) + "]"


def _seed_derived(pid: int, doc_id: int, tag: str) -> dict:
    """Requirement point + linked case with one step + knowledge ledger/chunk."""
    title = f"delete-scope req {tag}"
    req_id = int(sql(
        "INSERT INTO tp_requirement (project_id, source, source_id, title, status, source_anchor) "
        f"VALUES ({pid}, 2, 'doc:{doc_id}', '{_q(title)}', 1, "
        f"'{{\"documentId\":\"{doc_id}\"}}'::jsonb) RETURNING id").splitlines()[0])
    case_no = f"DELSCOPE{tag.upper()[:12]}"
    case_title = f"delete-scope case {tag}"
    case_id = int(sql(
        "INSERT INTO tp_test_case (case_no, project_id, title, source) "
        f"VALUES ('{_q(case_no)}', {pid}, '{_q(case_title)}', 2) RETURNING id").splitlines()[0])
    sql("INSERT INTO tp_case_step (case_id, case_version, step_no, description) "
        f"VALUES ({case_id}, 1, 1, 'step one {_q(tag)}')")
    sql("INSERT INTO tp_case_requirement (case_id, requirement_id, created_by) "
        f"VALUES ({case_id}, {req_id}, 1)")
    ledger_id = int(sql(
        "INSERT INTO tp_knowledge_doc (project_id, pack_id, source_type, source_ref, title, content, status) "
        f"VALUES ({pid}, 0, 'TEST_SPEC', {doc_id}, '{_q('kb ' + tag)}', 'kb content', 'ACTIVE') RETURNING id"
    ).splitlines()[0])
    meta = json.dumps({"doc_id": ledger_id, "project_id": pid, "source_type": "TEST_SPEC"})
    sql("INSERT INTO knowledge.tp_knowledge_chunk (content, metadata, embedding) "
        f"VALUES ('chunk {_q(tag)}', '{_q(meta)}'::jsonb, '{_vector_literal()}'::vector)")
    return {"requirement_id": req_id, "case_id": case_id, "ledger_id": ledger_id}


def _open_documents(page, pid: int):
    inject_user_token(page, ADMIN_USERNAME, ADMIN_PASSWORD)
    page.goto(f"{BASE_URL}/#/documents?projectId={pid}", wait_until="domcontentloaded")
    page.reload(wait_until="domcontentloaded")
    expect(page.locator('[data-test="doc-list-page"]')).to_be_visible(timeout=15000)


def _open_delete_dialog(page, doc_name: str):
    row = page.locator('[data-test="doc-table"] tbody tr').filter(has_text=doc_name).first
    expect(row).to_be_visible(timeout=MOUNT_BUDGET_MS)
    row_cmd(page, row, "delete")
    dialog = page.locator('[data-test="doc-delete-dialog"]')
    expect(dialog).to_be_visible(timeout=MOUNT_BUDGET_MS)
    return dialog


def _confirm_delete(page, dialog):
    click_after_mount(dialog.locator('[data-test="doc-delete-confirm"]'))
    expect(page.locator('.el-message--success').filter(has_text="文档已删除").first).to_be_visible(timeout=15000)  # no-cjk-keep: Chinese UI text is the assertion target


def test_document_delete_scope_options_and_knowledge_mandatory(page, collectors, api_client, uniq):
    r = api_client.post("/projects", json={"name": f"删除范围项目{uniq}", "code": f"DEL{uniq[:5]}"})  # no-cjk-keep: zh project name fixture
    assert r.json().get("code") == "0", f"project create failed: {r.text[:300]}"
    pid = r.json()["data"]
    token = api_login(ADMIN_USERNAME, ADMIN_PASSWORD)
    try:
        # ── Journey 1: both optional choices ticked ──
        name_one = f"删除范围文档一{uniq}"  # no-cjk-keep: zh document name fixture
        doc_one = upload_doc(token, pid, f"{name_one}.md",
                             f"# 删除范围需求 {uniq}\n\n## 1. 背景\n\n文档删除范围校验。\n")
        doc_one_id = int(doc_one["id"])
        one = _seed_derived(pid, doc_one_id, uniq + "a")

        _open_documents(page, pid)
        dialog = _open_delete_dialog(page, name_one)

        knowledge = dialog.locator('[data-test="doc-delete-knowledge"]')
        expect(knowledge).to_contain_text("必选", timeout=MOUNT_BUDGET_MS)  # no-cjk-keep: rendered UI text is the assertion target
        expect(knowledge).to_contain_text("1 条", timeout=MOUNT_BUDGET_MS)  # no-cjk-keep: rendered UI text is the assertion target
        assert "is-disabled" in (knowledge.get_attribute("class") or ""), \
            "knowledge checkbox must be fixed disabled (mandatory removal)"
        assert dialog.locator('[data-test="doc-delete-knowledge"] input').is_checked(), \
            "knowledge checkbox must be checked"

        req_box = dialog.locator('[data-test="doc-delete-requirements"]')
        case_box = dialog.locator('[data-test="doc-delete-cases"]')
        expect(req_box).to_contain_text("1 条", timeout=MOUNT_BUDGET_MS)  # no-cjk-keep: rendered UI text is the assertion target
        expect(case_box).to_contain_text("1 条", timeout=MOUNT_BUDGET_MS)  # no-cjk-keep: rendered UI text is the assertion target

        click_after_mount(req_box)
        expect(dialog.locator('[data-test="doc-delete-unlink-note"]')).to_be_visible(timeout=5000)
        click_after_mount(case_box)
        expect(dialog.locator('[data-test="doc-delete-unlink-note"]')).to_have_count(0, timeout=5000)

        _confirm_delete(page, dialog)
        expect(page.locator('[data-test="doc-delete-dialog"]')).to_be_hidden(timeout=5000)
        expect(page.locator('[data-test="doc-table"] tbody tr')
               .filter(has_text=name_one)).to_have_count(0, timeout=MOUNT_BUDGET_MS)

        assert sql(f"SELECT count(*) FROM tp_document WHERE id={doc_one_id}") == "0"
        assert sql(f"SELECT deleted FROM tp_requirement WHERE id={one['requirement_id']}") == "1", \
            "requirement point must be soft-deleted when ticked"
        assert sql(f"SELECT deleted FROM tp_test_case WHERE id={one['case_id']}") == "1", \
            "linked case must be soft-deleted when ticked"
        assert sql(f"SELECT count(*) FROM tp_case_requirement WHERE requirement_id={one['requirement_id']}") == "0"
        assert sql(f"SELECT count(*) FROM tp_case_step WHERE case_id={one['case_id']}") == "1", \
            "step follows the soft-deleted case (recycle bin restore keeps it)"
        assert sql(f"SELECT count(*) FROM tp_knowledge_doc WHERE id={one['ledger_id']}") == "0", \
            "document knowledge ledger must be removed with the document"
        assert sql("SELECT count(*) FROM knowledge.tp_knowledge_chunk "
                   f"WHERE (metadata->>'doc_id')::bigint = {one['ledger_id']}") == "0", \
            "document vector chunks must be removed with the document"

        # ── Journey 2: no optional choice ticked ──
        name_two = f"删除范围文档二{uniq}"  # no-cjk-keep: zh document name fixture
        doc_two = upload_doc(token, pid, f"{name_two}.md",
                             f"# 删除范围需求二 {uniq}\n\n## 1. 背景\n\n保留资产删除校验。\n")
        doc_two_id = int(doc_two["id"])
        two = _seed_derived(pid, doc_two_id, uniq + "b")

        # The second document was uploaded through the API after the first
        # journey settled, so reload the page before opening its row dialog.
        page.reload(wait_until="domcontentloaded")
        expect(page.locator('[data-test="doc-list-page"]')).to_be_visible(timeout=15000)
        dialog = _open_delete_dialog(page, name_two)
        expect(dialog.locator('[data-test="doc-delete-knowledge"]')).to_contain_text("1 条", timeout=MOUNT_BUDGET_MS)  # no-cjk-keep: rendered UI text is the assertion target
        expect(dialog.locator('[data-test="doc-delete-requirements"]')).to_contain_text("1 条", timeout=MOUNT_BUDGET_MS)  # no-cjk-keep: rendered UI text is the assertion target
        _confirm_delete(page, dialog)
        expect(page.locator('[data-test="doc-table"] tbody tr')
               .filter(has_text=name_two)).to_have_count(0, timeout=MOUNT_BUDGET_MS)

        assert sql(f"SELECT count(*) FROM tp_document WHERE id={doc_two_id}") == "0"
        assert sql(f"SELECT deleted FROM tp_requirement WHERE id={two['requirement_id']}") == "0", \
            "requirement point stays active when the option is not ticked"
        assert sql(f"SELECT deleted FROM tp_test_case WHERE id={two['case_id']}") == "0", \
            "linked case stays active when the option is not ticked"
        assert sql(f"SELECT count(*) FROM tp_case_requirement "
                   f"WHERE requirement_id={two['requirement_id']}") == "1", \
            "requirement/case link stays when both assets stay"
        assert sql(f"SELECT count(*) FROM tp_knowledge_doc WHERE id={two['ledger_id']}") == "0", \
            "knowledge copies are always removed with the document"
        assert sql("SELECT count(*) FROM knowledge.tp_knowledge_chunk "
                   f"WHERE (metadata->>'doc_id')::bigint = {two['ledger_id']}") == "0"

        assert_no_errors(collectors, "document delete scope dialog and mandatory knowledge cleanup")
    finally:
        try:
            docs = api_client.get(f"/ai/documents?projectId={pid}&page=1&size=200")
            for d in (docs.json().get("data") or {}).get("list", []):
                api_client.delete(f"/ai/documents/{d['id']}")
            api_client.delete(f"/projects/{pid}/purge?force=true")
            for _ in range(20):
                r = api_client.get(f"/ai/documents?projectId={pid}&page=1&size=5")
                if ((r.json().get("data") or {}).get("total")) == 0:
                    break
                page.wait_for_timeout(500)
        except Exception:
            pass
