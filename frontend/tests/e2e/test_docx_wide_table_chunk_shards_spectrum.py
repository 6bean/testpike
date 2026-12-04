"""Wide-table DOCX chunking spectrum (document-format batch closure face).

A .docx whose table rows are longer than the shard budget must reach the
chunk store as whole-row shards: every shard repeats the header row pair,
every non-final shard carries the table-continuation marker with its
"index/total" position, and no table row is ever split across two chunks.
The splitter unit tests pin the algorithm; this spectrum pins the real
upload -> convert -> chunk path end to end and the documents list face
over the live stack.

Fixture bytes are generated with python-docx at run time (no binary in
git), mirroring the PIL-drawn rig used by the transcription journey.
"""

import io
import json
import re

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
from issues_monitor import assert_no_browser_issues
from test_document_parse_visibility import _mk_project, _wait_terminal_parse

DOC_PAGE = f"{BASE_URL}/#/extraction?tab=documents"
DOCX_MIME = (
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
)
HEADER = ["字段名称", "字段类型", "约束", "业务含义说明"]
ROW_COUNT = 100
_MARKER = re.compile(r"（表格续 (\d+)/(\d+)）")


def _wide_docx_bytes() -> bytes:
    """One 101-row four-column table, each data row past the shard budget."""
    from docx import Document

    doc = Document()
    doc.add_paragraph("订单域属性字典宽表夹具：验证逐片表头复制与整行切分语义。")
    table = doc.add_table(rows=ROW_COUNT + 1, cols=len(HEADER))
    table.style = "Table Grid"
    for i, head in enumerate(HEADER):
        table.rows[0].cells[i].text = head
    padding = "订单行项目扩展属性说明，刻意加长以突破单片字符预算，保证表格分片与续标行为在真实链路上可观测。"
    for r in range(ROW_COUNT):
        cells = table.rows[r + 1].cells
        cells[0].text = f"order_attr_{r:03d}"
        cells[1].text = "VARCHAR(255)"
        cells[2].text = "NOT NULL UNIQUE"
        cells[3].text = padding * 3
    buf = io.BytesIO()
    doc.save(buf)
    return buf.getvalue()


def _chunks(doc_id: int) -> list[str]:
    raw = sql_query(
        "SELECT json_agg(content ORDER BY seq) FROM tp_document_chunk"
        f" WHERE document_id = {doc_id}"
    )
    assert raw, f"document {doc_id} produced no chunks at all"
    return json.loads(raw)


def _upload_docx(api, pid: int, name: str, body: bytes) -> int:
    r = httpx.post(
        f"{API_BASE}/ai/documents",
        headers=api.headers,
        files={"file": (name, body, DOCX_MIME)},
        data={"projectId": str(pid)},
        timeout=60,
    )
    assert r.status_code == 200, f"upload {name} -> {r.status_code}: {r.text[:200]}"
    payload = r.json()
    assert payload.get("code") == "0", f"upload biz error: {payload}"
    return payload["data"]["id"]


def test_docx_wide_table_chunks_keep_header_and_markers(
    page, collectors, api_client, uniq
):
    """Every table shard repeats the header; rows never split across shards."""
    name = f"宽表分片{uniq}.docx"
    # Documents are listed by their stored display name, which drops the
    # file extension (DocumentFileTypes.stripExtension single source).
    display = name.removesuffix(".docx")
    pid = _mk_project(api_client, uniq)
    doc_id = None
    try:
        doc_id = _upload_docx(api_client, pid, name, _wide_docx_bytes())
        status = _wait_terminal_parse(api_client, doc_id, timeout_s=180)
        assert status == 1, (
            f"docx parse did not succeed (status={status}); "
            "check the converter dispatch and the service logs for this slot"
        )

        chunks = _chunks(doc_id)
        table_chunks = [c for c in chunks if "| order_attr_" in c]
        assert len(table_chunks) >= 2, (
            f"expected the over-budget table to shard, got {len(table_chunks)} "
            f"table chunks out of {len(chunks)}"
        )

        # 1) header copy on every shard that carries table rows
        for idx, content in enumerate(table_chunks):
            assert "| 字段名称" in content, (
                f"table shard #{idx} lost the copied header row: {content[:160]}..."
            )

        # 2) continuation markers are the exact prefix sequence 1/N..(N-1)/N
        markers = []
        for content in table_chunks:
            markers.extend(int(m[0]) for m in _MARKER.findall(content))
        totals = {
            int(t) for c in table_chunks for (_, t) in _MARKER.findall(c)
        }
        assert len(totals) == 1, f"shards disagree on the table total: {totals}"
        total = totals.pop()
        assert markers == list(range(1, total)), (
            f"continuation markers must run 1/{total}..{total - 1}/{total}, "
            f"got {markers}"
        )
        assert total == len(table_chunks), (
            f"marker total {total} disagrees with the shard count "
            f"{len(table_chunks)}"
        )

        # 3) whole-row integrity: each data row appears exactly once and no
        #    table line is cut mid-row across chunk boundaries
        data_rows = []
        for content in table_chunks:
            for line in content.split("\n"):
                if line.startswith("|"):
                    assert line.endswith("|"), (
                        f"table line cut across a shard boundary: {line[:120]}"
                    )
                if line.startswith("| order_attr_"):
                    data_rows.append(line)
        assert len(data_rows) == ROW_COUNT, (
            f"expected {ROW_COUNT} whole data rows, found {len(data_rows)}"
        )
        assert len(set(data_rows)) == ROW_COUNT, "a data row was duplicated"

        # 4) documents list face shows the parsed row
        inject_user_token(page, "admin", ADMIN_PASSWORD)
        page.goto(f"{DOC_PAGE}&projectId={pid}", wait_until="domcontentloaded")
        expect(
            page.locator('[data-test="doc-table"] tbody tr').filter(
                has_text=display
            ).first
        ).to_be_visible(timeout=15000)
        assert_no_errors(collectors, "docx wide-table shard spectrum")
        assert_no_browser_issues(
            collectors.get("browser_issues", []), "docx wide-table shard spectrum"
        )
    finally:
        if doc_id is not None:
            sql_query(
                f"DELETE FROM tp_document_chunk WHERE document_id = {doc_id}"
            )
            sql_query(f"DELETE FROM tp_document WHERE id = {doc_id}")
