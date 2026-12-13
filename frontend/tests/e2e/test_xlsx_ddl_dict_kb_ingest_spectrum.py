"""XLSX data-dictionary knowledge-base ingest spectrum (closure face).

The KB ingest hook fires when a category=DDL_DICT document turns terminal
(DocumentServiceImpl.markSuccess -> publishKbIngest -> ai-service G1
ingest -> tp_knowledge_doc ledger row). The hook predates the xlsx format;
this spectrum proves a freshly added .xlsx dictionary rides the same hook
without a format-specific branch and shows up on the knowledge list/detail
face, the same shape pdf/md uploads produce.

Fixture bytes are generated with openpyxl at run time (no binary in git).
"""

import io
import time

import httpx
from playwright.sync_api import expect

from conftest import (
    ADMIN_PASSWORD,
    API_BASE,
    BASE_URL,
    assert_no_errors,
    inject_user_token,
    sql_query,
)
from conftest import MOUNT_BUDGET_MS  # shared mount/navigate wait budget
from conftest import click_after_mount
from issues_monitor import assert_no_browser_issues
from test_document_parse_visibility import _mk_project, _wait_terminal_parse

KB_PAGE = f"{BASE_URL}/#/knowledge"
XLSX_MIME = (
    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
)
_COLUMNS = ["表名", "字段名", "类型", "约束", "业务含义"]


def _ddl_xlsx_bytes() -> bytes:
    from openpyxl import Workbook

    wb = Workbook()
    ws = wb["Sheet"]
    ws.title = "数据字典"
    ws.append(_COLUMNS)
    for i in range(15):
        ws.append([
            "t_order_item",
            f"attr_{i:02d}",
            "VARCHAR(255)" if i % 2 else "BIGINT",
            "NOT NULL" if i % 3 else "NULLABLE",
            "订单行项目属性字段，字典用途夹具。",
        ])
    buf = io.BytesIO()
    wb.save(buf)
    return buf.getvalue()


def _upload_docx_like(api, pid: int, name: str, body: bytes, mime: str,
                      category: str) -> int:
    r = httpx.post(
        f"{API_BASE}/ai/documents",
        headers=api.headers,
        files={"file": (name, body, mime)},
        data={"projectId": str(pid), "category": category},
        timeout=60,
    )
    assert r.status_code == 200, f"upload {name} -> {r.status_code}: {r.text[:200]}"
    payload = r.json()
    assert payload.get("code") == "0", f"upload biz error: {payload}"
    return payload["data"]["id"]


def test_xlsx_ddl_dict_rides_the_kb_ingest_hook(page, collectors, api_client, uniq):
    """A DDL_DICT .xlsx lands a knowledge ledger row and the KB page shows it."""
    name = f"字典入库{uniq}.xlsx"
    # The upload channel books the ledger title from the stored display name,
    # which drops the extension (DocumentFileTypes.stripExtension) — same as
    # every pdf/md document already on the plane.
    display = name.removesuffix(".xlsx")
    pid = _mk_project(api_client, uniq)
    doc_id = None
    kb_id = None
    try:
        doc_id = _upload_docx_like(
            api_client, pid, name, _ddl_xlsx_bytes(), XLSX_MIME, "DDL_DICT"
        )
        status = _wait_terminal_parse(api_client, doc_id, timeout_s=180)
        assert status == 1, (
            f"xlsx parse did not succeed (status={status}); "
            "check the xlsx extractor dispatch for this slot"
        )

        # the ingest leg is asynchronous (MQ), so poll the ledger within a
        # bounded window instead of sleeping a fixed guess
        row = ""
        deadline = time.time() + 120
        while time.time() < deadline:
            row = sql_query(
                "SELECT id || '|' || title || '|' || coalesce(length(content), 0)"
                " FROM tp_knowledge_doc"
                f" WHERE source_type = 'DDL_DICT' AND source_ref::text = '{doc_id}'"
            )
            if row:
                break
            time.sleep(3)
        assert row, (
            f"no tp_knowledge_doc ledger row for document {doc_id} within 120s; "
            "the KB ingest consumer may be offline on this slot's vhost"
        )
        kb_id, title, content_len = row.split("|")
        assert title == display, f"ledger title drifted: {title!r} != {display!r}"
        assert int(content_len) > 0, "ledger row was booked with empty content"

        inject_user_token(page, "admin", ADMIN_PASSWORD)
        # pin the page segment via URL deep-link (useProjectPageContext reads
        # projectId first); without it the list follows the top-bar default
        page.goto(f"{KB_PAGE}?projectId={pid}", wait_until="domcontentloaded")
        kb_row = page.locator('[data-test="kb-table"] tbody tr').filter(
            has_text=display
        ).first
        expect(kb_row).to_be_visible(timeout=15000)
        click_after_mount(kb_row.locator('[data-test^="kb-detail-open"]').first)
        drawer = page.locator('[data-test="kb-detail-drawer"]')
        expect(drawer).to_be_visible(timeout=MOUNT_BUDGET_MS)
        # the ledger title rides the drawer header (knowledge.detailTitle),
        # the meta block books ids/times only
        expect(drawer.locator(".el-drawer__header")).to_contain_text(display)
        assert_no_errors(collectors, "xlsx DDL_DICT kb hook spectrum")
        assert_no_browser_issues(
            collectors.get("browser_issues", []), "xlsx DDL_DICT kb hook spectrum"
        )
    finally:
        if kb_id is not None:
            sql_query(f"DELETE FROM tp_knowledge_doc WHERE id = {kb_id}")
        if doc_id is not None:
            sql_query(f"DELETE FROM tp_document_chunk WHERE document_id = {doc_id}")
            sql_query(f"DELETE FROM tp_document WHERE id = {doc_id}")
