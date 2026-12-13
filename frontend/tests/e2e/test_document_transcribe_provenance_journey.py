"""Machine-transcription provenance journey (image-document residual face).

Live assertion over the running slot0 stack for an image-document upload:
1. the parse settles terminal and the ledger books which transcription leg
   produced the chunks (tp_document.transcribe_route, CHECK-pinned set);
2. a full extraction run over the transcribed text completes with real
   preview items whose evidence anchors close the loop (every item carries
   a chunkId — no pending-anchor row survives a transcribed run);
3. the browser preview dialog echoes the machine-transcription badge
   (data-test extract-transcribe-tag) on the fidelity band, so a transcribed
   source is never shown as if it were native text.

Fixture helpers are imported from the sibling journeys (single source,
no duplicated upload/wait/replay code — R40).
"""

import io
import time

from playwright.sync_api import expect

from conftest import ADMIN_PASSWORD, BASE_URL, assert_no_errors, inject_user_token, sql_query
from conftest import MOUNT_BUDGET_MS
from conftest import click_after_mount
from test_document_parse_visibility import _mk_project, _upload_image, _wait_terminal_parse

_BOOKED_ROUTES = ("vision-transcribe", "ocr-transcribe", "raster-pdf")


def _make_table_png() -> bytes:
    """Render a real table screenshot: 820x560 grid with header + 4 data rows.

    PIL draws it at upload time (no binary fixture in git); the short side
    clears ai.doc.image.min-side-px so the transcriber never honestly refuses,
    and the cell text gives the vision/OCR leg something to transcribe.
    """
    from PIL import Image, ImageDraw

    img = Image.new("RGB", (820, 560), "white")
    d = ImageDraw.Draw(img)
    try:
        font = ImageFont = None
        from PIL import ImageFont as _IF
        font = _IF.load_default()
    except Exception:
        font = None
    cols = [0, 200, 420, 620, 812]
    rows = [0, 60, 140, 220, 300, 380]
    data = [
        ["编号", "模块", "操作", "预期结果"],
        ["TC-01", "登录", "输入正确口令提交", "进入工作台首页"],
        ["TC-02", "需求提取", "上传文档点击提取", "预览列出需求点"],
        ["TC-03", "用例生成", "勾选需求点生成", "生成多条待评审用例"],
        ["TC-04", "执行中心", "选择环境运行脚本", "结果带通过失败标记"],
    ]
    for i, r in enumerate(rows):
        d.line([(0, r), (819, r)], fill="black", width=2)
    for c in cols:
        d.line([(c, 0), (c, 379)], fill="black", width=2)
    for ri, row in enumerate(data):
        for ci, cell in enumerate(row):
            d.text((cols[ci] + 8, rows[ri] + 22), cell, fill="black", font=font)
    buf = io.BytesIO()
    img.save(buf, format="PNG")
    return buf.getvalue()


def _wait_terminal_extract(api, doc_id, timeout_s=900):
    """Poll the preview endpoint until the extraction generation settles.

    Returns (status, preview-dict). Status semantics are pinned by the core
    write-back contract (DocumentExtractionServiceImpl, single source):
    3 = running; terminal SUCCESS lands on 4 (STATUS_EXTRACTED, the same
    write-back clears extract_error and publishes the kb-ingest leg);
    a FAILED round lands back on 1 with a non-null extractError. The dialog
    polls these same values. (r203 live evidence: 4 + extractError=None +
    fidelity row booked = success; an earlier draft of this helper had the
    pair inverted and reported the green journey as red.)
    """
    deadline = time.time() + timeout_s
    while time.time() < deadline:
        r = api.get(f"/ai/documents/{doc_id}/extraction")
        body = r.json()
        assert body.get("code") == "0", f"预览读取失败: {str(body)[:200]}"
        data = body["data"]
        if data.get("status") != 3:
            return data.get("status"), data
        time.sleep(5)
    raise AssertionError(f"提取未在 {timeout_s}s 内落终态，运行窗不可判定")


def test_transcribe_provenance_preview_journey(page, collectors, api_client, uniq):
    png = _make_table_png()
    assert len(png) > 1000, "PIL 表格截图夹具生成异常（字节数过小）"

    pid = _mk_project(api_client, uniq)
    name = f"转录溯源旅程{uniq}"
    doc_id = _upload_image(api_client, pid, name, png)
    parse_st = _wait_terminal_parse(api_client, doc_id, timeout_s=300)
    assert parse_st == 1, f"图片转录未成功落终态（status={parse_st}），全链断言无从进行"

    # 1) ledger booking: the leg that produced the chunks is on the doc row
    raw = sql_query(
        f"SELECT coalesce(transcribe_route,'<null>') FROM tp_document WHERE id = {doc_id}")
    route = raw.strip().splitlines()[0]
    assert route in _BOOKED_ROUTES, \
        f"文档 {doc_id} 转录成功但来源账未落（transcribe_route={route}），来源单源失效"

    # 2) full extraction over the transcribed text reaches a terminal success
    r = api_client.post(
        f"/ai/documents/{doc_id}/extract",
        json={"modelHint": None, "dimensionHint": None, "chunkIds": None})
    assert r.status_code == 200, f"发起提取失败: {r.status_code} {r.text[:300]}"
    body = r.json()
    assert body.get("code") == "0", f"发起提取业务失败: {body.get('msg')}"
    ex_st, preview = _wait_terminal_extract(api_client, doc_id)
    assert ex_st == 4 and not preview.get("extractError"), (
        f"提取未成功落终态（status={ex_st}，错误={preview.get('extractError')}），"
        "转录文本进提取链的全链断言无从进行")
    items = preview.get("items") or []
    assert len(items) >= 1, "转录文本跑完整提取后预览条目为零，链路存在吞账"
    assert preview.get("transcribeRoute") == route, \
        f"预览回显来源({preview.get('transcribeRoute')})与账本({route})不一致"
    unanchored = [it for it in items if it.get("chunkId") is None]
    assert not unanchored, \
        f"锚闭环断裂：{len(unanchored)}/{len(items)} 条需求点无原文锚（转录块未归属）"

    # 3) browser door: the preview dialog echoes the machine-transcription badge
    inject_user_token(page, "admin", ADMIN_PASSWORD)
    page.goto(f"{BASE_URL}/#/documents?projectId={pid}", wait_until="domcontentloaded")
    page.reload(wait_until="domcontentloaded")
    expect(page.locator('[data-test="doc-list-page"]')).to_be_visible(timeout=15000)

    row = page.locator('[data-test="doc-table"] tbody tr').filter(has_text=name)
    expect(row).to_be_visible(timeout=MOUNT_BUDGET_MS)
    door = row.locator('[data-test="ra-extract"]')
    if door.count() == 0:
        # action overflow branch: reachable through the more-menu, never
        # silently skipped (explicit two-branch rule)
        click_after_mount(row.locator('[data-test="ra-more"]'))
    expect(door).to_be_visible(timeout=5000)
    door.click()

    dialog = page.locator('[data-test="extract-dialog"]')
    expect(dialog).to_be_visible(timeout=15000)
    badge = dialog.locator('[data-test="extract-transcribe-tag"]')
    expect(badge).to_be_visible(timeout=15000)
    assert "转录" in badge.inner_text(), \
        f"机器转录标文案不含来源词，回显失真: {badge.inner_text()!r}"
    # on-screen anchor closure: no pending-anchor chip inside data rows, and
    # at least one row offers the jump-back-to-source door (chunkId present).
    # r1867 triage reclassified the persistent match as a UI ghost node (the
    # hidden column-registration pass of el-table renders cell templates with
    # an empty row object outside tbody), not a data-source residual. Scope the
    # hard assertion to tbody rows (r1857 precedent) and capture outerHTML,
    # ancestor chain and geometry for every match so the evidence closes here.
    ghost_probe = page.evaluate(
        """() => Array.from(document.querySelectorAll('[data-test="extract-anchor-pending"]')).map((n) => {
            const chain = [];
            let p = n;
            while (p && p.tagName !== 'BODY' && chain.length < 12) {
                const cls = typeof p.className === 'string' ? p.className.trim().split(/\\s+/).slice(0, 2).join('.') : '';
                chain.push(p.tagName.toLowerCase() + (cls ? '.' + cls : ''));
                p = p.parentElement;
            }
            const r = n.getBoundingClientRect();
            const cs = getComputedStyle(n);
            return {
                outer: n.outerHTML.slice(0, 160),
                chain: chain.join(' < '),
                w: Math.round(r.width), h: Math.round(r.height),
                display: cs.display, visibility: cs.visibility,
                inTbody: !!n.closest('tbody'),
            };
        })"""
    )
    print(f"GHOST_PROBE_PENDING {ghost_probe}", flush=True)
    expect(dialog.locator('tbody [data-test="extract-anchor-pending"]')).to_have_count(0)
    expect(dialog.locator('[data-test="extract-source-btn"]').first).to_be_visible(timeout=MOUNT_BUDGET_MS)

    dialog.locator('[data-test="extract-close-btn"]').click()
    assert_no_errors(collectors, "transcribe provenance preview journey")
