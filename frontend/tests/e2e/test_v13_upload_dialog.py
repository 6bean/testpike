# -*- coding: utf-8 -*-

import os

import pytest
from conftest import BASE_URL
from playwright.sync_api import expect

BASE = BASE_URL

ENTRIES = [
    ("/documents", '[data-test="doc-upload-btn"]'),
    ("/skill-market", '[data-test="market-import-open"]'),
    ("/tool-market", '[data-test="tool-market-import-open"]'),
    ("/plugins", '[data-test="plugin-upload-open"]'),
]


def _mk_project(api_client, uniq, tag="V13"):
    pass
    r = api_client.post("/projects", json={
        "name": f"{tag}上传项目{uniq}", "code": f"{tag}{uniq[:6]}"})
    assert r.json().get("code") == "0", f"建项目失败: {r.text[:300]}"
    return r.json()["data"]


def _cleanup_project(api_client, pid):
    try:
        api_client.delete(f"/projects/{pid}")
    except Exception:
        pass


def _open_dialog(page, route, trigger, pid=None):
    url = f"{BASE}/#{route}"
    if pid is not None and route == "/documents":
        url = f"{url}?projectId={pid}"
    page.goto(url, wait_until="domcontentloaded")
    btn = page.locator(trigger).first
    try:
        expect(btn).to_be_visible(timeout=10000)
    except AssertionError:
        # Write-gated doors depend on /me/permissions landing after mount;
        # on a loaded machine that can race the first render (same shape as
        # the pick_project_in_header reload retry).
        page.reload(wait_until="domcontentloaded")
        expect(btn).to_be_visible(timeout=15000)
    btn.click()
    dialog = page.locator('[data-test="file-upload-dialog"]')
    expect(dialog).to_be_visible(timeout=5000)
    return dialog


def _pick(page, dialog, path):
    dialog.locator('[data-test="file-upload-drop"] input[type="file"]').set_input_files(str(path))


def _ensure_upload_set(page, dialog, tag):
    """Upload-set door (11-28 user report, required on the document page):
    submit stays gated until a bundle is picked. On a fresh project no set
    exists, so the inline-create door is the deterministic path (single-source
    createDocSet API behind it). Other entries have no such row — no-op."""
    create = dialog.locator('[data-test="doc-upload-set-create"]')
    if create.count() == 0:
        return
    create.click()
    box = page.locator('.el-message-box')
    box.wait_for(state="visible", timeout=5000)
    box.locator("input").fill(f"upload set {tag}")
    box.locator(".el-message-box__btns .el-button--primary").click()
    page.wait_for_timeout(600)


def test_v13_01_four_entries_same_component(logged_in, api_client, uniq):
    pass
    page = logged_in
    pid = _mk_project(api_client, uniq)
    hints = []
    for route, trigger in ENTRIES:
        dialog = _open_dialog(page, route, trigger, pid=pid)
        expect(dialog.locator('[data-test="file-upload-drop"]')).to_be_visible()
        expect(dialog.locator('[data-test="file-upload-submit"]')).to_be_disabled()
        hint = dialog.locator('[data-test="file-upload-drop"] .el-upload__text').inner_text()
        hints.append((route, hint.strip()))
        page.keyboard.press("Escape")
        expect(dialog).to_be_hidden(timeout=5000)
    _cleanup_project(api_client, pid)
    texts = {r: h for r, h in hints}
    distinct = set(texts.values())
    assert len(distinct) == 1, f"四入口拖拽提示文案不一致（应为公共件 locale 单源）：{texts}"


def test_v13_02_format_reject_message_consistent(logged_in, api_client, tmp_path, uniq):
    pass
    page = logged_in
    pid = _mk_project(api_client, uniq)
    # .exe is out-of-family for BOTH entries (docs accept grew to include
    # .txt/.csv/images in the document-format batch; skills take .md/.zip).
    bad = tmp_path / "payload.exe"
    bad.write_bytes(b"not an accepted upload")
    msgs = {}
    for route, trigger in [ENTRIES[0], ENTRIES[1]]:
        dialog = _open_dialog(page, route, trigger, pid=pid)
        _pick(page, dialog, bad)
        err = dialog.locator('[data-test="file-upload-error"]')
        expect(err).to_be_visible(timeout=10000)
        msgs[route] = err.inner_text().strip()
        page.keyboard.press("Escape")
    _cleanup_project(api_client, pid)
    assert msgs[ENTRIES[0][0]] == msgs[ENTRIES[1][0]], \
        f"格式拒绝文案不一致（应同模板=公共件单源）：{msgs}"
    assert "exe" in msgs[ENTRIES[0][0]].lower() or "格式" in msgs[ENTRIES[0][0]], \
        f"格式拒绝文案未含人话要素（扩展名/格式）：{msgs}"


def test_v13_03_oversize_human_message(logged_in, api_client, tmp_path, uniq):
    pass
    page = logged_in
    pid = _mk_project(api_client, uniq)
    big = tmp_path / "huge.md"
    with open(big, "wb") as f:
        os.truncate(f.fileno(), 61 * 1024 * 1024)
    dialog = _open_dialog(page, ENTRIES[0][0], ENTRIES[0][1], pid=pid)
    _pick(page, dialog, big)
    err = dialog.locator('[data-test="file-upload-error"]')
    expect(err).to_be_visible(timeout=10000)
    text = err.inner_text()
    assert "50" in text, f"超限人话提示未含上限数值：{text}"
    page.keyboard.press("Escape")
    _cleanup_project(api_client, pid)


def test_v13_04_upload_progress_and_success(logged_in, api_client, tmp_path, uniq):
    pass
    page = logged_in
    # layout sweep removed the page-level project picker: enter the page
    # the same way as the sibling cases here — a ?projectId= deep link (the
    # global header context is the single source and enables the upload button).
    pid = _mk_project(api_client, uniq, tag="V13b")
    page.goto(f"{BASE}/#/documents?projectId={pid}", wait_until="domcontentloaded")
    upload_btn = page.locator('[data-test="doc-upload-btn"]')
    try:
        expect(upload_btn).to_be_visible(timeout=10000)
    except AssertionError:
        # same permission-arrival retry as _open_dialog (batch runs are slower)
        page.reload(wait_until="domcontentloaded")
        expect(upload_btn).to_be_visible(timeout=15000)
    expect(upload_btn).to_be_enabled(timeout=10000)
    md = tmp_path / "v13_upload_probe.md"
    import uuid as _uuid
    token = _uuid.uuid4().hex[:12]
    md.write_text(f"# V13 统一上传件探针\n\nTC-V13-01 契约验证文档 {token}。\n", encoding="utf-8")
    dialog = _open_dialog(page, ENTRIES[0][0], ENTRIES[0][1], pid=pid)
    _ensure_upload_set(page, dialog, uniq[:6])
    _pick(page, dialog, md)
    submit = dialog.locator('[data-test="file-upload-submit"]')
    expect(submit).to_be_enabled(timeout=3000)
    submit.click()
    progress = dialog.locator('[data-test="file-upload-progress"]')
    closed_or_progress = page.wait_for_function(
        """() => {
            const p = document.querySelector('[data-test="file-upload-dialog"] [data-test=\\"file-upload-progress\\"]');
            const d = document.querySelector('[data-test="file-upload-dialog"]');
            const gone = !d || getComputedStyle(d).display === 'none';
            return !!p || gone;
        }""", timeout=15000)
    assert closed_or_progress, "上传后既无进度区挂载、对话框也未关闭（进度契约缺失）"
    expect(dialog).to_be_hidden(timeout=30000)
    row = page.locator('.el-table__row', has_text="v13_upload_probe").first
    expect(row).to_be_visible(timeout=15000)


def test_v13_05_selected_file_echo_and_remove(logged_in, api_client, tmp_path, uniq):
    """Selection-echo contract: after picking a file the dialog must show the
    file name at once, the remove control must reset the submit gate, and
    picking again after remove must echo once more (no silent selected state)."""
    page = logged_in
    pid = _mk_project(api_client, uniq, tag="V13c")
    md = tmp_path / "v13_echo_probe.md"
    md.write_text("# v13 echo probe\n", encoding="utf-8")
    md2 = tmp_path / "v13_echo_probe_again.md"
    md2.write_text("# v13 echo probe again\n", encoding="utf-8")
    dialog = _open_dialog(page, ENTRIES[0][0], ENTRIES[0][1], pid=pid)
    _ensure_upload_set(page, dialog, uniq[:6])
    sel = dialog.locator('[data-test="file-upload-selected"]')
    assert sel.count() == 0, "echo row must not mount before any file is picked"
    _pick(page, dialog, md)
    expect(sel).to_be_visible(timeout=3000)
    assert "v13_echo_probe.md" in sel.inner_text(), f"echo row does not name the file: {sel.inner_text()}"
    expect(dialog.locator('[data-test="file-upload-submit"]')).to_be_enabled(timeout=3000)
    dialog.locator('[data-test="file-upload-remove"]').click()
    expect(sel).to_have_count(0, timeout=3000)
    expect(dialog.locator('[data-test="file-upload-submit"]')).to_be_disabled(timeout=3000)
    # Re-pick must echo again. The real chooser was measured to re-fire on the
    # same file; the harness uses a second fixture file because set_input_files
    # with an identical path does not dispatch change.
    _pick(page, dialog, md2)
    expect(sel).to_be_visible(timeout=3000)
    assert "v13_echo_probe_again.md" in sel.inner_text()
    page.keyboard.press("Escape")
    _cleanup_project(api_client, pid)


def test_v13_06_whole_dialog_is_drop_target(logged_in, api_client, tmp_path, uniq):
    """Whole-dialog drop contract: the drop target is the dialog body, not only
    the dashed dragger. Dropping anywhere in the body (including the extra-form
    zone above the dragger) must pick the file and echo it; hovering a file drag
    over the body must light the affordance; after the drop the highlight resets;
    an out-of-type drop still shows the three-part refusal."""
    page = logged_in
    pid = _mk_project(api_client, uniq, tag="V13d")
    dialog = _open_dialog(page, ENTRIES[0][0], ENTRIES[0][1], pid=pid)
    _ensure_upload_set(page, dialog, uniq[:6])
    host = page.locator('[data-test="file-upload-drop-host"]')
    page.evaluate("""() => {
      const h = document.querySelector('[data-test="file-upload-drop-host"]');
      const dt = new DataTransfer();
      dt.items.add(new File(['x'], 'hover_probe.md', {type: 'text/markdown'}));
      h.dispatchEvent(new DragEvent('dragenter', {bubbles: true, cancelable: true, dataTransfer: dt}));
    }""")
    expect(page.locator('[data-test="file-upload-drop-host"].is-dragover')).to_be_visible(timeout=3000)

    def _drop(fname: str, mime: str):
        page.evaluate(
            r"""([fname, mime]) => {
              const h = document.querySelector('[data-test="file-upload-drop-host"]');
              const r = h.getBoundingClientRect();
              const dt = new DataTransfer();
              dt.items.add(new File(['# v13 body drop probe\n'], fname, {type: mime}));
              const opts = {bubbles: true, cancelable: true,
                            clientX: r.x + r.width / 2, clientY: r.y + 12, dataTransfer: dt};
              h.dispatchEvent(new DragEvent('dragover', opts));
              h.dispatchEvent(new DragEvent('drop', opts));
            }""",
            [fname, mime],
        )

    _drop("v13_body_drop.md", "text/markdown")
    sel = dialog.locator('[data-test="file-upload-selected"]')
    expect(sel).to_be_visible(timeout=3000)
    assert "v13_body_drop.md" in sel.inner_text(), f"body drop did not echo: {sel.inner_text()}"
    expect(host).not_to_have_class("is-dragover")  # the hover affordance resets after the drop
    # an out-of-type drop still names the rejected extension (.exe is out of
    # every entries' accept family)
    _drop("v13_body_drop.exe", "application/octet-stream")
    err = dialog.locator('[data-test="file-upload-error"]')
    expect(err).to_be_visible(timeout=10000)
    assert "exe" in err.inner_text(), f"drop refusal does not name the extension: {err.inner_text()}"
    # full journey: re-drop a valid file, submit, the row lands
    _drop("v13_body_drop.md", "text/markdown")
    expect(sel).to_be_visible(timeout=3000)
    dialog.locator('[data-test="file-upload-submit"]').click()
    expect(dialog).to_be_hidden(timeout=30000)
    row = page.locator('.el-table__row', has_text="v13_body_drop").first
    expect(row).to_be_visible(timeout=15000)
    page.keyboard.press("Escape")
    _cleanup_project(api_client, pid)
