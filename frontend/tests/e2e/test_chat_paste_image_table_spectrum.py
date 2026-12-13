"""Composer paste E2E spectrum .

Drives real ClipboardEvent paste dispatches against the live dialog composer
and asserts the full wire, not just the DOM:
- pasted screenshot bytes ride the SHARED upload door (the same
 POST /ai/chat/images channel the file picker uses -- proof there is no
 second upload path), land as a ready chip, and the fresh question's
 /stream body carries exactly the server-issued objectKey/fileName pair
 (the server-side attachment record: core minted the canonical key under
 the issuing project and the run door passed its H1 segment check with no
 refusal);
- an Excel-shaped TSV clipboard becomes a GFM pipe table at the caret and
 the outbound prompt carries the ``|---`` separator row;
- an HTML clipboard holding two <table> elements converts BOTH, in
 document order;
- a multi-line converted paste never sends by itself, and one Enter press
 still sends exactly once (R33: paste is orthogonal to the Enter-sends
 preference).

Every case ends with the 4xx/5xx + console + Issues-panel zero-tolerance
check; the browser runs through the shared new-headless rig posture.
"""
import json
import re
import time

import httpx
import pytest
from conftest import (
    BASE_URL,
    MOUNT_BUDGET_MS,
    assert_no_errors,
    core_base_url,
    inject_token,
    sql_query,
    warm_chat_route,
)
from conftest import (
    purge_project as _purge_project,
)
from conftest import (
    seed_project as _seed_project,
)
from playwright.sync_api import expect

# Shares the serialized ai-chat worker group: this family reloads the chat
# page against the shared config plane, so it must never run beside another
# chat spectrum mid-case.
pytestmark = [pytest.mark.timeout(420), pytest.mark.xdist_group("ai-chat-exec-switch")]

# 64x64 solid-blue PNG. Pixels matter on this leg: the booked image rides the
# real vision read channel (tp_ai_call_log row assertion), and the provider
# rejects either side <= 10px, so the old 1x1 placeholder degraded every read.
PNG_B64 = (
    "iVBORw0KGgoAAAANSUhEUgAAAEAAAABACAIAAAAlC+aJAAAAeklEQVR4nO3PUQkAIBTAwBfHOPbH"
    "MIbw4xAGC3Cbtc/XDRc0oAUNaEEDWtCAFjSgBQ1oQQNa0IAWNKAFDWhBA1rQgBY0oAUNaEEDWtCA"
    "FjSgBQ1oQQNa0IAWNKAFDWhBA1rQgBY0oAUNaEEDWtCAFjSgBQ1oQQNa8NgF+yZBPGwJpg8AAAAA"
    "SUVORK5CYII="
)

TSV_CLIPBOARD = "姓名\t分数\n阿明\t95\n阿红\t80"
HTML_TWO_TABLES = (
    "<p>前置说明</p>"
    "<table><tr><th>环境</th><th>地址</th></tr><tr><td>dev</td><td>192.0.2.1</td></tr></table>"
    "<p>中间说明</p>"
    "<table><tr><th>端口</th></tr><tr><td>8081</td></tr></table>"
)

# The paste handler reads clipboardData off a synthetic ClipboardEvent: a
# DataTransfer built in-page (items.add for files, setData for the text
# flavours) dispatched as 'paste' on the composer textarea. cancelable so
# preventDefault semantics stay observable -- the dispatch result is handed
# back so off-state cases can assert the event was NOT consumed.
_PASTE_JS = """
([b64, mime, plain, html]) => {
  const el = document.querySelector('[data-test="chat-dock-input"]');
  el.focus();
  const dt = new DataTransfer();
  if (b64) {
    const bin = atob(b64);
    const u8 = new Uint8Array(bin.length);
    for (let i = 0; i < bin.length; i++) u8[i] = bin.charCodeAt(i);
    dt.items.add(new File([u8], '现场截图.png', { type: mime }));
  }
  if (plain !== null) dt.setData('text/plain', plain);
  if (html !== null) dt.setData('text/html', html);
  const evt = new ClipboardEvent('paste', {
    clipboardData: dt, bubbles: true, cancelable: true,
  });
  el.dispatchEvent(evt);
  return evt.defaultPrevented;
}
"""


def _paste(page, b64=None, mime="image/png", plain=None, html=None):
    """Dispatch one synthetic paste; returns defaultPrevented."""
    return page.evaluate(_PASTE_JS, [b64, mime if b64 else None, plain, html])


def _open_chat(page, pid):
    """Enter the chat page (table conversion is unconditional code, so no
    config read gates the first paste any more)."""
    inject_token(page)
    warm_chat_route(page, f"{BASE_URL}/#/ai/chat?projectId={pid}")
    expect(page.locator('[data-test="chat-panel"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
    expect(page.locator('[data-test="chat-dock-input"]')).to_be_visible(timeout=5000)


def _send_and_capture_stream(page):
    """Enter-send one composed question and return the parsed /stream body."""
    inp = page.locator('[data-test="chat-dock-input"]')
    with page.expect_request(
            lambda r: r.method == "POST" and r.url.endswith("/stream")) as req_info:
        inp.press("Enter")
    return json.loads(req_info.value.post_data)


# Case-scoped visual catalogue row (model_type=3): the image-read ledger leg
# needs one enabled visual row, while the slot baseline deliberately keeps
# none (the appauto popup spectrum asserts the no-row refusal face). The row
# is created for this case only and deleted at case end. base_url and the
# stored credential are copied from the default generation row, so the same
# deployment gateway answers with the real vision model and no plaintext key
# ever touches the test surface.
VISION_ROW_NAME = "pasteimg-vision-{}"
VISION_MODEL_NAME = "qwen3.8-flash"


def _book_vision_row(uniq):
    """Insert the case-scoped type-3 catalogue row and wait until the
    internal briefs door (the exact read side ProjectLlmRouter uses) answers
    with it, so a hidden cache cannot decide the ledger leg instead of the
    product."""
    name = VISION_ROW_NAME.format(uniq)
    sql_query(
        "INSERT INTO tp_llm_config (name, provider, model_name, api_key, base_url,"
        " status, is_default, model_type, description)"
        f" SELECT '{name}', provider, '{VISION_MODEL_NAME}', api_key, base_url,"
        " 1, 0, 3, 'case-scoped visual catalogue row'"
        " FROM tp_llm_config WHERE model_type = 1 AND is_default = 1"
        " AND status = 1 LIMIT 1")
    deadline = time.time() + 60
    while time.time() < deadline:
        try:
            body = httpx.get(f"{core_base_url()}/internal/llm-configs/briefs",
                             params={"modelType": 3}, timeout=5).json()
            if any(b.get("modelName") == VISION_MODEL_NAME
                   for b in (body.get("data") or [])):
                return name
        except (httpx.HTTPError, ValueError):
            pass
        time.sleep(2)
    _drop_vision_row(name)
    pytest.fail(f"visual catalogue row {name} never became visible "
                "on /internal/llm-configs/briefs within 60s")


def _drop_vision_row(name):
    sql_query(f"DELETE FROM tp_llm_config WHERE name = '{name}'")


def test_pasted_image_rides_shared_upload_door_and_stream_payload(
        page, collectors, api_client, uniq):
    """Screenshot bytes pasted in: ready chip + server-issued pair on /stream."""
    pid = _seed_project(api_client, uniq, "PASTEIMG")
    vision_row = _book_vision_row(uniq)
    try:
        _open_chat(page, pid)
        with page.expect_response(
                lambda r: r.status == 200 and "/ai/chat/images" in r.url) as up_resp:
            _paste(page, b64=PNG_B64)
        view = up_resp.value.json()["data"]
        # Server-side record: the upload door is the SHARED one and minted the
        # canonical key under this project -- that (not the client body) is
        # the attachment booking evidence, same posture as the picker spectrum.
        assert view["objectKey"].split("/chat-image/")[0].rsplit("/", 1)[-1] == str(pid), \
            f"key must be minted under the issuing slice: {view['objectKey']}"
        expect(page.locator('[data-test="chat-image-item-ready"]')).to_have_count(1, timeout=15000)

        inp = page.locator('[data-test="chat-dock-input"]')
        inp.fill("只回答两个字：收到")
        body = _send_and_capture_stream(page)
        att = body.get("attachments")
        assert isinstance(att, list) and len(att) == 1 \
            and att[0]["objectKey"] == view["objectKey"] \
            and att[0]["fileName"] == view["fileName"], \
            f"pasted image must ride the stream payload as the server pair, got {att!r}"

        expect(page.locator('[data-test="chat-dock-stop"]')).to_have_count(0, timeout=180000)
        turn = page.locator('[data-test="chat-msg"][data-role="assistant"]').last
        expect(turn).to_contain_text(re.compile(r"\S"), timeout=MOUNT_BUDGET_MS)

        # Booking evidence for the replay ledger: the read channel really
        # opened the pasted picture -- a tp_ai_call_log row of the image-read
        # function stands for this scratch project. The run ledger is booked
        # inside the consumer's final transaction, which commits seconds after
        # the rendered turn lands, so the count is polled with a bounded wait
        # (same deadline posture as _book_vision_row): joining the async commit
        # before asserting, never racing it -- racing let teardown delete the
        # session mid-transaction and roll the booking away (id gaps in
        # tp_ai_call_log proved the rollback, not a lost call).
        deadline = time.time() + 60
        read_rows = 0
        while time.time() < deadline:
            read_rows = int(sql_query(
                "SELECT count(*) FROM tp_ai_call_log WHERE function = '对话用户图读图' "  # no-cjk-keep: business data literal (the call-log function label the product books, not screen text)
                f"AND project_id = {pid}"))
            if read_rows >= 1:
                break
            time.sleep(2)
        assert read_rows >= 1, \
            f"pasted image must book an image-read call log row, rows={read_rows}"

        assert_no_errors(collectors, "pasted image rides the shared door")
    finally:
        _drop_vision_row(vision_row)
        _purge_project(api_client, pid)
        sql_query(f"DELETE FROM tp_ai_call_log WHERE project_id = {pid}")


def test_pasted_excel_tsv_becomes_gfm_and_the_prompt_carries_the_separator_row(
        page, collectors, api_client, uniq):
    """TSV clipboard: converted at the caret AND the outbound prompt holds |---."""
    pid = _seed_project(api_client, uniq, "PASTETSV")
    try:
        _open_chat(page, pid)
        _paste(page, plain=TSV_CLIPBOARD)
        inp = page.locator('[data-test="chat-dock-input"]')
        # Golden shape (chatPasteEnhance.renderGfm): "| a | b |" header,
        # "| --- | --- |" separator, one data row per clipboard row.
        expect(inp).to_have_value(
            "| 姓名 | 分数 |\n| --- | --- |\n| 阿明 | 95 |\n| 阿红 | 80 |", timeout=5000)
        body = _send_and_capture_stream(page)
        assert "| --- | --- |" in body.get("prompt", ""), \
            f"outbound prompt must carry the GFM separator row: {body.get('prompt')!r}"
        expect(page.locator('[data-test="chat-dock-stop"]')).to_have_count(0, timeout=180000)
        assert_no_errors(collectors, "excel TSV paste converts to GFM on the wire")
    finally:
        _purge_project(api_client, pid)


def test_pasted_html_tables_convert_in_document_order(page, collectors, api_client, uniq):
    """HTML clipboard with two tables: both convert, first table stays first."""
    pid = _seed_project(api_client, uniq, "PASTEHTML")
    try:
        _open_chat(page, pid)
        _paste(page, plain="环境\t地址\n\t", html=HTML_TWO_TABLES)
        inp = page.locator('[data-test="chat-dock-input"]')
        text = inp.input_value()
        # Two full-line GFM separator rows = both tables converted.
        seps = [ln for ln in text.split("\n") if re.fullmatch(r"\|( --- \|)+", ln)]
        assert len(seps) == 2, f"both tables must convert: {text!r}"
        assert text.index("| 环境 | 地址 |") < text.index("| 端口 |"), \
            f"document order must be preserved: {text!r}"
        assert "| 192.0.2.1 |" in text and "| 8081 |" in text
        assert "<table" not in text and "前置说明" in text
        assert_no_errors(collectors, "html tables convert in document order")
    finally:
        _purge_project(api_client, pid)


def test_multiline_paste_never_sends_and_one_enter_sends_once(
        page, collectors, api_client, uniq):
    """R33 orthogonality: the paste listener never fires a send by itself."""
    pid = _seed_project(api_client, uniq, "PASTEKEY")
    try:
        _open_chat(page, pid)
        sent_before = page.locator('[data-test="chat-msg"][data-role="user"]').count()
        _paste(page, plain=TSV_CLIPBOARD)
        inp = page.locator('[data-test="chat-dock-input"]')
        expect(inp).to_have_value(re.compile(r"^\| 姓名 \| 分数 \|\n\| --- \| --- \|"), timeout=5000)
        # Multi-line content sitting in the composer changes nothing on the
        # transcript (no auto-send, no swallowed text).
        expect(page.locator('[data-test="chat-msg"][data-role="user"]')).to_have_count(
            sent_before, timeout=2000)
        body = _send_and_capture_stream(page)
        assert "| --- | --- |" in body.get("prompt", ""), "one Enter sent exactly the composed table"
        expect(page.locator('[data-test="chat-msg"][data-role="user"]')).to_have_count(
            sent_before + 1, timeout=MOUNT_BUDGET_MS)
        expect(page.locator('[data-test="chat-dock-stop"]')).to_have_count(0, timeout=180000)
        assert_no_errors(collectors, "multiline paste + Enter semantics stay orthogonal")
    finally:
        _purge_project(api_client, pid)
