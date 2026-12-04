# -*- coding: utf-8 -*-
"""Batch document upload spectrum (multi-file picker on the documents page).

Browser face of the batch door: a five-file selection containing one payload
the server refuses yields four accepted documents plus one itemized failure
row (name + reason + one-click retry through the proven single-file channel,
no second validation ladder). The second journey feeds the worst-case scale
fixture (a 32-file batch) and asserts the table stays paginated instead of
inlining the whole set.
"""

from pathlib import Path
import json
import os
import re
import time

from playwright.sync_api import expect

from conftest import BASE_URL, whitelist_expected_reject
from doc_page_fixtures import DOC_PAGE, upload_doc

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
    expect(page).to_have_url(re.compile(r"#/extraction\?"), timeout=20000)
    expect(page.locator('[data-test="doc-list-page"]')).to_be_visible(timeout=20000)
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
    btn.click()
    dialog = page.locator(DIALOG)
    expect(dialog).to_be_visible(timeout=5000)
    return dialog


def _ensure_upload_set(page, dialog, tag):
    """Upload-set door: submit stays gated until a bundle is picked; on a
    fresh project the inline create is the deterministic single-source path."""
    create = dialog.locator('[data-test="doc-upload-set-create"]')
    if create.count() == 0:
        return
    create.click()
    box = page.locator('.el-message-box')
    box.wait_for(state="visible", timeout=5000)
    box.locator("input").fill(f"batch set {tag}")
    box.locator(".el-message-box__btns .el-button--primary").click()
    page.wait_for_timeout(600)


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
        _ensure_upload_set(page, dialog, uniq)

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
        expect(rows).to_have_count(1, timeout=20000)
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
                f"good-{i}", timeout=15000)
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
        _ensure_upload_set(page, dialog, uniq)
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
        expect(pager).to_be_visible(timeout=10000)
        expect(pager).to_contain_text("32", timeout=10000)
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


def _set_row(drawer, name):
    rows = drawer.locator('[data-test="doc-set-row"]')
    for i in range(rows.count()):
        if rows.nth(i).locator('[data-test="doc-set-row-name"]').inner_text() == name:
            return rows.nth(i)
    raise AssertionError(f"document set {name!r} missing from the current drawer page")


def test_single_upload_pending_parse_is_never_a_failure(logged_in, api_client, tmp_path, uniq, collectors):
    """A freshly accepted document still being parsed reports progress, not
    failure: exactly one informational hint tells the user the list updates
    itself, and the fallback failure wording never reaches the screen."""
    page = logged_in
    pid = _mk_project(api_client, uniq)
    name = f"pending-parse-{uniq}"
    try:
        dialog = _open_dialog(page, pid)
        _ensure_upload_set(page, dialog, uniq)
        f = tmp_path / f"{name}.md"
        _write_md(f, f"Pending parse rule {uniq}")

        _stub_single_upload_pending(page, name)
        page.locator(DROP).set_input_files([str(f)])
        expect(page.locator(SUBMIT)).to_be_enabled(timeout=5000)
        page.locator(SUBMIT).click()

        info = page.locator(".el-message--info").last
        expect(info).to_be_visible(timeout=15000)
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
        for i in (1, 2):
            body = (
                f"# 整集提取 {i} {uniq}\n\n"
                f"## 库存同步\n\n库存同步每晚执行，失败重试窗口 30 分钟。\n"
                f"唯一标记 setx-{i}-{uniq}。\n"
            )
            doc_ids.append(upload_doc(
                token, pid, f"e2e-setx-{i}-{uniq}.md", body,
                category="REQUIREMENT_DOC")["id"])
        for doc_id in doc_ids:
            _wait_document_status(api_client, doc_id)

        r = api_client.post("/ai/doc-sets", params={"projectId": pid, "name": set_name})
        assert r.json().get("code") == "0", f"set create failed: {r.text[:300]}"
        sid = r.json()["data"]["id"]
        r = api_client.post(f"/ai/doc-sets/{sid}/assign", json=doc_ids)
        assert r.json().get("code") == "0", f"set assign failed: {r.text[:300]}"

        page.goto(f"{DOC_PAGE}&projectId={pid}", wait_until="domcontentloaded")
        expect(page.locator('[data-test="doc-list-page"]')).to_be_visible(timeout=20000)
        page.locator('[data-test="doc-set-manage-btn"]').click()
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
        expect(preview).to_be_hidden(timeout=10000)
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
