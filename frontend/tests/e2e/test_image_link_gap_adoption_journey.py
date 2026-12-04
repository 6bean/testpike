"""Picture-text gap adoption journey (picture/summary gap list, first browser run).

The comparison window answers "what does the picture say that the summary never
wrote" with a deterministic word list read off the archived OCR text. This
journey drives the whole loop on the real stack of this chain's slot: the
picture confirmation queue opens through its deep link, the comparison window
lists the one word the summary never wrote, a click folds that word into the
reviewer supplement box, saving it persists the text on the picture asset, and
reopening the same window shows the supplement carrying the word while the gap
list is gone because the word now stands in the summary basis.

Fixture shape: the document is a real upload through the single-source channel;
the picture row, its archived OCR text and the pending match row are booked by
SQL, because the gap list is a pure comparison of two archived columns and the
retrieval/vision legs are not assertion inputs here (same posture as the
sibling queue spectrum).
"""

import time

from playwright.sync_api import expect

from conftest import (ADMIN_PASSWORD, ADMIN_USERNAME, BASE_URL,
                      assert_no_errors, inject_user_token, sql_query)
from test_document_parse_visibility import _mk_project, _upload_image
from test_t359b_mock_docs import _land_twice

# Picture text as the OCR leg would have archived it: five short labels.
OCR_TEXT = "登录页 账号 密码 验证码 提交"  # no-cjk-keep: seeded picture text under test
SUMMARY = "页面：登录页；字段：账号、密码；操作：提交"  # no-cjk-keep: seeded summary under test
GAP_WORD = "验证码"  # no-cjk-keep: the missing word the list must surface
COVERED_WORD = "登录页"  # no-cjk-keep: a word the summary already wrote


def _seed_gap_row(doc_id: int) -> None:
    """Book one chapter, one picture with archived OCR text, and one pending
    match row, so the comparison window has exactly one gap word to offer."""
    sql_query(
        "INSERT INTO tp_document_chunk (document_id, seq, chapter, content, token_est)"
        " VALUES (%d, 1, '第1章 登录页', 'login page fields submit', 20)" % doc_id)
    sql_query(
        "INSERT INTO tp_document_image (document_id, file_name, media_type, sha256,"
        " byte_size, page_no, para_index, transcribe_status, transcript_summary,"
        " ocr_text, ocr_engine, ocr_at, ocr_status)"
        " VALUES (%d, 'login-page-01.png', 'image/png', md5('gapa') || md5('gapb'),"
        " 2048, 1, 1, 'done', '%s', '%s', 'native-ocr-worker', now(), 1)"
        % (doc_id, SUMMARY, OCR_TEXT))
    # The picture points at the document's real stored object so the signed
    # read the comparison window performs has real bytes behind it.
    sql_query(
        "UPDATE tp_document_image db"
        " SET storage_key = (SELECT storage_key FROM tp_document d WHERE d.id = %d)"
        " WHERE db.document_id = %d" % (doc_id, doc_id))
    sql_query(
        "INSERT INTO tp_document_image_link (image_id, chunk_id, document_id,"
        " channel, confidence, status)"
        " SELECT i.id, c.id, i.document_id, 'semantic', 0.91, 'pending_confirm'"
        " FROM tp_document_image i"
        " JOIN tp_document_chunk c ON c.document_id = i.document_id"
        " WHERE i.document_id = %d" % doc_id)


def _prepare_doc(api_client, uniq):
    pid = _mk_project(api_client, uniq)
    doc_id = int(_upload_image(api_client, pid, f"imggap-{uniq}"))
    time.sleep(2)  # let the upload's async legs settle before booking fixture rows
    _seed_gap_row(doc_id)
    return pid, doc_id


def test_image_link_gap_adoption_journey(page, collectors, api_client, uniq):
    """Queue -> comparison window -> one-click word adoption -> save -> reopen
    shows the word in the supplement and the gap list cleared."""
    pid, doc_id = _prepare_doc(api_client, uniq)

    inject_user_token(page, ADMIN_USERNAME, ADMIN_PASSWORD)
    _land_twice(
        page,
        f"{BASE_URL}/#/extraction?projectId={pid}&imgQueue={doc_id}",
        lambda timeout: expect(page.locator('[data-test="doc-list-page"]'))
        .to_be_visible(timeout=timeout),
    )

    dialog = page.locator('[data-test="img-queue-dialog"]')
    expect(dialog).to_be_visible(timeout=20000)
    rows = page.locator('[data-test="img-queue-table"] .el-table__row')
    expect(rows).to_have_count(1)
    expect(rows.first).to_contain_text("login-page-01.png")

    # The chapter cell opens the comparison window; the gap list rides the
    # archived-text door read on open, so the assertion below waits for it.
    rows.first.locator('[data-test="img-queue-chapter-link"]').click()
    compare = page.locator('[data-test="img-compare-dialog"]')
    expect(compare).to_be_visible()
    expect(compare.locator('[data-test="img-compare-summary-text"]')).to_contain_text(
        COVERED_WORD)

    gap = compare.locator('[data-test="img-compare-gap"]')
    expect(gap).to_be_visible(timeout=15000)
    expect(compare.locator('[data-test="img-compare-gap-title"]')).to_contain_text(
        "1 处")  # no-cjk-keep: screen copy under assertion
    expect(compare.locator(".compare-hint")).to_contain_text(
        "OCR")  # no-cjk-keep: screen copy under assertion
    chips = compare.locator('[data-test="img-compare-gap-word"]')
    expect(chips).to_have_count(1)
    expect(chips.first).to_have_text(GAP_WORD)
    assert COVERED_WORD not in chips.all_inner_texts(), "words the summary wrote must not be listed"

    # One click folds the word into the reviewer supplement: the editor opens
    # by itself, the word lands on its own line and the caret sits in the box.
    chips.first.click()
    box = compare.locator('[data-test="img-compare-supplement-input"]')
    expect(box).to_be_visible()
    expect(box).to_have_value(GAP_WORD)
    focused = page.evaluate(
        "() => document.activeElement && document.activeElement.closest('[data-test=\"img-compare-supplement-input\"]') !== null")
    assert focused, "adopting a word must put the caret in the supplement box"

    # A second click on the same word must not duplicate the line.
    chips.first.click()
    expect(box).to_have_value(GAP_WORD)

    compare.locator('[data-test="img-compare-supplement-save"]').click()
    expect(page.locator(".el-message").filter(
        has_text="补充已保存").first).to_be_visible()  # no-cjk-keep: screen toast under assertion
    expect(compare.locator('[data-test="img-compare-supplement-text"]')).to_contain_text(
        GAP_WORD)
    compare.locator('[data-test="img-compare-close-btn"]').click()
    expect(compare).to_be_hidden()
    # The saved supplement rides the picture asset, so the queue row marks it.
    expect(rows.first.locator('[data-test="img-queue-supplement-mark"]')).to_be_visible()

    # Reopen the same row: the supplement is echoed back, and the gap list is
    # gone because the word now stands in the summary basis the list compares
    # against (model card plus human supplement).
    rows.first.locator('[data-test="img-queue-chapter-link"]').click()
    expect(compare).to_be_visible()
    expect(compare.locator('[data-test="img-compare-supplement-text"]')).to_contain_text(
        GAP_WORD)
    expect(compare.locator('[data-test="img-compare-gap"]')).to_have_count(0)
    expect(compare.locator('[data-test="img-compare-gap-word"]')).to_have_count(0)
    compare.locator('[data-test="img-compare-close-btn"]').click()
    expect(compare).to_be_hidden()

    assert_no_errors(collectors, "image-link-gap-adoption-journey")
