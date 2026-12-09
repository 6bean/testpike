"""Spec-wizard document-slot receipt chain: the file slot rides the shared door.

A document-family file (.docx here) picked in the file-drop tab must NOT
go through the retired raw-spec route — it is stored as a tp_document
(category TEST_SPEC) through the shared document door, then rides the
channel-B extract acknowledgement path: dispatch ack opens the R62 tail
window, the cost dialog answers, and the finished extraction auto-advances
into the endpoint preview (the same flow as a picked document, no second
parser — R40). Everything here is the real chain: real admin upload door,
real extract dispatch, real LLM extraction through the configured gateway.
"""

import time

import pytest
from conftest import (MOUNT_BUDGET_MS, 
    assert_no_errors,
    open_spec_import_dialog,
    sql_query,
)
from playwright.sync_api import expect
from test_chat_doc_attach_spectrum import _docx_bytes

# LLM extraction behind the ack can queue; the auto-preview wait carries its
# own expect timeout below, keep the per-test wall clock above it (window cap
# 1500s, this file runs alone in its window).
pytestmark = pytest.mark.timeout(420)

# Real terminal expect budget for the extraction landing on step 2.
_LANDED_TIMEOUT_MS = 300000


def _api_ok(r):
    assert r.status_code == 200 and str(r.json().get("code")) == "0", f"API 失败: {r.text[:300]}"
    return r.json()["data"]


def _pw_ok(r):
    """Business-code check for a Playwright-captured response (httpx shape
    differs: .status/.json()/.text())."""
    assert r.status == 200, f"HTTP {r.status}: {r.text()[:300]}"
    body = r.json()
    assert str(body.get("code")) == "0", f"业务码非 0: {r.text()[:300]}"
    return body.get("data")


def _spec_docx_paragraphs(uniq: str):
    """A tiny but complete interface description — the extractor must read
    these two endpoints out of plain text, mirroring the w1b fixture shape."""
    return [
        f"宠物商店接口说明 {uniq}",
        "GET /pets 查询宠物列表。查询参数 limit（integer，可选）。"
        "成功返回 HTTP 200，响应体为宠物数组；参数非法返回 HTTP 400。",
        "POST /pets 创建宠物。请求体 JSON，字段 name（string，必填）、tag（string，可选）。"
        "成功返回 HTTP 201。",
    ]


def _wait_doc_row(pid, timeout_s=30):
    """Poll the document door's bookkeeping until the TEST_SPEC row lands."""
    deadline = time.time() + timeout_s
    cols = ""
    while time.time() < deadline:
        cols = sql_query(
            "SELECT count(*) || '/' || coalesce(string_agg(doc_category, ','), '')"
            f" FROM tp_document WHERE project_id = {pid}")
        if cols.startswith("1/"):
            return cols
        time.sleep(1)
    return cols


def test_spec_import_doc_slot_rides_shared_door(page, collectors, api_client, uniq, tmp_path):
    project_name = f"文档槽导入项目{uniq}"
    pid = _api_ok(api_client.post("/projects", json={
        "name": project_name, "code": f"SLOT{uniq[:6].upper()}"}))
    docx_name = f"specdoc{uniq}.docx"
    docx_path = tmp_path / docx_name
    docx_path.write_bytes(_docx_bytes(_spec_docx_paragraphs(uniq)))
    try:
        dialog = open_spec_import_dialog(page, project_name)

        dialog.locator(".el-tabs__item").filter(has_text="拖拽文件").click()
        drop = dialog.locator('[data-test="spec-import-file-drop"]')
        dialog.locator('[data-test="spec-import-file-input"]').set_input_files(str(docx_path))
        # R71: the chosen name echoes back immediately.
        expect(drop).to_contain_text(docx_name, timeout=5000)

        # One click drives BOTH real doors: the shared document upload, then
        # the channel-B extract dispatch ack (they fire in that order).
        with page.expect_response(
            lambda r: "/ai/documents" in r.url and r.request.method == "POST"
        ) as upload_resp:
            with page.expect_response(
                lambda r: "/api-spec-previews/extract-from-document" in r.url
                and r.request.method == "POST"
            ) as dispatch_resp:
                dialog.locator('[data-test="spec-import-parse-btn"]').click()
        _pw_ok(upload_resp.value)

        # The shared document door really stored a TEST_SPEC tp_document.
        cols = _wait_doc_row(pid)
        assert cols.startswith("1/TEST_SPEC"), (
            f"文档槽未走共享文档门（期望 1 行 TEST_SPEC tp_document）: {cols}")

        # The dispatch ack must answer 200 with a usable estimate — the
        # numbers feed the cost dialog.
        assert dispatch_resp.value.status == 200, (
            f"抽取派工未 200: {dispatch_resp.value.status} "
            f"{dispatch_resp.value.text()[:200]}")
        estimate = _pw_ok(dispatch_resp.value)
        assert int(estimate["chunks"]) >= 1, f"派工回执无封组: {estimate}"

        # R62: the tail window opens at the ack (before the dialog is answered).
        tail = dialog.locator('[data-test="spec-import-tail"]')
        expect(tail).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(dialog.locator('[data-test="spec-import-extract-note"]')).to_contain_text(
            "抽取进行中", timeout=MOUNT_BUDGET_MS)  # no-cjk-keep: rendered Chinese UI text is the assertion target

        # Answer the cost dialog through the confirm door (cancelling would
        # still keep the dispatched run streaming by design — R62).
        cost = page.locator(".el-message-box:visible").filter(has_text="确认抽取")
        expect(cost).to_be_visible(timeout=MOUNT_BUDGET_MS)
        cost.locator("button", has_text="确认抽取").click()

        # Auto-preview after extraction lands: the AI note names the count and
        # the cards render — the real LLM must find the two documented
        # endpoints (GET /pets, POST /pets).
        detected = dialog.locator('[data-test="spec-import-detected"]')
        expect(detected).to_be_visible(timeout=_LANDED_TIMEOUT_MS)
        expect(detected).to_contain_text("AI 已从文档抽取", timeout=_LANDED_TIMEOUT_MS)
        cards = dialog.locator('[data-test="spec-import-card"]')
        expect(cards).to_have_count(2, timeout=15000)

        # One-click write through the existing apply door.
        dialog.locator('[data-test="spec-import-apply-btn"]').click()
        done = dialog.locator('[data-test="spec-import-done-created"]')
        expect(done).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(done).to_contain_text("已写入 2 个请求")

        assert sql_query(
            f"SELECT count(*) FROM tp_api_spec_preview WHERE project_id = {pid}"
        ) == "1", "回执链未落预览账"

        assert_no_errors(collectors, "文档槽共享门回执链全旅程")
    finally:
        # FK order: tp_api_spec_preview.source_document_id references
        # tp_document, so previews must be removed before the documents.
        sql_query(f"DELETE FROM tp_api_spec_preview WHERE project_id = {pid}")
        sql_query(f"DELETE FROM tp_document WHERE project_id = {pid}")
        api_client.delete(f"/projects/{pid}")
        api_client.delete(f"/projects/{pid}/purge?force=true")
        left = sql_query(
            f"SELECT (SELECT count(*) FROM tp_document WHERE project_id = {pid}) + "
            f"(SELECT count(*) FROM tp_api_spec_preview WHERE project_id = {pid}) + "
            f"(SELECT count(*) FROM tp_apitest_collection WHERE project_id = {pid})")
        assert left == "0", f"清理未回零: {left}"
