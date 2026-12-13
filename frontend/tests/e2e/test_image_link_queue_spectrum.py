"""Picture-text confirmation queue spectrum (T743c-m2b-2, first browser run).

One journey over the real stack on this chain's slot: a document carrying 40
semantic match candidates opens through the deep link (?imgQueue=<docId>,
the R67 revisit door), the ledger page clamps to 20 rows per page at the
worst-case scale, the highest-confidence row shows the honest
summary-missing fallback, and the two one-click doors (confirm / reject) answer
through the admin bridge while the pending page re-reads itself silently.
A same-moment double click must fire exactly one request (R22 F5 posture),
answered rows must leave the pending page with no manual refresh, the
status tabs must show the ledger's other sides, and closing must drop the
deep-link query (R22 page-state URL rule).

Fixture shape: the document itself is a real upload (single-source channel,
helpers imported from the sibling journey, R40); only the matching ledger
rows are seeded via SQL, because booking 40 semantic candidates needs the
retrieval leg which is the next package's live subject, not this page's.
"""

import re
import time

from playwright.sync_api import expect

from conftest import (MOUNT_BUDGET_MS, ADMIN_PASSWORD, ADMIN_USERNAME, BASE_URL,
                      assert_no_errors, inject_user_token, sql_query,
                      whitelist_expected_reject)
from test_document_parse_visibility import _mk_project, _upload_image
from test_t359b_mock_docs import _land_twice


def open_img_queue_dialog(page, pid, doc_id):
    """Land the extraction page twice and return the visible queue dialog.

    The first hop right after the auth boot reload can be swallowed by the
    in-flight navigation, so _land_twice measures the landing twice (R40
    single source). The queue door lives on the extraction page and the
    canonical route is used directly (the legacy /documents alias only
    redirects here and is covered by the router's own redirect contract).
    """
    _land_twice(
        page,
        f"{BASE_URL}/#/extraction?projectId={pid}&imgQueue={doc_id}",
        lambda timeout: expect(page.locator('[data-test="doc-list-page"]'))
        .to_be_visible(timeout=timeout),
    )
    dialog = page.locator('[data-test="img-queue-dialog"]')
    expect(dialog).to_be_visible(timeout=MOUNT_BUDGET_MS)
    return dialog

_PENDING = 40


def _seed_ledger(doc_id: int) -> None:
    """Book the worst-case shape: 40 pending semantic rows (confidence
    0.317..0.98 by page_no), 2 anchor rows already linked, 1 rejected row.
    One summary stays NULL so the fallback copy is on the first page."""
    sql_query(
        "INSERT INTO tp_document_chunk (document_id, seq, chapter, content, token_est)"
        " SELECT %d, 100 + s, '第' || s || '章 界面设计',"
        " 'prototype chapter ' || s || ' fields submit', 30"
        " FROM generate_series(1, 5) AS s" % doc_id)
    sql_query(
        "INSERT INTO tp_document_image (document_id, file_name, media_type, sha256,"
        " byte_size, page_no, para_index, transcribe_status, transcript_summary)"
        " SELECT %d, 'proto-page-' || lpad(i::text, 2, '0') || '.png', 'image/png',"
        " md5('imgqa' || i) || md5('imgqb' || i), 1024 + i, i, i, 'done',"
        " CASE WHEN i = %d THEN NULL ELSE"
        " '页面名：原型页 ' || i || '；导航：顶部菜单；字段：账号/密码；操作：提交；校验：必填提示' END"
        " FROM generate_series(1, %d) AS i" % (doc_id, _PENDING, _PENDING + 3))
    # Every seeded asset points at the uploaded document's real stored object,
    # so the original-picture door (queue name click and the comparison window
    # both sign a read) can be exercised end to end with real bytes.
    sql_query(
        "UPDATE tp_document_image"
        " SET storage_key = (SELECT storage_key FROM tp_document WHERE id = %d)"
        " WHERE document_id = %d" % (doc_id, doc_id))
    # The OCR text layer archives together with the summary run. Page 39
    # carries a real archive (engine + characters read off the picture) while
    # page 40 is left unarchived, so both the filled tab and the honest
    # missing state are exercised on one journey. The archive also names one
    # label the summary never wrote, so the gap list has a word to offer.
    sql_query(
        "UPDATE tp_document_image"
        " SET ocr_text = 'prototype page 39 top nav / account / password / submit / required hint 首页',"
        " ocr_engine = 'native-ocr-worker', ocr_at = now(), ocr_status = 1"
        " WHERE document_id = %d AND page_no = 39" % doc_id)
    # Vision ledger rows for the drawer step, booked in both real shapes: the
    # document-level transcription run and the picture-level summary run the
    # drawer must surface through the document door (the transcription legs
    # belong to the ai-service pipeline's own spectra, not this page's).
    sql_query(
        "INSERT INTO tp_vision_run (feature, target_type, target_id, input_digest,"
        " prompt_version, model, status, prompt_tokens, completion_tokens,"
        " duration_ms, finished_at)"
        " SELECT 'prototype-summary', 'document-image',"
        " 'asset-' || i.id::text, 'digestq1', 'v3', 'vision-model-a',"
        " 'succeeded', 1200, 300, 4200, now()"
        " FROM tp_document_image i WHERE i.document_id = %d AND i.page_no = 39" % doc_id)
    sql_query(
        "INSERT INTO tp_vision_run (feature, target_type, target_id, input_digest,"
        " prompt_version, model, status, prompt_tokens, completion_tokens,"
        " duration_ms, finished_at)"
        " VALUES ('verbatim-transcript', 'document-image', '%d',"
        " 'digestq2', 'v3', 'vision-model-a',"
        " 'succeeded', 2400, 640, 9800, now())" % doc_id)
    # Semantic pending candidates: confidence rises with page_no so the top
    # row of page one is deterministically proto-page-40 (0.98 -> 98%).
    sql_query(
        "INSERT INTO tp_document_image_link (image_id, chunk_id, document_id,"
        " channel, confidence, status)"
        " SELECT i.id, c.id, i.document_id, 'semantic',"
        " 0.30 + i.page_no * 0.017, 'pending_confirm'"
        " FROM tp_document_image i"
        " JOIN tp_document_chunk c ON c.document_id = i.document_id"
        " AND c.seq = 100 + (i.page_no %% 5) + 1"
        " WHERE i.document_id = %d AND i.page_no <= %d" % (doc_id, _PENDING))
    # Anchor channel rows are already in effect; one pair sits rejected.
    sql_query(
        "INSERT INTO tp_document_image_link (image_id, chunk_id, document_id,"
        " channel, confidence, status)"
        " SELECT i.id, c.id, i.document_id,"
        " CASE WHEN i.page_no = 43 THEN 'semantic' ELSE 'anchor' END,"
        " CASE WHEN i.page_no = 43 THEN 0.50 ELSE 1.0 END,"
        " CASE WHEN i.page_no = 43 THEN 'rejected' ELSE 'linked' END"
        " FROM tp_document_image i"
        " JOIN tp_document_chunk c ON c.document_id = i.document_id"
        " AND c.seq = 100 + (i.page_no %% 5) + 1"
        " WHERE i.document_id = %d AND i.page_no > %d" % (doc_id, _PENDING))


def _prepare_doc(api_client, uniq):
    pid = _mk_project(api_client, uniq)
    # _upload_image returns the row id (single-source sibling helper). The
    # journey stays off the ai-service critical path on purpose: the queue
    # answers the matching ledger, which the fixture books directly, so the
    # transcription leg settling is not an assertion input here.
    doc_id = int(_upload_image(api_client, pid, f"imgq-{uniq}"))
    time.sleep(2)  # let the upload's async legs settle before booking fixture rows
    _seed_ledger(doc_id)
    return pid, doc_id


def _image_marker(doc_id: int, page_no: int):
    """(image id, transcription token, updated_at stamp) for one picture."""
    out = sql_query(
        "SELECT id || '|' || coalesce(transcribe_token, '-') || '|' ||"
        " coalesce(to_char(updated_at, 'YYYYMMDDHH24MISSUS'), '-')"
        " FROM tp_document_image WHERE document_id = %d AND page_no = %d"
        % (doc_id, page_no))
    image_id, token, stamp = out.split("|")
    return int(image_id), token, stamp


def _rows(page):
    return page.locator('[data-test="img-queue-table"] .el-table__row')


def _total_text(page):
    return page.locator('[data-test="img-queue-pagination"] .el-pagination__total')


def _switch_status(page, label: str) -> None:
    page.locator('[data-test="img-queue-status-filter"] label', has_text=label).first.click()
    expect(_rows(page).first).to_be_visible()


def test_image_link_queue_journey(page, collectors, api_client, uniq):
    """Deep link -> worst-scale paging -> double-click guard -> one-click
    confirm/reject with silent re-read -> other-status tabs -> close drops
    the query. All HTTP goes through the real admin bridge."""
    pid, doc_id = _prepare_doc(api_client, uniq)

    confirm_calls = []

    def _record(request):
        if request.method == "POST" and "/image-links/" in request.url and \
                request.url.endswith("/confirm"):
            confirm_calls.append(request.url)

    page.on("request", _record)

    inject_user_token(page, ADMIN_USERNAME, ADMIN_PASSWORD)
    dialog = open_img_queue_dialog(page, pid, doc_id)
    expect(dialog).to_contain_text("图文匹配确认队列")
    box = dialog.bounding_box()
    assert box and abs(box["width"] - 1080) <= 2, f"dialog rides the lg dialog tier (1080), got {box}"

    # Worst-case scale: 40 pending -> the ledger clamps page one to 20 rows.
    expect(_rows(page)).to_have_count(20)
    expect(_total_text(page)).to_contain_text("40")

    # Top row = highest confidence, summary-missing fallback rendered honestly.
    first = _rows(page).first
    expect(first).to_contain_text("proto-page-40.png")
    expect(first.locator('[data-test="img-queue-summary"]')).to_contain_text(
        "图示摘要尚未生成")
    expect(first.locator('[data-test="img-queue-confidence"]')).to_have_text("98%")
    expect(first.locator('[data-test="img-queue-channel"]')).to_have_text("内容相似匹配")

    # Original picture: the picture name opens the stored bytes, so the
    # reviewer judges the picture itself instead of the summary text. The
    # viewer must show a really loaded image (natural width > 0), and closing
    # it returns straight to the queue.
    first.locator('[data-test="img-queue-picture-link"]').click()
    viewer = page.locator(".el-image-viewer__wrapper")
    expect(viewer).to_be_visible()
    page.wait_for_function(
        "() => { const i = document.querySelector('.el-image-viewer__img');"
        " return i && i.complete && i.naturalWidth > 0; }", timeout=15000)
    page.keyboard.press("Escape")
    expect(viewer).to_be_hidden()
    expect(dialog).to_be_visible()

    # Comparison window: the chapter cell opens ONE window with picture, source
    # chapter and summary side by side (row two carries a real summary), so the
    # reviewer compares instead of remembering. The verdict buttons live inside.
    second = _rows(page).nth(1)
    expect(second).to_contain_text("proto-page-39.png")
    second.locator('[data-test="img-queue-chapter-link"]').click()
    compare = page.locator('[data-test="img-compare-dialog"]')
    expect(compare).to_be_visible()
    # The dialog opens with a short zoom/fade; geometry read mid-animation is
    # scaled and offset, so settle one beat before measuring.
    page.wait_for_timeout(450)
    panes = {name: compare.locator(f'[data-test="{name}"]').bounding_box()
             for name in ('img-compare-pane-image', 'img-compare-pane-doc', 'img-compare-pane-summary')}
    assert all(panes.values()), panes
    tops = [round(b["y"]) for b in panes.values()]
    assert max(tops) - min(tops) <= 2, f"the three panes must sit on one line: {panes}"
    assert all(b["width"] > 0 for b in panes.values()), f"no pane may collapse: {panes}"
    dialog_box = compare.bounding_box()
    assert dialog_box and dialog_box["width"] <= page.viewport_size["width"], dialog_box
    expect(compare.locator('[data-test="img-compare-doc-text"]')).to_contain_text("prototype chapter")
    expect(compare.locator('[data-test="img-compare-summary-text"]')).to_contain_text("原型页 39")  # no-cjk-keep: seeded business summary text is the assertion subject
    # The OCR tab reads the text layer archived for this picture through its
    # own door (the queue row only carries the archive state), and the copy
    # button hands the reviewer the characters to cross-check the summary
    # sentence by sentence.
    page.context.grant_permissions(["clipboard-read", "clipboard-write"])
    compare.locator('[data-test="img-compare-tab-ocr"]').click()
    expect(compare.locator('[data-test="img-compare-ocr-meta"]')).to_contain_text("native-ocr-worker")
    expect(compare.locator('[data-test="img-compare-ocr-text"]')).to_contain_text("prototype page 39")
    compare.locator('[data-test="img-compare-ocr-copy"]').click()
    expect(page.locator(".el-message").filter(has_text="OCR").first).to_be_visible()
    assert "prototype page 39" in page.evaluate("() => navigator.clipboard.readText()")
    expect(compare.locator('[data-test="img-compare-accept-btn"]')).to_be_visible()
    compare.locator('[data-test="img-compare-close-btn"]').click()
    expect(compare).to_be_hidden()

    # Reviewer supplement: the model card is structural and capped, so what it
    # lost is written here, saved, and rides the attach into generation. The
    # queue row then shows the "supplemented" mark.
    _rows(page).first.locator('[data-test="img-queue-chapter-link"]').click()
    expect(compare).to_be_visible()
    compare.locator('[data-test="img-compare-supplement-edit"]').click()
    compare.locator('[data-test="img-compare-supplement-input"]').fill(
        "step 3 button label: submit and close")  # no-cjk-keep: reviewer-written business text under test
    compare.locator('[data-test="img-compare-supplement-save"]').click()
    expect(page.locator(".el-message").filter(has_text="补充已保存").first).to_be_visible()  # no-cjk-keep: screen toast under assertion
    expect(compare.locator('[data-test="img-compare-supplement-text"]')).to_contain_text(
        "step 3 button label")
    compare.locator('[data-test="img-compare-close-btn"]').click()
    expect(compare).to_be_hidden()
    expect(_rows(page).first.locator('[data-test="img-queue-supplement-mark"]')).to_be_visible()

    # Gap words: the summary pane lists what the archived text layer says and
    # the summary omitted, computed on the server from the two stored texts. A
    # word is one click away from the supplement box; saving it keeps the word
    # in the stored supplement, and reopening proves both the text and the
    # shortened list (the adopted word is no longer missing).
    row39 = _rows(page).filter(has_text="proto-page-39.png").first
    row39.locator('[data-test="img-queue-chapter-link"]').click()
    expect(compare).to_be_visible()
    gap = compare.locator('[data-test="img-compare-gap"]')
    expect(gap).to_be_visible(timeout=15000)
    expect(gap.locator('[data-test="img-compare-gap-title"]')).to_contain_text(
        "图里有、摘要没写")  # no-cjk-keep: screen copy under assertion
    expect(gap).to_contain_text("account")
    expect(gap).to_contain_text("password")
    adopted = gap.locator('[data-test="img-compare-gap-word"]', has_text="首页").first  # no-cjk-keep: seeded picture label under test
    expect(adopted).to_be_visible()
    adopted.click()
    supplement_input = compare.locator('[data-test="img-compare-supplement-input"]')
    expect(supplement_input).to_be_visible()
    expect(supplement_input).to_have_value(
        "首页")  # no-cjk-keep: adopted picture label under assertion
    compare.locator('[data-test="img-compare-supplement-save"]').click()
    expect(page.locator(".el-message").filter(has_text="补充已保存").first).to_be_visible()  # no-cjk-keep: screen toast under assertion
    expect(compare.locator('[data-test="img-compare-supplement-text"]')).to_contain_text(
        "首页")  # no-cjk-keep: adopted picture label under assertion
    compare.locator('[data-test="img-compare-close-btn"]').click()
    expect(compare).to_be_hidden()

    # Reopen the same row: the stored supplement comes back and the adopted
    # word has left the gap list (it is written now).
    expect(row39.locator('[data-test="img-queue-supplement-mark"]')).to_be_visible(timeout=15000)
    row39.locator('[data-test="img-queue-chapter-link"]').click()
    expect(compare).to_be_visible()
    expect(compare.locator('[data-test="img-compare-gap"]')).to_be_visible(timeout=15000)
    expect(compare.locator('[data-test="img-compare-supplement-text"]')).to_contain_text(
        "首页")  # no-cjk-keep: adopted picture label under assertion
    expect(compare.locator('[data-test="img-compare-gap-word"]', has_text="首页")).to_have_count(0)  # no-cjk-keep: adopted picture label under assertion
    compare.locator('[data-test="img-compare-close-btn"]').click()
    expect(compare).to_be_hidden()

    # Row one has no summary yet: the summary pane says so honestly and offers
    # the one-click fill-in (re-parse) instead of a blank column.
    _rows(page).first.locator('[data-test="img-queue-chapter-link"]').click()
    expect(compare).to_be_visible()
    expect(compare.locator('[data-test="img-compare-summary-missing"]')).to_be_visible()
    expect(compare.locator('[data-test="img-compare-fill-btn"]')).to_be_visible()
    # Same picture, no archived OCR text: the tab answers with the named
    # switch and where to turn it on, plus the one-click re-parse door, and
    # sends no request that would only be refused.
    compare.locator('[data-test="img-compare-tab-ocr"]').click()
    missing = compare.locator('[data-test="img-compare-ocr-missing"]')
    expect(missing).to_be_visible()
    expect(missing).to_contain_text("ai.doc.image.ocr-archive")
    compare.locator('[data-test="img-compare-close-btn"]').click()
    expect(compare).to_be_hidden()

    # Page two rolls to the next 20 (proto-page-20 leads at 0.64).
    page.locator('[data-test="img-queue-pagination"] button.btn-next').click()
    expect(_rows(page).first).to_contain_text("proto-page-20.png")
    expect(_rows(page).first.locator('[data-test="img-queue-confidence"]')).to_have_text("64%")
    page.locator('[data-test="img-queue-pagination"] button.btn-prev').click()
    expect(_rows(page).first).to_contain_text("proto-page-40.png")

    # Double click at the same moment fires exactly one POST (busy guard).
    btn = page.locator('[data-test="img-queue-confirm-btn"]').first.element_handle()
    page.evaluate("el => { el.click(); el.click(); }", btn)
    msg = page.locator(".el-message")
    expect(msg.filter(has_text="已挂接到章节").first).to_be_visible()
    expect(msg.filter(has_text="proto-page-40.png").first).to_be_visible()
    page.wait_for_timeout(400)
    assert len(confirm_calls) == 1, f"double click must fire one door, got {len(confirm_calls)}"

    # Silent re-read: answered row leaves, total drops, no manual refresh.
    expect(_total_text(page)).to_contain_text("39")
    expect(_rows(page).first).to_contain_text("proto-page-39.png")

    page.locator('[data-test="img-queue-reject-btn"]').first.click()
    expect(page.locator(".el-message").filter(has_text="匹配候选已拒绝").first).to_be_visible()
    expect(_total_text(page)).to_contain_text("38")

    # Other sides of the ledger: rejected tab shows answered rows (no doors).
    _switch_status(page, "已拒绝")
    expect(_rows(page)).to_have_count(2)
    answered = page.locator('[data-test="img-queue-answered"]')
    expect(answered.first).to_have_text("已拒绝")
    assert page.locator('[data-test="img-queue-confirm-btn"]').count() == 0

    # Linked tab: two seeded anchor rows plus the confirmed row; the anchor
    # badge proves the channel column reads the ledger, not the tab.
    _switch_status(page, "已挂接")
    expect(_rows(page)).to_have_count(3)
    _switch_status(page, "待确认")
    expect(_rows(page).first).to_contain_text("proto-page-38.png")

    # Vision analysis ledger: the queue toolbar opens one drawer that answers
    # every booked vision run of this document's pictures (the revisit door of
    # R67 carried onto the ledger). The fixture books both real shapes — the
    # document-level transcription row and the picture-level summary row the
    # server must resolve through the document door — so the drawer lists them
    # honestly (face, status, start time) instead of faking an empty state;
    # the face filter narrows to one face and the empty line appears only when
    # that face booked nothing.
    # Its geometry stays constant (R81): a short body never grows a scrollbar
    # and nothing is bled sideways behind the drawer edge.
    page.locator('[data-test="img-queue-vision-ledger-btn"]').click()
    ledger = page.locator('[data-test="vision-ledger-drawer"]')
    expect(ledger).to_be_visible(timeout=15000)
    ledger_body = ledger.locator('[data-test="vision-ledger-body"]')
    expect(ledger_body).to_be_visible()
    expect(ledger.locator('[data-test="vision-ledger-table"]')).to_have_count(1)
    runs = ledger.locator(".el-table__body tr")
    expect(runs).to_have_count(2)
    first_run = runs.first
    expect(first_run.locator('[data-test="vision-ledger-face"]')).to_have_text(
        "逐字转录")  # no-cjk-keep: face label under assertion
    expect(first_run.locator('[data-test="vision-ledger-status"]')).to_have_text(re.compile(r"\S"))
    # The picture-level booking rides the same document door: the summary row
    # of page 39's picture must be listed even though the ledger books it as
    # 'asset-<imageId>' instead of the document id.
    expect(runs.nth(1).locator('[data-test="vision-ledger-face"]')).to_have_text(
        "原型图摘要")  # no-cjk-keep: face label under assertion
    ledger.locator('[data-test="vision-ledger-feature-filter"]').click()
    page.locator(".el-select-dropdown__item").filter(
        has_text="视觉定位").first.click()  # no-cjk-keep: face label under assertion
    expect(ledger.locator('[data-test="vision-ledger-empty"]')).to_be_visible(timeout=15000)
    expect(ledger.locator('[data-test="vision-ledger-table"]')).to_have_count(0)
    page.wait_for_timeout(300)  # the drawer slides in; geometry read mid-animation is scaled
    ledger_box = ledger.bounding_box()
    assert ledger_box and abs(ledger_box["width"] - 720) <= 2, \
        f"ledger rides the md drawer tier (720), got {ledger_box}"
    scroll_state = page.evaluate(
        """() => {
          const body = document.querySelector('[data-test="vision-ledger-body"]');
          const panel = body.closest('.el-drawer__body');
          const style = getComputedStyle(body);
          return {bodyScroll: body.scrollHeight, bodyClient: body.clientHeight,
                  panelScroll: panel.scrollHeight, panelClient: panel.clientHeight,
                  marginLeft: parseFloat(style.marginLeft) || 0,
                  marginRight: parseFloat(style.marginRight) || 0};
        }""")
    assert scroll_state["bodyScroll"] <= scroll_state["bodyClient"] + 1, \
        f"short ledger body must not scroll: {scroll_state}"
    assert scroll_state["panelScroll"] <= scroll_state["panelClient"] + 1, \
        f"short ledger panel must not scroll: {scroll_state}"
    assert scroll_state["marginLeft"] >= 0 and scroll_state["marginRight"] >= 0, \
        f"no sideways bleed inside the drawer: {scroll_state}"
    ledger.locator(".el-drawer__close-btn").click()
    expect(ledger).to_be_hidden()
    expect(dialog).to_be_visible()

    # Closing the dialog drops the deep-link query (page-state URL rule).
    page.keyboard.press("Escape")
    expect(dialog).to_be_hidden()
    page.wait_for_timeout(400)
    assert "imgQueue" not in page.url, f"deep-link query must clear on close: {page.url}"

    assert_no_errors(collectors, "image-link-queue-journey")


def test_single_picture_rerun_journey(page, collectors, api_client, uniq):
    """Rerun touches exactly one picture, and a picture already transcribing
    refuses the click by name.

    Three pictures share one document: page 38 is already in a transcription
    run (the honest in-flight state), page 40 has no summary yet, page 39 is a
    settled neighbour. The queue row door reruns page 40 only: the receipt
    names it, the row swaps its button for the in-progress tag, the neighbour
    keeps both its button and its summary, and the stored run token/updated_at
    move for that one picture alone. The comparison window owns the same door
    for the picture under review. A rerun on the in-flight picture is refused
    with the picture id and its state, and leaves the stored run untouched.
    """

    pid, doc_id = _prepare_doc(api_client, uniq)
    sql_query(
        "UPDATE tp_document_image SET transcribe_status = 'running', transcribe_token = 'run-38-busy'"
        " WHERE document_id = %d AND page_no = 38" % doc_id)
    busy_id, busy_token, busy_stamp = _image_marker(doc_id, 38)
    target_id, target_token, target_stamp = _image_marker(doc_id, 40)
    neighbour_id, neighbour_token, neighbour_stamp = _image_marker(doc_id, 39)
    assert target_token == "-" and neighbour_token == "-", "seeded pictures start without a run"

    inject_user_token(page, ADMIN_USERNAME, ADMIN_PASSWORD)
    dialog = open_img_queue_dialog(page, pid, doc_id)
    expect(_rows(page)).to_have_count(20)
    expect(_total_text(page)).to_contain_text("40")

    # A picture that already owns a run is refused by name and state; the
    # stored run keeps its token and timestamp (the click must not stack a
    # second run on the same picture).
    busy_row = _rows(page).filter(has_text="proto-page-38.png").first
    expect(busy_row).to_be_visible()
    busy_row.locator('[data-test="img-queue-rerun-btn"]').click()
    refusal = page.locator(".el-message").filter(has_text="在途").first  # no-cjk-keep: screen refusal copy under assertion
    expect(refusal).to_be_visible()
    expect(refusal).to_contain_text(str(busy_id))
    expect(refusal).to_contain_text("running")
    assert _image_marker(doc_id, 38) == (busy_id, busy_token, busy_stamp), \
        "a refused rerun must leave the in-flight picture's run untouched"

    # Queue row door: rerun the head picture only. The row swaps its button
    # for the in-progress tag, the receipt names the picture, and the settled
    # neighbour keeps its button and its summary text.
    target_row = _rows(page).first
    expect(target_row).to_contain_text("proto-page-40.png")
    target_row.locator('[data-test="img-queue-rerun-btn"]').click()
    receipt = page.locator(".el-message").filter(has_text="已提交重新提取").first  # no-cjk-keep: screen success copy under assertion
    expect(receipt).to_be_visible()
    expect(receipt).to_contain_text("proto-page-40.png")
    expect(target_row.locator('[data-test="img-queue-rerun-pending"]')).to_be_visible()
    assert page.locator('[data-test="img-queue-rerun-pending"]').count() == 1, \
        "only the clicked picture may enter the in-progress state"
    neighbour_row = _rows(page).filter(has_text="proto-page-39.png").first
    expect(neighbour_row.locator('[data-test="img-queue-rerun-btn"]')).to_be_visible()
    expect(neighbour_row.locator('[data-test="img-queue-summary"]')).to_contain_text(
        "原型页 39")  # no-cjk-keep: seeded business summary text is the assertion subject

    after_target = _image_marker(doc_id, 40)
    assert after_target[0] == target_id
    assert after_target[1] not in ("-", target_token), f"page 40 must carry a new run token: {after_target}"
    assert after_target[2] != target_stamp, "page 40's row time must move with the new run"
    assert _image_marker(doc_id, 39) == (neighbour_id, neighbour_token, neighbour_stamp), \
        "the neighbour picture's stored row must not move"

    # Comparison window door: the picture under review reruns from the window
    # itself; the window closes once the run is submitted and the stored row
    # moves for that picture.
    neighbour_row.locator('[data-test="img-queue-chapter-link"]').click()
    compare = page.locator('[data-test="img-compare-dialog"]')
    expect(compare).to_be_visible()
    compare.locator('[data-test="img-compare-rerun-btn"]').click()
    window_receipt = page.locator(".el-message").filter(has_text="proto-page-39.png").first  # no-cjk-keep: picture name under assertion
    expect(window_receipt).to_be_visible()
    expect(compare).to_be_hidden()
    after_neighbour = _image_marker(doc_id, 39)
    assert after_neighbour[1] not in ("-", neighbour_token), \
        f"the comparison window must start a run for its own picture: {after_neighbour}"
    assert _image_marker(doc_id, 40)[0] == target_id

    # The in-flight click earlier is the one refusal this journey drives on
    # purpose; the shared single-source exemption drops exactly that entry (a
    # missing conflict would make the count 0 and fail here instead of passing
    # quietly). Everything else still faces the zero-tolerance check.
    dropped = whitelist_expected_reject(collectors, "/retranscribe", status=409)
    assert dropped == 1, f"the deliberate in-flight refusal must be the one exempted 409, dropped={dropped}"
    assert_no_errors(collectors, "single-picture-rerun-journey")
