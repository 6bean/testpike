# -*- coding: utf-8 -*-
"""Anchor-note visibility in the element registration dialogs.

The registration form and the anchor-edit dialog share one ordered-anchor
editor. Both render a locator row per anchor; the note used to sit in the
fifth single-row column and collapsed to zero width inside a narrow dialog
(the locator input keeps a min-content width, the note has none), which is
exactly what the user reported as "the note box is hidden" (report artifact
docs/change-eval/report_anchor_note_occlusion*).

This suite pins the fixed shape on the real chain (vite dev -> admin -> core
Feign -> PostgreSQL) at two viewport widths: the note keeps a full row, stays
visible and editable, its row never scrolls sideways, and the reorder /
remove actions stay usable. Geometry is read from the live DOM, never from
the stylesheet text.
"""
import json
import uuid
from pathlib import Path

import pytest
from conftest import BASE_URL, assert_no_errors, MOUNT_BUDGET_MS
from dialog_geom import assert_dialog_zero_phantom_scrollbar
from playwright.sync_api import expect
from web_element_ledger_kit import (DEMO_PAGE_KEY, DEMO_PAGE_URL, expand_group,
                                    group_row, inner_rows, purge_ledger_fixture,
                                    seed_page_element)

pytestmark = pytest.mark.timeout(300)

PAGE_URL = DEMO_PAGE_URL
PAGE_KEY = DEMO_PAGE_KEY
VIEWPORTS = [(1440, 900), (1024, 768)]
NOTE_MIN_WIDTH = 120  # report acceptance floor, not a styling preference

ANCHOR_JSON = '[{"type":"css","value":"#note-gauge","strength":0.9,"note":""}]'

NOTE_GAUGE = """
(sel) => {
  const input = document.querySelector(sel + " [data-test='anchor-note']");
  if (!input) return {missing: true};
  const inner = input.querySelector('input') || input;
  const rowEl = input.closest('.anchor-row');
  const box = inner.getBoundingClientRect();
  const cs = getComputedStyle(inner);
  const rowScroll = rowEl ? rowEl.scrollWidth - rowEl.clientWidth : 0;
  return {
    missing: false,
    width: box.width,
    height: box.height,
    left: box.left,
    right: box.right,
    top: box.top,
    bottom: box.bottom,
    viewportWidth: window.innerWidth,
    viewportHeight: window.innerHeight,
    display: cs.display,
    visibility: cs.visibility,
    disabled: inner.disabled === true || inner.hasAttribute('disabled'),
    rowOverflowX: rowScroll,
  };
}
"""


@pytest.fixture()
def single_anchor():
    """Throwaway project with one page group holding one anchored element."""
    suffix = uuid.uuid4().hex[:8]
    project_id, element_id = seed_page_element(
        f"e2e-note-{suffix}", ANCHOR_JSON
    )
    yield {"project_id": project_id, "ids": [element_id]}
    purge_ledger_fixture(project_id, [element_id])


def _open_ledger(page, project_id):
    page.goto(
        f"{BASE_URL}/#/web-elements?projectId={project_id}",
        wait_until="domcontentloaded",
    )
    expect(page.locator("[data-test='web-element-ledger-page']")).to_be_visible(
        timeout=15000
    )


def _open_anchors_dialog(page):
    expect(group_row(page, PAGE_KEY)).to_be_visible(timeout=15000)
    expand_group(page, PAGE_KEY)
    expect(inner_rows(page, PAGE_KEY)).to_have_count(1, timeout=15000)
    inner_rows(page, PAGE_KEY).first.locator(
        "[data-test='ledger-edit-anchors']"
    ).click()
    dialog = page.locator("[data-test='ledger-anchors-dialog']")
    expect(dialog).to_be_visible(timeout=MOUNT_BUDGET_MS)
    expect(dialog.locator("[data-test='anchor-editor']")).to_be_visible(
        timeout=MOUNT_BUDGET_MS
    )
    return dialog


def _assert_note_row(page, dialog):
    gauge = page.evaluate(NOTE_GAUGE, "[data-test='ledger-anchors-dialog']")
    assert not gauge["missing"], f"note input absent: {gauge}"
    assert gauge["display"] != "none" and gauge["visibility"] != "hidden", gauge
    assert not gauge["disabled"], f"note input disabled: {gauge}"
    assert gauge["width"] >= NOTE_MIN_WIDTH, (
        f"note input width {gauge['width']:.1f}px < {NOTE_MIN_WIDTH}px "
        f"(viewport {gauge['viewportWidth']}px): {gauge}"
    )
    assert gauge["height"] >= 24, f"note input height too small (R22 X1): {gauge}"
    assert gauge["top"] >= 0 and gauge["bottom"] <= gauge["viewportHeight"], (
        f"note input clipped by the viewport: {gauge}"
    )
    assert gauge["left"] >= 0 and gauge["right"] <= gauge["viewportWidth"], (
        f"note input pushed off screen: {gauge}"
    )
    assert gauge["rowOverflowX"] <= 1, (
        f"anchor row scrolls sideways by {gauge['rowOverflowX']}px: {gauge}"
    )
    # Typing must land in this very input (a zero-width or covered box
    # would swallow the keystrokes). Element Plus forwards non-prop attrs to
    # the native input, so the test id sits on the input itself (same shape
    # the anchor-value rows already use); accept the wrapper shape too.
    note = dialog.locator(
        "input[data-test='anchor-note'], [data-test='anchor-note'] input"
    )
    expect(note).to_have_count(1)
    note.fill("")
    note.press_sequentially("note probe")
    assert note.input_value() == "note probe", "note input did not accept typing"
    note.fill("")
    # Reorder/remove stay usable next to the locator row.
    assert dialog.locator("[data-test='anchor-up']").count() == 1
    assert dialog.locator("[data-test='anchor-down']").count() == 1
    assert dialog.locator("[data-test='anchor-remove']").count() == 1
    return gauge


def _record_gauge(width, height, gauge):
    """Persist the measured note box per viewport as acceptance evidence.

    pytest-xdist may swallow stdout, so the numbers the report quotes are
    also written next to the failure artifacts (gitignored) for auditing.
    """
    out_dir = Path(__file__).parent / "artifacts"
    out_dir.mkdir(parents=True, exist_ok=True)
    target = out_dir / "anchor-note-gauge.json"
    rows = []
    if target.exists():
        rows = json.loads(target.read_text(encoding="utf-8"))
    rows = [r for r in rows if r.get("viewport") != f"{width}x{height}"]
    rows.append(
        {
            "viewport": f"{width}x{height}",
            "noteWidth": round(gauge["width"], 1),
            "noteHeight": round(gauge["height"], 1),
            "rowOverflowX": round(gauge["rowOverflowX"], 1),
        }
    )
    target.write_text(json.dumps(rows, ensure_ascii=False, indent=2), encoding="utf-8")


def test_anchor_note_visible_across_viewports(logged_in, collectors, single_anchor):
    page = logged_in
    # Baseline probe below the dialog height cap: the fixed two-row layout
    # must not introduce a vertical scrollbar either (R81).
    for width, height in VIEWPORTS:
        page.set_viewport_size({"width": width, "height": height})
        _open_ledger(page, single_anchor["project_id"])
        dialog = _open_anchors_dialog(page)
        assert_dialog_zero_phantom_scrollbar(
            page, "[data-test='ledger-anchors-dialog']"
        )
        gauge = _assert_note_row(page, dialog)
        print(
            f"[note-gauge] viewport={width}x{height} "
            f"note={gauge['width']:.1f}x{gauge['height']:.1f} "
            f"rowOverflowX={gauge['rowOverflowX']}"
        )
        _record_gauge(width, height, gauge)
        page.keyboard.press("Escape")
        expect(dialog).not_to_be_visible(timeout=MOUNT_BUDGET_MS)

    assert_no_errors(collectors)
