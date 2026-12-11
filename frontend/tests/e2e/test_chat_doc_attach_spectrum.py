"""Chat composer document attachment spectrum (live journey).

Feeds REAL .docx fixtures through the shared composer pick door and asserts
the user-visible faces the detour ruling promised: the strip with its routed
upload chips, the persistent default-behaviour sentence, and the oversized
detour card whose one-click link verifiably lands on the extraction page
(R63: a path the error state points at must be walkable).
"""
import re
import zipfile

import pytest
from conftest import (
    click_after_mount,
    MOUNT_BUDGET_MS,
    BASE_URL,
    assert_no_errors,
    inject_token,
    purge_project,
    seed_project,
)
from chat_spectrum_support import DOCK
from playwright.sync_api import expect

pytestmark = [pytest.mark.timeout(300)]

DOC_INPUT = '[data-test="chat-image-input"]'
STRIP = '[data-test="chat-doc-strip"]'
QUEUE_HINT = '[data-test="chat-doc-queue-hint"]'
DEFAULT_HINT = '[data-test="chat-doc-default-hint"]'
DETOUR_LINK = '[data-test="chat-doc-detour-link"]'
DETOUR_HINT = '[data-test="chat-doc-detour-hint"]'
ITEM_READY = '[data-test="chat-doc-item-ready"]'
UPLOAD_PATH = "/api/v1/ai/chat/docs"


def _docx_bytes(paragraphs):
    """Build a minimal but real OOXML package (POI parses it like any Word file).

    The oversized verdict in ChatDocServiceImpl counts extracted text chars,
    so paragraph text is what the fixture must control — not raw zip bytes.
    """
    body = "".join(
        f'<w:p><w:r><w:t xml:space="preserve">{p}</w:t></w:r></w:p>' for p in paragraphs
    )
    document = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
        '<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">'
        f"<w:body>{body}</w:body></w:document>"
    )
    import io

    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w", zipfile.ZIP_DEFLATED) as z:
        z.writestr(
            "[Content_Types].xml",
            '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
            '<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">'
            '<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>'
            '<Default Extension="xml" ContentType="application/xml"/>'
            '<Override PartName="/word/document.xml" '
            'ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>'
            "</Types>",
        )
        z.writestr(
            "_rels/.rels",
            '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
            '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">'
            '<Relationship Id="rId1" '
            'Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" '
            'Target="word/document.xml"/></Relationships>',
        )
        z.writestr("word/document.xml", document)
    return buf.getvalue()


def _write_docx(path, paragraphs):
    path.write_bytes(_docx_bytes(paragraphs))
    return str(path)


def _open_dock_on_project(page, pid):
    inject_token(page)
    page.goto(f"{BASE_URL}/#/cases?projectId={pid}", wait_until="domcontentloaded")
    expect(page.locator('[data-test="ai-chat-fab"]')).to_be_visible(timeout=15000)
    click_after_mount(page.locator('[data-test="ai-chat-fab"]'))
    expect(page.locator(DOCK)).to_be_visible(timeout=MOUNT_BUDGET_MS)


def _attach(page, docx_path):
    """Pick the file and wait for the server routed-upload verdict on the wire."""
    with page.expect_response(
        lambda r: UPLOAD_PATH in r.url and r.request.method == "POST",
        timeout=60000,
    ) as resp_info:
        page.locator(DOC_INPUT).set_input_files(docx_path)
    return resp_info.value


def test_chat_doc_strip_ready_default_hint(page, collectors, api_client, uniq, tmp_path):
    """A normal docx rides the strip to ready and the default-behaviour
    sentence sits there persistently (no opt-in dance, W6 plain text)."""
    pid = seed_project(api_client, uniq, "CHATDOC")
    try:
        _open_dock_on_project(page, pid)
        docx = _write_docx(tmp_path / "spec-notes.docx", ["需求点甲：登录页支持扫码。", "需求点乙：导出按钮位于筛选带尾槽。"])

        # while the upload is in flight the chip speaks its state (R62 face)
        page.locator(DOC_INPUT).set_input_files(docx)
        expect(page.locator(STRIP)).to_be_visible(timeout=5000)

        # second pick would double-send; instead assert the first journey cleanly
        # by waiting for the server-confirmed ready chip.
        expect(page.locator(ITEM_READY)).to_have_count(1, timeout=60000)

        # persistent default sentence + queue hint are on screen once ready
        expect(page.locator(DEFAULT_HINT)).to_be_visible()
        expect(page.locator(QUEUE_HINT)).to_be_visible()

        # the oversized detour face is absent for an in-bound document: hard
        # count assertion (absence is the contract, not a conditional skip)
        expect(page.locator(DETOUR_LINK)).to_have_count(0)
        expect(page.locator(DETOUR_HINT)).to_have_count(0)

        assert_no_errors(collectors, "chat doc strip ready")
    finally:
        purge_project(api_client, pid)


def test_chat_doc_oversized_detour_card_walkable(page, collectors, api_client, uniq, tmp_path):
    """A docx above the inline bound gets the warning chip, the detour hint
    and a one-click link; clicking it must actually land on /#/extraction."""
    pid = seed_project(api_client, uniq, "CHATDOCBIG")
    try:
        _open_dock_on_project(page, pid)
        # extracted text must clear the seeded ai.chat.doc-attachment.inline-max-chars
        # bound (8000): 38 paragraphs x (2 + 20*16) = ~12.2k chars, the previous
        # x6 shape measured only 4902 on the server (fixture arithmetic error)
        big = ["段落" + ("填充正文内容用于超过内联上限八千字判定线。" * 16) for _ in range(38)]
        docx = _write_docx(tmp_path / "bulk-requirement.docx", big)

        resp = _attach(page, docx)
        assert resp.status == 200, f"upload door answered {resp.status}"
        body = resp.json()
        # unwrap the standard Response envelope when present
        payload = body.get("data", body)
        assert payload["oversized"] is True, f"server oversized verdict: {payload}"

        expect(page.locator(ITEM_READY)).to_have_count(1, timeout=60000)
        expect(page.locator(DETOUR_HINT)).to_be_visible()
        expect(page.locator(DETOUR_LINK)).to_be_visible()
        expect(page.locator(DEFAULT_HINT)).to_be_visible()

        # Geometry contract for the recurring spacing claims in the visual
        # scoring feed: the notes rows ride the theme rhythm token and the
        # detour button shares the hint sentence's line. Measured from the
        # live DOM so the verdict never depends on pixel eyeballing again.
        rows_gap = page.evaluate(
            "() => { const el = document.querySelector('.chat-doc-strip-notes');"
            " return el ? getComputedStyle(el).rowGap : 'element-missing'; }")
        assert rows_gap == "12px", f"notes row gap {rows_gap}, expected the 12px token"
        default_box = page.locator(DEFAULT_HINT).bounding_box()
        detour_box = page.locator(DETOUR_HINT).bounding_box()
        link_box = page.locator(DETOUR_LINK).bounding_box()
        assert detour_box["y"] - (default_box["y"] + default_box["height"]) >= 11, (
            f"gap between the default sentence and the detour line "
            f"{detour_box['y'] - (default_box['y'] + default_box['height'])}px")
        # Same-line semantics measured as vertical band intersection: an
        # inline link button (24px) rides the text line (16px) so it pokes
        # a few px above the text band while staying on its line; a detached
        # row below leaves zero overlap (pre-fix 724.2 vs band end 722.2).
        overlap = min(detour_box["y"] + detour_box["height"],
                      link_box["y"] + link_box["height"]) - max(detour_box["y"], link_box["y"])
        assert overlap > 0, (
            "the detour button must ride the hint sentence's line, not sit as "
            "a detached row below it")

        # the pointed path must be walkable right now (R63 fake-path = defect);
        # the segment query param rides the target route by the project-context
        # header rule, so match the route plus an optional projectId
        page.locator(DETOUR_LINK).click()
        expect(page).to_have_url(re.compile(rf"^{re.escape(BASE_URL)}/#/extraction(\?projectId=\d+)?$"), timeout=15000)

        assert_no_errors(collectors, "chat doc oversized detour")
    finally:
        purge_project(api_client, pid)
