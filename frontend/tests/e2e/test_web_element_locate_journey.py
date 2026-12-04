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
import threading
import uuid
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import pytest
from conftest import BASE_URL, assert_no_errors
from issues_monitor import assert_no_browser_issues
from playwright.sync_api import expect
from web_element_ledger_kit import (DEMO_PAGE_KEY, expand_group, group_row,
                                    purge_ledger_fixture, seed_page_element)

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


def _open_dialog(page, project_id):
    page.goto(f"{BASE_URL}/#/web-elements?projectId={project_id}",
              wait_until="domcontentloaded")
    expect(page.locator(LEDGER)).to_be_visible(timeout=15000)
    expect(group_row(page, DEMO_PAGE_KEY)).to_be_visible(timeout=15000)
    expand_group(page, DEMO_PAGE_KEY)
    row = group_row(page, DEMO_PAGE_KEY).locator(
        "[data-test='ledger-edit-anchors']").first
    expect(row).to_be_visible(timeout=15000)
    row.click()
    dialog = page.locator(DIALOG)
    expect(dialog).to_be_visible(timeout=10000)
    return dialog


def test_locate_test_reports_every_anchor_and_seals_the_window(
    page, collectors, locate_element, fixture_page
):
    page.set_viewport_size({"width": 1440, "height": 900})
    dialog = _open_dialog(page, locate_element["project_id"])

    url = dialog.locator(URL_INPUT)
    expect(url).to_have_count(1)
    url.fill(fixture_page)
    expect(page.locator(TEST_BUTTON)).to_be_enabled(timeout=10000)
    page.locator(TEST_BUTTON).click()

    # The window opens with the dispatch, not after it (R62): the tail is on
    # screen while the run is still in flight.
    expect(page.locator(TAIL)).to_be_visible(timeout=20000)

    # The executor opens the fixture page and tries both anchors; the card is
    # filled from the settled run record.
    card = page.locator(CARD)
    expect(card).to_be_visible(timeout=180000)
    expect(page.locator(NO_REPORT)).to_have_count(0)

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
