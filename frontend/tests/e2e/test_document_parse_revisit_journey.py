"""Image-parse revisit journey (R67 second-look door, close-verify for the
row-level parse-detail entry on the document list).

Live assertions against the running slot0 stack:
1. an uploaded image document settles a real transcription run whose trail
   persists in tp_ai_task_event under kind "doc-image-parse";
2. the row-level parse-detail door (label literal lives in the locale) opens
   the SHARED RunHistoryDialog chain
   (run list over the same cursor channel, no second replay foundation);
3. one click on the run's replay button renders the whole stored trail in
   the tail window with zero lost frames (ledger count == DOM row count,
   frame count far below the tail cap so equality is the honest assertion).

Fixture helpers come from the sibling visibility journey and the shared
replay support module (single source, no duplicated upload/replay code).
"""

import base64

from playwright.sync_api import expect

from conftest import ADMIN_PASSWORD, BASE_URL, assert_no_errors, inject_user_token, sql_query
from conftest import MOUNT_BUDGET_MS
from conftest import click_after_mount
from dialog_geom import assert_dialog_zero_phantom_scrollbar
from run_replay_tail_support import open_replay_tail_window, wait_for_rendered_rows
from test_document_parse_visibility import _mk_project, _upload_image, _wait_terminal_parse

# 64x64 flat-block PNG: passes the vision provider size floor (>10px) so the
# transcription run can settle with a real replayable trail. The 1x1 stub in
# the sibling module is kept for the honest upstream-reject zombie branch.
VALID_PNG = base64.b64decode(
    "iVBORw0KGgoAAAANSUhEUgAAAEAAAABACAIAAAAlC+aJAAAAdElEQVR42u3asQnAMAwEQE/iWuO4"
    "9nQZJ0NkjfSewJAQOyC452vBlQ8qd/IUAAAAAIAtgCviVWd3aj+XFAAAAAAAAAAAAAAAAAAgGyD9"
    "qAcAAAAA+ASIoy0pAAAAAAAAAAAAAAAAAMBfgPQPTwAAAAAATzIA8t55v+/XI74AAAAASUVORK5C"
    "YII=")


def _stored_trail(doc_id: int):
    """Group the persisted transcription trail by run token.

    Returns [(run_token, frames)] ordered by arrival; the DB is the ledger
    anchor the replay must reconcile against (never the browser itself).
    """
    raw = sql_query(
        "SELECT run_token || '|' || count(*)::text FROM tp_ai_task_event "
        f"WHERE job_kind = 'doc-image-parse' AND job_ref = '{doc_id}' "
        "GROUP BY run_token ORDER BY min(id)")
    out = []
    for line in raw.splitlines():
        if not line.strip():
            continue
        token, _, frames = line.rpartition("|")
        out.append((token, int(frames)))
    return out


def test_parse_detail_revisit_journey(page, collectors, api_client, uniq):
    pid = _mk_project(api_client, uniq)
    name = f"解析回看夹具{uniq}"
    doc_id = _upload_image(api_client, pid, name, VALID_PNG)
    _wait_terminal_parse(api_client, doc_id)

    # 1) the trail exists on disk before we claim the door can replay it
    trail = _stored_trail(doc_id)
    assert trail, f"图片文档 {doc_id} 落终态后转录过程事件为零，回看面无账可放"
    run_token, frames = trail[-1]
    assert frames >= 1, f"最近一次转录 run_token={run_token} 帧数为零"

    # 2) row-level door opens the shared run-history dialog
    inject_user_token(page, "admin", ADMIN_PASSWORD)
    page.goto(f"{BASE_URL}/#/documents?projectId={pid}", wait_until="domcontentloaded")
    page.reload(wait_until="domcontentloaded")
    expect(page.locator('[data-test="doc-list-page"]')).to_be_visible(timeout=15000)

    row = page.locator('[data-test="doc-table"] tbody tr').filter(has_text=name)
    expect(row).to_be_visible(timeout=MOUNT_BUDGET_MS)
    door = row.locator('[data-test="ra-parseDetail"]')
    if door.count() == 0:
        # action overflow branch: reachable through the more-menu, never
        # silently skipped (explicit two-branch rule)
        click_after_mount(row.locator('[data-test="ra-more"]'))
    expect(door).to_be_visible(timeout=5000)
    door.click()

    dialog = page.locator('[data-test="run-history-dialog"]')
    expect(dialog).to_be_visible(timeout=15000)
    gauge = assert_dialog_zero_phantom_scrollbar(page, '[data-test="run-history-dialog"]')
    print(f"[GAUGE] run-history-dialog kind={gauge['kind']} dlgH={gauge['dlgH']:.0f} "
          f"cap={gauge['cap']:.0f} atCap={gauge['atCap']} "
          f"scroll=client={gauge['scroll']}={gauge['client']} gutter={gauge['gutter']} "
          f"footerVisible={gauge['footerVisible']}")
    table = dialog.locator('[data-test="run-history-table"]')
    expect(table).to_be_visible(timeout=MOUNT_BUDGET_MS)
    assert table.locator("tbody tr").count() == len(trail), \
        f"运行清单行数与台账 run 数不符: 页面 {table.locator('tbody tr').count()} vs 台账 {len(trail)}"

    # 3) one-click replay renders the full stored trail with zero lost frames
    window = open_replay_tail_window(page, run_token)
    dom_rows = wait_for_rendered_rows(page, window, frames)
    assert dom_rows == frames, \
        f"回放丢帧: 台账 {frames} 帧 vs DOM {dom_rows} 行 (run_token={run_token})"
    tail_gauge = assert_dialog_zero_phantom_scrollbar(
        page, '[data-test="run-history-tail-dialog"]')
    print(f"[GAUGE] run-history-tail-dialog kind={tail_gauge['kind']} "
          f"dlgH={tail_gauge['dlgH']:.0f} cap={tail_gauge['cap']:.0f} "
          f"atCap={tail_gauge['atCap']} "
          f"scroll=client={tail_gauge['scroll']}={tail_gauge['client']} "
          f"gutter={tail_gauge['gutter']} "
          f"footerVisible={tail_gauge['footerVisible']}")

    assert_no_errors(collectors, "parse-detail revisit journey")
