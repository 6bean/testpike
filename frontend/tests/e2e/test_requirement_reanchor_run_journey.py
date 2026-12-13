"""Batch reattachment progress window journey (R62/R67), real browser + real chain.

The batch relink now runs in the background server-side; this file pins the page
face end to end on the slot stack (no mocks):

S1  twenty lost anchors in a scratch project -> "Batch re-relink" answers at
    once and the progress window is on screen within the first-frame budget;
    the tail list keeps a constant height while rows stream in; the terminal
    frame shows; the window folds itself after the dwell while the list re-reads
    with no user touch; the history entry replays the same run and stays open.

Fixtures: the project is a scratch namespace; requirement rows and disposition
ledger rows are removed by id in the finally block (R37: factory tables are
never truncated).
"""

from conftest import (
    ADMIN_PASSWORD,
    ADMIN_USERNAME,
    BASE_URL,
    MOUNT_BUDGET_MS,
    assert_no_errors,
    click_after_mount,
    inject_user_token,
)
from issues_monitor import assert_no_browser_issues
from playwright.sync_api import expect
from test_f2_extraction import make_project, sql

_MISSING_DOC_BASE = 990000000


def _mk_requirement(api, pid, title):
    r = api.post(f"/projects/{pid}/requirements", json={"source": 3, "title": title})
    assert r.status_code == 200, f"requirement create failed: {r.status_code} {r.text[:300]}"
    body = r.json()
    assert body.get("code") == "0", f"requirement create business failure: {body.get('msg')}"
    return body["data"]


def _seed_lost_anchor(requirement_id, seq, uniq):
    """Point the anchor at a document that is gone and record the disposition.

    The batch run picks its rows from the open disposition ledger, so the audit
    row is what makes this point a real lost anchor; the evidence text matches
    no live chunk, which keeps the outcome deterministic (NOT_FOUND).
    """
    doc_id = _MISSING_DOC_BASE + seq
    sql(
        "UPDATE tp_requirement SET source_anchor = "
        f"'{{\"documentId\":{doc_id},\"chunkIds\":[1],\"evidence\":\"gone-evidence-{uniq}-{seq}\"}}'::jsonb "
        f"WHERE id = {requirement_id}"
    )
    sql(
        "INSERT INTO tp_requirement_anchor_audit "
        "(requirement_id, anchor_document_id, reason, source) "
        f"VALUES ({requirement_id}, {doc_id}, 'source-document-deleted', 'e2e')"
    )


def _rows(page):
    return page.locator('[data-test="req-table"] tbody tr.el-table__row')


def _tail_rows(page):
    return page.locator('[data-test="req-reanchor-run-tail"] [data-test^="task-tail-row-"]')


def test_batch_reanchor_run_progress_window(page, collectors, api_client, uniq):
    """S1: launch answers at once, the follow window streams, folds, replays."""
    ids = []
    try:
        pid = make_project(api_client, uniq, "RR")
        created = [_mk_requirement(api_client, pid, f"reanchor-progress-{i}-{uniq}") for i in range(1, 21)]
        ids = [row["id"] for row in created]
        for seq, row in enumerate(ids):
            _seed_lost_anchor(row, seq, uniq)

        inject_user_token(page, ADMIN_USERNAME, ADMIN_PASSWORD)
        # Pin the list page size so all seeded rows are on the first page.
        page.evaluate("() => localStorage.setItem('tp-reqs-page-size', '20')")
        page.goto(f"{BASE_URL}/#/requirements?projectId={pid}", wait_until="domcontentloaded")
        page.reload(wait_until="domcontentloaded")
        expect(page.locator('[data-test="req-page"]')).to_be_visible(timeout=15000)
        expect(_rows(page)).to_have_count(20, timeout=15000)

        click_after_mount(page.locator('[data-test="req-reanchor-batch"]'))
        dialog = page.locator('[data-test="req-reanchor-run-dialog"]')
        # The dispatch ack opens the window at once: no waiting for the batch.
        expect(dialog).to_be_visible(timeout=8000)
        expect(page.locator('[data-test="req-reanchor-run-note"]')).to_be_visible()

        expect(_tail_rows(page).first).to_be_visible(timeout=15000)
        tail_list = page.locator('[data-test="req-reanchor-run-tail"] [data-test="task-tail-list"]')
        expect(tail_list).to_be_visible(timeout=MOUNT_BUDGET_MS)
        first_box = tail_list.bounding_box()
        assert first_box is not None, "tail list has no box on screen"

        # Stream grows the ledger; the container height must not follow (R62).
        expect(page.locator('[data-test="task-tail-chip-terminal"]').first).to_be_visible(timeout=60000)
        second_box = tail_list.bounding_box()
        assert second_box is not None, "tail list lost its box while streaming"
        assert abs(first_box["height"] - second_box["height"]) < 1, (
            f"tail container height followed the content: {first_box['height']} -> {second_box['height']}"
        )
        assert _tail_rows(page).count() >= 2, "the run must show at least launch and terminal rows"

        # Terminal frame reached: the window folds itself after the dwell and the
        # list re-reads with the same rows, no user touch (R62 zero-touch).
        expect(dialog).to_be_hidden(timeout=MOUNT_BUDGET_MS)
        expect(_rows(page)).to_have_count(20, timeout=15000)

        # History entry replays the stored run and stays open (R67).
        page.locator('[data-test="req-reanchor-run-history"]').click()
        expect(dialog).to_be_visible(timeout=8000)
        expect(_tail_rows(page).first).to_be_visible(timeout=15000)
        expect(page.locator('[data-test="task-tail-chip-terminal"]').first).to_be_visible(timeout=15000)
        page.wait_for_timeout(3000)
        expect(dialog).to_be_visible()
        expect(page.locator('[data-test="req-reanchor-run-close"]')).to_be_visible()

        assert_no_errors(collectors, "requirement batch reanchor progress")
        assert_no_browser_issues(collectors["browser_issues"], "requirement batch reanchor progress")
    finally:
        if ids:
            joined = ",".join(str(i) for i in ids)
            sql(f"DELETE FROM tp_requirement_anchor_audit WHERE requirement_id IN ({joined})")
            sql(f"DELETE FROM tp_requirement WHERE id IN ({joined})")
