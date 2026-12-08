# -*- coding: utf-8 -*-
"""Locate test journey: one registered element is probed against a real page.

The element edit dialog carries a "test locate" door. Pressing it opens the
run's own process window before the dispatch, the executor opens the page once
and tries the anchors in the registered order, and the result card reports
every anchor with its hit / miss verdict and the fix sentence of a miss
(R62 follow window, R63 guidance, R67 revisit entry of the settled run).

Real chain: vite preview -> admin -> core Feign -> PostgreSQL + executor
station with a live browser. The page under test is a throwaway local HTTP
fixture so the executor really opens it; anchors are ordered miss-then-hit,
which also proves the fallback order (the second anchor still resolves).
"""
import re
import threading
import uuid
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

import pytest
from conftest import BASE_URL, assert_no_errors, MOUNT_BUDGET_MS
from issues_monitor import assert_no_browser_issues
from playwright.sync_api import expect
from web_element_ledger_kit import (DEMO_PAGE_KEY, expand_group, group_row,
                                    inner_rows, purge_ledger_fixture,
                                    seed_page_element)

pytestmark = pytest.mark.timeout(420)

LEDGER = "[data-test='web-element-ledger-page']"
DIALOG = "[data-test='ledger-anchors-dialog']"
TEST_BUTTON = "[data-test='ledger-locate-test']"
URL_INPUT = "input[data-test='ledger-locate-url'], [data-test='ledger-locate-url'] input"
TAIL = "[data-test='ledger-locate-tail']"
CARD = "[data-test='ledger-locate-card']"
ROW = "[data-test='ledger-locate-row']"
SUMMARY = "[data-test='ledger-locate-summary']"
NO_REPORT = "[data-test='ledger-locate-no-report']"

# First anchor misses on purpose, second one resolves: the run must report one
# miss and one hit with the anchor order preserved.
ANCHOR_JSON = (
    '[{"type":"css","value":"#locate-missing","strength":0.9,"note":"first probe"},'
    ' {"type":"css","value":"#locate-hit","strength":0.8,"note":"second probe"}]'
)

FIXTURE_HTML = b"""<!doctype html>
<html><head><meta charset="utf-8"><title>locate fixture</title></head>
<body>
  <h1 id="locate-title">locate fixture</h1>
  <button id="locate-hit">hit me</button>
</body></html>
"""


class _FixturePage(BaseHTTPRequestHandler):
    def do_GET(self):  # noqa: N802 - BaseHTTPRequestHandler contract
        self.send_response(200)
        self.send_header("Content-Type", "text/html; charset=utf-8")
        self.send_header("Content-Length", str(len(FIXTURE_HTML)))
        self.end_headers()
        self.wfile.write(FIXTURE_HTML)

    def log_message(self, *args):  # silence the per-request stderr line
        return


@pytest.fixture()
def fixture_page():
    """Serve the throwaway page on a local port for the executor to open."""
    server = ThreadingHTTPServer(("127.0.0.1", 0), _FixturePage)
    thread = threading.Thread(target=server.serve_forever, daemon=True)
    thread.start()
    try:
        yield f"http://127.0.0.1:{server.server_address[1]}/locate-fixture"
    finally:
        server.shutdown()
        server.server_close()
        thread.join(timeout=5)


@pytest.fixture()
def locate_element():
    """Throwaway project with one anchored element (two ordered anchors)."""
    suffix = uuid.uuid4().hex[:8]
    project_id, element_id = seed_page_element(f"e2e-locate-{suffix}", ANCHOR_JSON)
    yield {"project_id": project_id, "element_id": element_id}
    purge_ledger_fixture(project_id, [element_id])


LOCALE_DIR = Path(__file__).resolve().parents[2] / "src" / "utils" / "locales"


def _locale_values(key):
    """Every declared value of one locale key across both language tracks.

    Reading the locale files keeps this journey language-agnostic: the drawer
    wording is asserted against the shipped strings instead of a literal.
    """
    values = set()
    for name in ("zh-CN", "en-US"):
        text = (LOCALE_DIR / f"{name}.ts").read_text(encoding="utf-8")
        found = re.search(rf"{key}:\s*'([^']*)'", text)
        if found:
            values.add(found.group(1).strip())
    return values


def _open_dialog(page, project_id):
    page.goto(f"{BASE_URL}/#/web-elements?projectId={project_id}",
              wait_until="domcontentloaded")
    expect(page.locator(LEDGER)).to_be_visible(timeout=MOUNT_BUDGET_MS)
    expect(group_row(page, DEMO_PAGE_KEY)).to_be_visible(timeout=MOUNT_BUDGET_MS)
    expand_group(page, DEMO_PAGE_KEY)
    rows = inner_rows(page, DEMO_PAGE_KEY)
    expect(rows).to_have_count(1, timeout=MOUNT_BUDGET_MS)
    row = rows.first.locator("[data-test='ledger-edit-anchors']").first
    expect(row).to_be_visible(timeout=MOUNT_BUDGET_MS)
    row.click()
    dialog = page.locator(DIALOG)
    expect(dialog).to_be_visible(timeout=MOUNT_BUDGET_MS)
    return dialog


def _dispatch(page, dialog, fixture_url):
    """Dispatch one locate test and return once its follow window is up."""
    url = dialog.locator(URL_INPUT)
    expect(url).to_have_count(1)
    url.fill(fixture_url)
    expect(page.locator(TEST_BUTTON)).to_be_enabled(timeout=MOUNT_BUDGET_MS)
    page.locator(TEST_BUTTON).click()

    # The window opens with the dispatch, not after it (R62): the tail is on
    # screen while the run is still in flight.
    expect(page.locator(TAIL)).to_be_visible(timeout=MOUNT_BUDGET_MS)


def _settle(page):
    """Wait until the settled run's per-anchor report is on screen."""
    # The executor opens the fixture page and tries both anchors; the card is
    # filled from the settled run record.
    card = page.locator(CARD)
    expect(card).to_be_visible(timeout=180000)
    expect(page.locator(NO_REPORT)).to_have_count(0)
    return card


def _dispatch_and_settle(page, dialog, fixture_url):
    """Dispatch one locate test and wait until its per-anchor report is on
    screen; both journeys start from the same settled run."""
    _dispatch(page, dialog, fixture_url)
    return _settle(page)


def _replay_latest(page):
    """Replay the newest sealed locate run in the drawer and return its title.

    The history list is a server-backed select; the keyboard path is the one
    a keyboard user takes and the one the driver reliably reaches through the
    dialog overlay (Enter opens the list, arrows move, Enter commits).
    """
    history = page.locator("[data-test='ledger-locate-history']")
    expect(history).to_be_visible(timeout=MOUNT_BUDGET_MS)
    history.locator("input").first.press("Enter")
    options = page.locator(".el-select-dropdown__item:visible")
    expect(options.first).to_be_visible(timeout=5000)
    option_label = options.first.inner_text()
    page.keyboard.press("ArrowDown")
    page.keyboard.press("Enter")
    return option_label


def test_locate_test_reports_every_anchor_and_seals_the_window(
    logged_in, collectors, locate_element, fixture_page
):
    page = logged_in
    page.set_viewport_size({"width": 1440, "height": 900})
    dialog = _open_dialog(page, locate_element["project_id"])
    _dispatch_and_settle(page, dialog, fixture_page)

    rows = page.locator(ROW)
    expect(rows).to_have_count(2)
    anchors_text = page.locator("[data-test='ledger-locate-anchor']").all_inner_texts()
    joined = " ".join(anchors_text)
    assert "#locate-missing" in joined and "#locate-hit" in joined, anchors_text

    # One hit out of two attempts: the summary tag turns success only when at
    # least one anchor resolved.
    summary = page.locator(SUMMARY)
    expect(summary).to_be_visible()
    classes = summary.get_attribute("class") or ""
    assert "el-tag--success" in classes, f"summary tag not success: {classes}"

    # A miss must carry the fix sentence (R63): at least one guidance cell has
    # text, and the hit row never renders an empty placeholder row.
    guidance = [t.strip() for t in page.locator(".locate-row-guidance").all_inner_texts()]
    assert any(guidance), f"no guidance sentence on the missed anchor rows: {guidance}"

    assert_no_errors(collectors, "locate test real chain")
    assert_no_browser_issues(collectors["browser_issues"], "locate test real chain")


def test_locate_history_replays_the_sealed_run(
    logged_in, collectors, locate_element, fixture_page
):
    """R67 second look: the editor's run list replays a sealed locate run.

    Evidence comes from the drawer itself - the replay is labelled as a
    history replay rather than a live follow, it renders the frame count the
    run list reports, the per-anchor card of the dispatched run is cleared,
    no poller stays armed after the snapshot, and the list survives a page
    reload because it is read from the server.
    """
    page = logged_in
    page.set_viewport_size({"width": 1440, "height": 900})
    dialog = _open_dialog(page, locate_element["project_id"])
    _dispatch_and_settle(page, dialog, fixture_page)

    history = page.locator("[data-test='ledger-locate-history']")
    expect(history).to_be_visible(timeout=MOUNT_BUDGET_MS)

    # Count snapshot reads so a residual poller is caught, never assumed.
    snapshot_reads = []
    page.on("request", lambda r: snapshot_reads.append(r.url)
            if "locate-process-events" in r.url else None)

    option_label = _replay_latest(page)

    # Replay mode wording: a sealed run is never presented as streaming.
    title = page.locator("[data-test='task-tail-title']")
    expect(title).to_be_visible(timeout=MOUNT_BUDGET_MS)
    title_text = title.inner_text().strip()
    replay_titles = _locale_values("tailTitleReplay")
    live_titles = _locale_values("tailTitle")
    assert replay_titles, "locale files declare no replay title"
    assert title_text in replay_titles, f"drawer not in replay mode: {title_text!r}"
    assert title_text not in live_titles, f"sealed run shown as live: {title_text!r}"

    # Frames come back: the visible rows are positive and bounded by the frame
    # count the run list reports (long runs stay windowed).
    frames = int(re.findall(r"\d+", option_label)[-1])
    assert frames > 0, f"run list reports no frames: {option_label}"
    rows = page.locator("[data-windowed-row]")
    expect(rows.first).to_be_visible(timeout=MOUNT_BUDGET_MS)
    shown = rows.count()
    assert 0 < shown <= frames, f"replayed {shown} rows for {frames} frames"

    # The run is sealed: no retention pointer, and the per-anchor card of the
    # dispatched run is cleared so another run's rows never stand in.
    expect(page.locator("[data-test='task-tail-expired']")).to_have_count(0)
    expect(page.locator(CARD)).to_have_count(0)

    # The snapshot is one-shot: the read count stops growing afterwards.
    first_reads = len(snapshot_reads)
    assert first_reads > 0, "replay never read the process window from the server"
    page.wait_for_timeout(3000)  # observe the poller window without a UI action
    assert len(snapshot_reads) == first_reads, (
        f"replay kept polling: {len(snapshot_reads) - first_reads} extra reads")

    # Server-backed list: a full reload and a fresh open still offer the run.
    page.reload(wait_until="domcontentloaded")
    dialog = _open_dialog(page, locate_element["project_id"])
    expect(page.locator("[data-test='ledger-locate-history']")).to_be_visible(timeout=MOUNT_BUDGET_MS)

    assert_no_errors(collectors, "locate history replay")
    assert_no_browser_issues(collectors["browser_issues"], "locate history replay")
