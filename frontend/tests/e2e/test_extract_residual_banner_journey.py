

import re

import pytest
from conftest import MOUNT_BUDGET_MS, assert_no_errors
from issues_monitor import assert_no_browser_issues
from playwright.sync_api import expect
from test_f2_extraction import doc_page, open_extract_dialog, sql, wait_extraction_ready

# Dynamic anchors: the shipped ids (document 9085 / project 201037 / chunk
# 148477) drifted out of every live slot after reruns rotated the ledger, so
# the journey now derives its doc/project/chunk triple from THIS slot's live
# ledger instead of pinning factory literals. An empty derivation is an
# honest refusal with the recovery path spelled out -- never a silent pass.
RESIDUAL_NOTE_WORDING = "残账章节"  # no-cjk-keep: product ledger wording, test content
NO_ENTRY_WORDING = "未提取任何条目"  # no-cjk-keep: product ledger wording, test content
RERUN_WORDING = "复跑一轮仍无条目"  # no-cjk-keep: product rerun evidence wording

_LEDGER_DERIVE_SQL = (
    "SELECT d.id, d.project_id, (regexp_match(s->>'title','块#([0-9]+)'))[1], "  # no-cjk-keep: chunk-title pattern is product wording
    "       d.name, c.seq, char_length(c.content) "
    "FROM tp_doc_extract_ledger l "
    "JOIN jsonb_array_elements(l.steps_json::jsonb) s ON TRUE "
    "JOIN tp_document d ON d.id = l.document_id "
    "JOIN tp_document_chunk c "
    "  ON c.id::text = (regexp_match(s->>'title','块#([0-9]+)'))[1] "  # no-cjk-keep: chunk-title pattern is product wording
    " AND c.document_id = d.id "
    "WHERE s->>'state' <> 'done' "
    "  AND (coalesce(s->>'note','') || coalesce(s->>'evidence','')) "
    f"      LIKE '%{RESIDUAL_NOTE_WORDING}%' "
    "  AND (coalesce(s->>'note','') || coalesce(s->>'evidence','')) "
    f"      LIKE '%{NO_ENTRY_WORDING}%' "
    "  AND l.id = (SELECT max(x.id) FROM tp_doc_extract_ledger x "
    "              WHERE x.document_id = l.document_id) "
    "ORDER BY l.id DESC, "
    "(regexp_match(s->>'title','块#([0-9]+)'))[1]::bigint ASC LIMIT 1")  # no-cjk-keep: chunk-title pattern is product wording


def _derive_anchor():
    """Latest ledger per document with a pending residual thin chunk.

    Returns (document_id, project_id, chunk_id, doc_row, seq, chars) or None
    when this slot's live database carries no residual corpus at all.
    """
    out = sql(_LEDGER_DERIVE_SQL)
    if not out.strip():
        return None
    # The document name is the only free-text column; a stray pipe inside it
    # must not shift the numeric tail, so re-join everything between.
    parts = out.splitlines()[0].split("|")
    doc_id, project_id, chunk_no = parts[0], parts[1], parts[2]
    seq, chars = parts[-2], parts[-1]
    doc_name = "|".join(parts[3:-2])
    return (int(doc_id), int(project_id), int(chunk_no), doc_name,
            int(seq), int(chars))


def _refusal_message(db):
    return (
        f"[residual-banner journey refused] live database '{db}' carries no "
        f"pending extraction ledger step whose note/evidence has the residual "
        f"chapter wording ({RESIDUAL_NOTE_WORDING} + {NO_ENTRY_WORDING}), so "
        f"there is no document/chunk triple to drive this journey. Recovery: "
        f"on this slot run the real producer first (frontend/tests/e2e/"
        f"test_document_batch_upload.py then test_f2_extraction.py -- upload "
        f"a doc set and extract until a thin chapter records the zero-entry "
        f"ledger), then rerun this spec. The baseline channel "
        f"'python3 tools/ensure_baseline.py --db {db} --repair' does not seed "
        f"this corpus yet; a refusal must stay visible as red, never green.")


def _pending_chunk_ids(doc_id):
    titles = sql(
        "SELECT s->>'title' FROM tp_doc_extract_ledger l, "
        "jsonb_array_elements(l.steps_json::jsonb) s "
        f"WHERE l.document_id={doc_id} AND s->>'state' <> 'done' "
        "AND l.id = (SELECT MAX(id) FROM tp_doc_extract_ledger "
        f"WHERE document_id={doc_id})")
    return {int(m.group(1)) for m in re.finditer(r"块#(\d+)", titles)}  # no-cjk-keep: chunk-title pattern is product wording


def _evidence_for_chunk(doc_id, chunk_id):
    return sql(
        "SELECT coalesce(s->>'evidence','') || coalesce(s->>'note','') "
        "FROM tp_doc_extract_ledger l, "
        "jsonb_array_elements(l.steps_json::jsonb) s "
        f"WHERE l.document_id={doc_id} AND s->>'title' = '块#{chunk_id}' "  # no-cjk-keep: chunk-title pattern is product wording
        "AND l.id = (SELECT MAX(id) FROM tp_doc_extract_ledger "
        f"WHERE document_id={doc_id})")


def test_residual_banner_three_elements_live_journey(page, collectors):
    """banner -> chip for the derived chunk -> reason card + neighbour context
    (walk is a real path) -> one-click directed supplement -> honest terminal
    state."""
    anchor = _derive_anchor()
    if anchor is None:
        pytest.fail(_refusal_message(sql("SELECT current_database()")))
    doc_id, project_id, chunk_id, doc_row, chunk_seq, chunk_chars = anchor

    # ── precondition: the derived triple still reads back consistently ──
    assert int(sql(f"SELECT project_id FROM tp_document WHERE id={doc_id}")) \
        == project_id, "derived anchor moved mid-run: ledger and document disagree"
    pending_before = _pending_chunk_ids(doc_id)
    assert chunk_id in pending_before, (
        f"derived pending set {sorted(pending_before)} no longer contains "
        f"{chunk_id}: a previous run rotated it -- re-derive is the journey's "
        "own job, never let it pass silently")

    # ── 1. open the preview through the derived project's row ──
    doc_page(page, project_id)
    page.locator('[data-test="doc-filter-keyword"]').fill(doc_row)
    page.locator('[data-test="doc-search-btn"]').click()
    dialog = open_extract_dialog(page, doc_row)

    # ── 2. banner: what happened + where the fix lives, chip carries the
    #        ledger's own reason on hover (element one of the three) ──
    banner = dialog.locator('[data-test="extract-gap-banner"]')
    expect(banner).to_be_visible(timeout=15000)
    expect(banner).to_contain_text("未产生需求点")  # no-cjk-keep: shipped banner wording under test
    expect(banner).to_contain_text("「补提此块」入口")  # no-cjk-keep: shipped banner wording under test
    chip = dialog.locator(f'[data-test="extract-gap-anchor-{chunk_id}"]')
    expect(chip).to_be_visible()
    assert RESIDUAL_NOTE_WORDING in (chip.get_attribute("title") or ""), \
        "chip hover lost the ledger's own reason sentence (R63 element one)"

    # ── 3. reason card: note verbatim + the size point (element two) ──
    chip.click()
    source = page.locator('[data-test="extract-source-dialog"]')
    expect(source).to_be_visible(timeout=MOUNT_BUDGET_MS)
    card = source.locator('[data-test="extract-source-reason-card"]')
    expect(card).to_be_visible()
    card_text = card.inner_text()
    assert RESIDUAL_NOTE_WORDING in card_text \
        and NO_ENTRY_WORDING in card_text, \
        f"reason card does not echo the ledger note verbatim: {card_text[:200]}"
    expected_size = f"本块正文仅 {chunk_chars} 字"  # no-cjk-keep: shipped thin-size wording under test
    assert expected_size in card_text, \
        (f"size point on the reason card must match this slot's chunk row "
         f"({chunk_chars} chars): {card_text[:200]}")
    expect(source.locator('[data-test="extract-source-position"]')) \
        .to_contain_text(f"第 {chunk_seq} 块")  # no-cjk-keep: shipped position wording under test
    expect(source.locator('[data-test="extract-source-position"]')) \
        .to_contain_text(f"本块正文 {chunk_chars} 字")  # no-cjk-keep: shipped position wording under test

    # ── 4. context area: the sliver is shown with its real neighbourhood,
    #       and walking to a neighbour is a path that WORKS (element three
    #       precondition: no dead links) ──
    context = source.locator('[data-test="extract-source-context"]')
    expect(context).to_be_visible(timeout=MOUNT_BUDGET_MS)
    # Shipped shape: the context area renders EXPANDED by default so the
    # neighbour rows are reachable without an extra click (R63 real path).
    # The old blind header click toggled an already-open panel closed -- the
    # rows stayed attached and "visible" during the closing animation, then
    # the neighbour button click hung on a hidden element. Assert the open
    # state instead of toggling it.
    expect(source.locator('.el-collapse-item__header').first) \
        .to_have_class(re.compile(r"is-active"))
    expect(source.locator('[data-test="extract-source-neighbor"]')
           .first).to_be_visible(timeout=MOUNT_BUDGET_MS)
    expect(source.locator('[data-test="extract-source-current-mark"]')) \
        .to_contain_text("本块")  # no-cjk-keep: shipped current-chunk mark under test
    position_before = source.locator(
        '[data-test="extract-source-position"]').inner_text()
    # A neighbour row near the scroll bottom can sit under the dialog
    # footer: land it in view before clicking (driver hygiene, no sleep --
    # nothing animates now that the panel is never toggled).
    nb_btn = source.locator('[data-test^="extract-source-neighbor-"]').first
    nb_btn.scroll_into_view_if_needed()
    nb_btn.click()
    position_after = source.locator(
        '[data-test="extract-source-position"]').inner_text()
    assert position_after != position_before, \
        "neighbour walk did not actually switch the viewed chunk (dead link)"
    assert source.locator('[data-test="extract-source-reason-card"]').count() == 0, \
        "an anchored (non-pending) row must not fake a residual reason card"

    # ── 5. one-click directed supplement on the derived chunk: reopen the
    #       chip, fire the round, watch the honest terminal state arrive ──
    source.locator('[data-test="extract-source-close-btn"]').click()
    chip.click()
    expect(card).to_be_visible(timeout=MOUNT_BUDGET_MS)
    source.locator('[data-test="extract-supplement-btn"]').click()
    expect(page.get_by_text("已发起定向补提").first).to_be_visible(timeout=15000)  # no-cjk-keep: shipped supplement ack wording under test
    expect(source).to_be_hidden(timeout=MOUNT_BUDGET_MS)
    # A directed supplement re-runs the full pipeline for the chunk's
    # group (observed live: >150s with two model calls still streaming
    # while the old budget expired), so this leg waits with a widened
    # budget instead of the fresh-extraction default.
    wait_extraction_ready(dialog, timeout_s=480)

    # ── 6. two explicit branches, both anchored on the ledger (not guessed) ──
    pending_after = _pending_chunk_ids(doc_id)
    if chunk_id not in pending_after:
        assert dialog.locator(
            f'[data-test="extract-gap-anchor-{chunk_id}"]').count() == 0, \
            "ledger says done but the chip still claims the gap (stale banner)"
        if not pending_after:
            expect(banner).to_be_hidden(timeout=15000)
    else:
        assert dialog.locator(
            f'[data-test="extract-gap-anchor-{chunk_id}"]').count() == 1, \
            "ledger still pending but the banner silently dropped the chip"
        assert RERUN_WORDING in _evidence_for_chunk(doc_id, chunk_id), (
            "kept-pending branch must append the honest rerun evidence, got: "
            f"{_evidence_for_chunk(doc_id, chunk_id)[:200]}")

    # ── 7. reload persistence: the banner re-reads from the server, no local
    #       cache may contradict the ledger ──
    page.locator('[data-test="extract-close-btn"]').click()
    doc_page(page, project_id)
    page.locator('[data-test="doc-filter-keyword"]').fill(doc_row)
    page.locator('[data-test="doc-search-btn"]').click()
    dialog2 = open_extract_dialog(page, doc_row)
    pending_reload = _pending_chunk_ids(doc_id)
    assert pending_reload == pending_after, \
        "ledger drifted between the two reads (replay semantics broken)"
    if chunk_id in pending_reload:
        expect(dialog2.locator(
            f'[data-test="extract-gap-anchor-{chunk_id}"]')).to_be_visible()
    else:
        assert dialog2.locator(
            f'[data-test="extract-gap-anchor-{chunk_id}"]').count() == 0

    assert_no_errors(collectors, "residual banner three-elements live journey")
    assert_no_browser_issues(collectors["browser_issues"],
                             "residual banner three-elements live journey")
