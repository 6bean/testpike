# -*- coding: utf-8 -*-
"""Batch document upload spectrum (multi-file picker on the documents page).

Browser face of the batch door: a five-file selection containing one payload
the server refuses yields four accepted documents plus one itemized failure
row (name + reason + one-click retry through the proven single-file channel,
no second validation ladder). The second journey feeds the worst-case scale
fixture (a 32-file batch) and asserts the table stays paginated instead of
inlining the whole set.
"""

import json
import os
import re
import time
from pathlib import Path

from conftest import (
    BASE_URL,
    MOUNT_BUDGET_MS,
    click_after_mount,
    whitelist_expected_reject,
)
from doc_page_fixtures import DOC_PAGE, ensure_upload_set, upload_doc
from playwright.sync_api import expect

UPLOAD_TRIGGER = '[data-test="doc-upload-btn"]'
DIALOG = '[data-test="file-upload-dialog"]'
DROP = '[data-test="file-upload-drop"] input[type="file"]'
SUBMIT = '[data-test="file-upload-submit"]'
FAILURE_ROWS = '[data-test="file-upload-failure-row"]'
RETRY_BTN = '[data-test="file-upload-retry"]'


def _mk_project(api_client, uniq):
    r = api_client.post("/projects", json={
        "name": f"BatchUpload {uniq}", "code": f"BU{uniq[:6]}"})
    assert r.json().get("code") == "0", f"project create failed: {r.text[:300]}"
    return r.json()["data"]


def _cleanup_project(api_client, pid):
    try:
        api_client.delete(f"/projects/{pid}")
    except Exception:
        pass


def _open_dialog(page, pid):
    # A bookmark visit is a fresh document load: land on the bookmark URL, then
    # reload so the SPA boots at '#/documents' and resolves the redirect during
    # boot. A hash-only goto inherits the previous page's render backpressure
    # (the workbench table repaints the whole project set right after login),
    # which starved the URL poll for the whole budget even though the redirect
    # itself is instant once the main thread is free.
    page.goto(f"{BASE_URL}/#/documents?projectId={pid}", wait_until="domcontentloaded")
    page.reload(wait_until="domcontentloaded")
    expect(page).to_have_url(re.compile(r"#/extraction\?"), timeout=MOUNT_BUDGET_MS)
    expect(page.locator('[data-test="doc-list-page"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
    btn = page.locator(UPLOAD_TRIGGER).first
    try:
        # First visit on the dev lane compiles the extraction page chunks on
        # demand; under parallel workers that cold transform can exceed a
        # short budget while the URL has already moved. Once cached, the same
        # wait is <2s, so the generous timeout only pays real cold starts.
        expect(btn).to_be_visible(timeout=40000)
    except AssertionError:
        # Write-gated doors can race /me/permissions landing (same reload
        # retry shape as the existing upload-dialog spectrum).
        page.reload(wait_until="domcontentloaded")
        expect(btn).to_be_visible(timeout=40000)
    click_after_mount(btn)
    dialog = page.locator(DIALOG)
    expect(dialog).to_be_visible(timeout=5000)
    return dialog


def _write_md(path: Path, title: str):
    path.write_text(
        f"# {title}\n\n"
        "The checkout module must reject a coupon that expired before the "
        "order timestamp, and log the rejection reason for the operator.\n",
        encoding="utf-8")


def _close_auto_extract(page):
    """A batch whose first accepted row is a requirement document opens the
    extract preview dialog automatically (one-click handoff). While that
    modal sits on top, the upload dialog underneath is not actionable, so
    dismiss it first; no-op when it never opened."""
    extract = page.locator('[data-test="extract-dialog"]')
    try:
        expect(extract).to_be_visible(timeout=3000)
        page.keyboard.press("Escape")
        expect(extract).to_be_hidden(timeout=5000)
    except AssertionError:
        pass


def test_batch_upload_five_with_one_bad_itemizes_and_retries(logged_in, api_client, tmp_path, uniq, collectors):
    page = logged_in
    pid = _mk_project(api_client, uniq)
    try:
        dialog = _open_dialog(page, pid)
        ensure_upload_set(page, dialog, uniq)

        goods = []
        for i in range(1, 5):
            f = tmp_path / f"good-{i}.md"
            _write_md(f, f"Checkout rule {i} for batch upload journey {uniq}")
            goods.append(f)
        # The refusal trigger must be a server-side designed gate: an empty
        # file under an OOXML extension is refused by the package-magic check
        # with the file named in the reason. A zero-byte .md is legal empty
        # text and would be accepted, so the old fixture asserted a refusal
        # the pipeline never implemented.
        bad = tmp_path / "zero-bytes-rejected.docx"
        bad.write_bytes(b"")

        page.locator(DROP).set_input_files([str(g) for g in goods] + [str(bad)])
        # R71 selection echo is per-file: one row per picked file (strict-mode
        # safe count assertion instead of to_be_visible on a multi-node locator).
        selected = dialog.locator('[data-test="file-upload-selected"]')
        expect(selected).to_have_count(5, timeout=5000)
        expect(page.locator(SUBMIT)).to_be_enabled(timeout=5000)
        page.locator(SUBMIT).click()

        # Partial failure keeps the dialog open and itemizes exactly one row.
        rows = dialog.locator(FAILURE_ROWS)
        expect(rows).to_have_count(1, timeout=MOUNT_BUDGET_MS)
        # The accepted-row handoff may have opened the extract preview on
        # top; dismiss it so the retry door underneath is actionable.
        _close_auto_extract(page)
        row_text = rows.first.inner_text()
        assert "zero-bytes-rejected.docx" in row_text, (
            f"failure row must name the rejected file: {row_text!r}")
        assert len(row_text.strip()) > len("zero-bytes-rejected.docx"), (
            f"failure row must carry a reason beyond the file name: {row_text!r}")

        # The four siblings landed: the list re-reads without any manual
        # refresh, and the rejected file never enters it. The table shows the
        # display name (extension stripped by the upload pipeline by design,
        # DocumentFileTypes.stripExtension), so rows are matched without the
        # ".md" suffix — asserting it would never be satisfiable on screen.
        for i in range(1, 5):
            expect(page.locator('[data-test="doc-table"]')).to_contain_text(
                f"good-{i}", timeout=MOUNT_BUDGET_MS)
        assert "zero-bytes-rejected" not in page.locator('[data-test="doc-table"]').inner_text(), (
            "rejected file must not appear in the document table")

        # Retry channel: one-click resend through the single-file door. The
        # refusal is the designed business reject (HTTP 400, code 40001), so
        # drop only that endpoint's entry and prove it fired exactly once.
        rows.first.locator(RETRY_BTN).click()
        page.wait_for_timeout(2500)
        dropped = whitelist_expected_reject(collectors, "/ai/documents", status=400)
        assert dropped == 1, (
            f"retry must fire exactly one single-file reject, dropped={dropped}")
        # Still refused (same content), row survives with its name — the
        # user is never left without the failing item on screen.
        expect(dialog.locator(FAILURE_ROWS)).to_have_count(1, timeout=5000)
        assert "zero-bytes-rejected.docx" in dialog.locator(FAILURE_ROWS).first.inner_text()

        page.keyboard.press("Escape")
        _close_auto_extract(page)
    finally:
        _cleanup_project(api_client, pid)


def test_batch_upload_worst_case_scale_stays_paginated(logged_in, api_client, tmp_path, uniq):
    """32-file batch under the hot ceiling: every row lands in the table and
    the page keeps pagination instead of inlining the full set."""
    page = logged_in
    pid = _mk_project(api_client, uniq)
    try:
        dialog = _open_dialog(page, pid)
        ensure_upload_set(page, dialog, uniq)
        files = []
        for i in range(1, 33):
            f = tmp_path / f"scale-{i:02d}.md"
            _write_md(f, f"Scale rule {i} for worst-case batch {uniq}")
            files.append(f)
        page.locator(DROP).set_input_files([str(f) for f in files])
        expect(page.locator(SUBMIT)).to_be_enabled(timeout=5000)
        page.locator(SUBMIT).click()

        # The batch door is one request reusing the single-file pipeline per
        # file with a visible progress face; the designed ceiling is the 300s
        # client budget, so a 32-file run must not be priced at 30s. Settle
        # wait is hot-adjustable for slow CI lanes.
        settle_ms = int(os.environ.get("E2E_BATCH_SETTLE_MS", "180000"))
        try:
            expect(dialog).to_be_hidden(timeout=settle_ms)
        except AssertionError:
            raise AssertionError(
                "batch dialog did not settle within {}ms: failure rows={}, "
                "progress row visible={}".format(
                    settle_ms,
                    dialog.locator(FAILURE_ROWS).count(),
                    page.locator('[data-test="file-upload-progress"]').count()))
        expect(dialog.locator(FAILURE_ROWS)).to_have_count(0)
        _close_auto_extract(page)

        # Worst-case table face: first page bounded, total says 32, page size
        # selector/pager visible (independent detail page remains reachable).
        pager = page.locator('[data-test="doc-pagination"]')
        expect(pager).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(pager).to_contain_text("32", timeout=MOUNT_BUDGET_MS)
        rows = page.locator('[data-test="doc-table"] .el-table__body tbody tr.el-table__row')
        assert rows.count() <= 20, (
            f"page must paginate instead of inlining all rows: {rows.count()}")
    finally:
        _cleanup_project(api_client, pid)


# ── Pending-parse and set-level extraction faces ──
PENDING_HINT = "正在解析"
NO_REFRESH_HINT = "完成后列表自动更新"
UNKNOWN_REASON = "原因未知"


def _stub_single_upload_pending(page, name):
    """Serve the upload door with the documented post-upload shape for a row
    that is still being parsed (status 0, no chunk yet).

    The picker posts a one-file batch (POST /ai/documents/batch), so the stub
    answers that endpoint with the batch envelope the page parses. Parsing
    settles asynchronously, so the wire response — not the timing — is what the
    outcome classifier must judge: status 0 means "still parsing", never
    "failed". Reads pass through untouched.
    """
    payload = {
        "code": "0",
        "msg": "ok",
        "data": {
            "total": 1,
            "successCount": 1,
            "failureCount": 0,
            "documents": [{
                "id": 990000001,
                "name": name,
                "category": "REQUIREMENT_DOC",
                "status": 0,
                "chunkCount": 0,
                "fileSize": 128,
                "type": "md",
            }],
            "failures": [],
        },
    }

    def handler(route, request):
        if request.method != "POST":
            route.continue_()
            return
        route.fulfill(status=200, content_type="application/json",
                      body=json.dumps(payload))

    page.route(re.compile(r"/ai/documents/batch(\?.*)?$"), handler)


def _wait_document_status(api_client, doc_id, want=1, budget_s=90):
    deadline = time.monotonic() + budget_s
    while time.monotonic() < deadline:
        r = api_client.get(f"/ai/documents/{doc_id}")
        data = r.json().get("data") or {}
        if str(data.get("status")) == str(want):
            return
        time.sleep(2)
    raise AssertionError(f"document {doc_id} not status={want} within {budget_s}s")


def _set_row(drawer, name, budget_s=20):
    """Locate a set row in the drawer, riding out the host page's project-scope
    follow-up: a deep-linked projectId can resolve after the drawer's first
    read, and the drawer re-reads on scope change, so poll until the row is
    rendered instead of asserting on the first snapshot."""
    deadline = time.monotonic() + budget_s
    while True:
        rows = drawer.locator('[data-test="doc-set-row"]')
        for i in range(rows.count()):
            if rows.nth(i).locator('[data-test="doc-set-row-name"]').inner_text() == name:
                return rows.nth(i)
        if time.monotonic() >= deadline:
            raise AssertionError(f"document set {name!r} missing from the current drawer page")
        time.sleep(1)


def test_single_upload_pending_parse_is_never_a_failure(logged_in, api_client, tmp_path, uniq, collectors):
    """A freshly accepted document still being parsed reports progress, not
    failure: exactly one informational hint tells the user the list updates
    itself, and the fallback failure wording never reaches the screen."""
    page = logged_in
    pid = _mk_project(api_client, uniq)
    name = f"pending-parse-{uniq}"
    try:
        dialog = _open_dialog(page, pid)
        ensure_upload_set(page, dialog, uniq)
        f = tmp_path / f"{name}.md"
        _write_md(f, f"Pending parse rule {uniq}")

        _stub_single_upload_pending(page, name)
        page.locator(DROP).set_input_files([str(f)])
        expect(page.locator(SUBMIT)).to_be_enabled(timeout=5000)
        page.locator(SUBMIT).click()

        info = page.locator(".el-message--info").last
        expect(info).to_be_visible(timeout=MOUNT_BUDGET_MS)
        info_text = info.inner_text()
        assert PENDING_HINT in info_text, (
            f"pending row must be announced as parsing: {info_text!r}")
        assert NO_REFRESH_HINT in info_text, (
            f"the hint must state the list self-updates: {info_text!r}")

        assert page.locator(".el-message--error").count() == 0, (
            "a parsing row was reported as a failed upload")
        body_text = page.locator("body").inner_text()
        assert UNKNOWN_REASON not in body_text, (
            "the fallback failure wording leaked onto the screen for a parsing row")
        assert "上传失败" not in body_text, (
            "a parsing row must never render the upload-failed wording")
    finally:
        try:
            page.unroute_all()
        except Exception:
            pass
        _cleanup_project(api_client, pid)


def test_docset_row_extract_opens_preview_and_running_set_is_gated(
        logged_in, api_client, uniq, collectors):
    """One-click whole-set extraction from the set directory: a single
    dispatch reusing the page's extraction channel opens the preview on the
    primary document; a set whose members are already extracting renders the
    entry disabled with the running count named."""
    page = logged_in
    pid = None
    set_name = f"E2E整集提取{uniq}"
    try:
        r = api_client.post("/projects", json={
            "name": f"SetExtract {uniq}", "code": f"SE{uniq[:6]}"})
        assert r.json().get("code") == "0", f"project create failed: {r.text[:300]}"
        pid = r.json()["data"]

        token = api_client.headers["Authorization"].split()[-1]
        doc_ids = []
        # Residual corpus shape. A chunk lands a pending step with the
        # zero-entry ledger note only when the extractor cannot cite one
        # verbatim sentence out of it, so every block below is either a
        # modal-verb requirement block (closes as done) or a thin metadata
        # block without a behaviour verb, a numbered entry row or quotable
        # prose (stays pending). The earlier shapes failed both ways: a six
        # chunk document gave the coverage loop so little to do that it
        # mined a validation item even out of the escaped tables, while
        # descriptive metadata prose is citable text. This is the PRD-grade
        # scale the shipped corpus (slot0 doc 10877) proves the gap against.
        #
        # Attribution fix (r12): the ledger row is keyed to the FIRST
        # document of the set, and the read-side gap query joins chunk
        # metadata with document_id = ledger document, so a thin block that
        # stays pending under the sibling document can never surface on the
        # ledger document's screen (r11 window proved it: both pending
        # chunks belonged to document 2 while the ledger named document 1).
        # All thin blocks therefore live only in document 1, and document 1
        # carries 18 requirement blocks ahead of them so the coverage loop
        # spends its rounds inside the ledger document's own tail.
        # Document 2 keeps two requirement blocks so the set is still
        # multi-document for the whole-set dispatch under test.
        rich = [
            ("库存同步", "库存同步任务必须每晚 02:00 执行，同步失败后应当进入 30 分钟重试窗口。"),  # no-cjk-keep: Chinese corpus text is the extraction input under test
            ("订单取消", "订单在发货前必须允许用户自助取消，取消成功后应当释放占用的库存额度。"),  # no-cjk-keep: Chinese corpus text is the extraction input under test
            ("优惠券校验", "结算时必须拒绝已过期优惠券，并记录拒绝原因供运营核对。"),  # no-cjk-keep: Chinese corpus text is the extraction input under test
            ("价格精度", "商品价格必须保留两位小数，四舍五入规则需在配置中声明。"),  # no-cjk-keep: Chinese corpus text is the extraction input under test
            ("权限隔离", "跨项目的数据查询必须校验调用方角色，越权请求应当被拒绝。"),  # no-cjk-keep: Chinese corpus text is the extraction input under test
            ("批量导入", "批量导入必须逐行回执失败项，导入结果需可下载核对。"),  # no-cjk-keep: Chinese corpus text is the extraction input under test
            ("消息通知", "任务失败时必须向负责人推送站内信，推送内容需包含失败原因。"),  # no-cjk-keep: Chinese corpus text is the extraction input under test
            ("审计留痕", "配置项变更必须记录变更前后值与操作人，审计日志应保留 180 天。"),  # no-cjk-keep: Chinese corpus text is the extraction input under test
            ("检索性能", "列表检索必须在 2 秒内返回，超时需提示用户缩小范围。"),  # no-cjk-keep: Chinese corpus text is the extraction input under test
            ("数据归档", "历史执行记录必须按月归档，归档后仍可查询明细。"),  # no-cjk-keep: Chinese corpus text is the extraction input under test
            ("会话保持", "登录会话必须在 30 分钟无操作后失效，失效前需提示用户续期。"),  # no-cjk-keep: Chinese corpus text is the extraction input under test
            ("导出限额", "数据导出必须限制单次行数上限，超限需分批导出并提示进度。"),  # no-cjk-keep: Chinese corpus text is the extraction input under test
            ("调度配置", "报表生成任务必须支持 cron 表达式配置，调度失败应当自动重试一次。"),  # no-cjk-keep: Chinese corpus text is the extraction input under test
            ("敏感脱敏", "手机号与邮箱在日志和界面展示时必须脱敏，导出场景需提供掩码开关。"),  # no-cjk-keep: Chinese corpus text is the extraction input under test
            ("版本回滚", "配置发布必须保留最近 5 个版本，回滚操作应当记录操作人与原因。"),  # no-cjk-keep: Chinese corpus text is the extraction input under test
            ("并发控制", "同一台账的编辑必须使用乐观锁，冲突时需提示刷新后重试。"),  # no-cjk-keep: Chinese corpus text is the extraction input under test
            ("附件校验", "上传附件必须校验文件类型标识与扩展名一致，校验失败需点名文件与原因。"),  # no-cjk-keep: Chinese corpus text is the extraction input under test
            ("告警限频", "同类告警推送必须限频，5 分钟窗口内的重复告警应合并为一条。"),  # no-cjk-keep: Chinese corpus text is the extraction input under test
        ]
        thin = (
            "## 文档签署\n\n|  |  |  |\n|---|---|---|\n|  |  |  |\n\n"  # no-cjk-keep: Chinese corpus text is the extraction input under test
            "## 页码索引\n\n第 4 页 共 12 页\n第 5 页 共 12 页\n\n"  # no-cjk-keep: Chinese corpus text is the extraction input under test
            "## 术语占位\n\n|  |  |\n|---|---|\n\n"  # no-cjk-keep: Chinese corpus text is the extraction input under test
            "## 附件清单\n\n附件 1\n附件 2\n"  # no-cjk-keep: Chinese corpus text is the extraction input under test
        )
        # Document 1 (the ledger document): 18 requirement blocks + thin tail.
        # Document 2 (sibling): 2 requirement blocks, no thin metadata blocks.
        shapes = {1: rich, 2: rich[:2]}
        for i in (1, 2):
            parts = [f"# 整集提取 {i} {uniq}\n\n"]  # no-cjk-keep: Chinese corpus text is the extraction input under test
            for name, sentence in shapes[i]:
                parts.append(
                    f"## {name}\n\n{sentence}\n唯一标记 setx-{i}-{name}-{uniq}。\n\n")  # no-cjk-keep: Chinese corpus text is the extraction input under test
            if i == 1:
                parts.append(thin)
            doc_ids.append(upload_doc(
                token, pid, f"e2e-setx-{i}-{uniq}.md", "".join(parts),
                category="REQUIREMENT_DOC")["id"])
        for doc_id in doc_ids:
            _wait_document_status(api_client, doc_id)

        r = api_client.post("/ai/doc-sets", params={"projectId": pid, "name": set_name})
        assert r.json().get("code") == "0", f"set create failed: {r.text[:300]}"
        sid = r.json()["data"]["id"]
        r = api_client.post(f"/ai/doc-sets/{sid}/assign", json=doc_ids)
        assert r.json().get("code") == "0", f"set assign failed: {r.text[:300]}"

        page.goto(f"{DOC_PAGE}&projectId={pid}", wait_until="domcontentloaded")
        expect(page.locator('[data-test="doc-list-page"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
        click_after_mount(page.locator('[data-test="doc-set-manage-btn"]'))
        drawer = page.locator('[data-test="doc-set-manage-drawer"]')
        expect(drawer).to_be_visible(timeout=5000)
        row = _set_row(drawer, set_name)

        extract_calls = []
        page.on("request", lambda req: extract_calls.append(req.url)
                if req.method == "POST" and re.search(r"/ai/doc-sets/\d+/extract$", req.url)
                else None)
        row.locator('[data-test="doc-set-extract-btn"]').click()

        preview = page.locator('[data-test="extract-dialog"]')
        expect(preview).to_be_visible(timeout=30000)
        assert len(extract_calls) == 1, (
            f"row-level whole-set extraction must dispatch exactly once: {extract_calls}")

        # Running gate (rendering contract): the directory read carries live
        # member progress, so a set whose documents are extracting must render
        # the entry disabled with the running count named.
        def stub_running(route, request):
            if request.method != "GET":
                route.continue_()
                return
            rows = [{
                "id": sid, "projectId": pid, "name": set_name, "note": None,
                "documentCount": 2, "extractedCount": 0, "extractingCount": 2,
                "updatedAt": None, "isDefault": False,
            }]
            route.fulfill(status=200, content_type="application/json",
                          body=json.dumps({"code": "0", "msg": "ok",
                                           "data": {"list": rows, "total": 1}}))

        page.route(re.compile(r"/ai/doc-sets(\?.*)?$"), stub_running)
        # The directory hands the user off to the page surface the moment a
        # whole-set dispatch is accepted — same contract as "view docs": the
        # drawer closes itself so the preview and the reloaded list are not
        # masked by it. Assert the hand-off, then reopen for the running gate.
        expect(drawer).to_be_hidden(timeout=5000)
        page.keyboard.press("Escape")
        expect(preview).to_be_hidden(timeout=MOUNT_BUDGET_MS)
        page.locator('[data-test="doc-set-manage-btn"]').click()
        expect(drawer).to_be_visible(timeout=5000)
        running_row = _set_row(drawer, set_name)
        expect(running_row.locator('[data-test="doc-set-extract-btn"]')).to_be_disabled()
        expect(running_row.locator('[data-test="doc-set-row-coverage"]')).to_contain_text("提取中")
    finally:
        try:
            page.unroute_all()
        except Exception:
            pass
        _cleanup_project(api_client, pid)
