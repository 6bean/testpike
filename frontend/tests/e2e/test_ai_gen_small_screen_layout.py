"""Small-screen layout contract for the AI case generation page.

Below the two-column breakpoint the left form card and the result column used
to keep a full working-band height each while stacking, so the stacked column
was pushed a whole band below the fold and the action row could be squeezed
under the circle-selection area. This journey measures both breakpoints in a
real browser and asserts the geometry instead of eyeballing a screenshot:

* 1366x768 keeps the two-column fill-height contract (columns side by side,
  no page scroll) — the wide-screen behaviour must not drift;
* 1024x640 stacks the columns at their natural height, the page scrolls only
  for the real content and the second column is reachable at the scroll end;
* the action row keeps its minimum height and both action buttons answer a
  point hit at their own centre (nothing covers them).
"""

import pytest
from playwright.sync_api import expect

from conftest import assert_no_errors, BASE_URL, click_after_mount

ROUTE = "/#/ai/generate"

GEOMETRY = """
() => {
  const rect = (el) => {
    if (!el) return null;
    const b = el.getBoundingClientRect();
    return {
      x: Math.round(b.x), y: Math.round(b.y),
      w: Math.round(b.width), h: Math.round(b.height),
      top: Math.round(b.top), bottom: Math.round(b.bottom),
      right: Math.round(b.right),
    };
  };
  const hit = (el) => {
    if (!el) return null;
    const b = el.getBoundingClientRect();
    if (b.width === 0 || b.height === 0) return 'zero-rect';
    const cx = b.x + b.width / 2;
    const cy = b.y + b.height / 2;
    const top = document.elementFromPoint(cx, cy);
    if (!top) return 'nothing';
    return el.contains(top) || top.contains(el) ? 'self' : 'other';
  };
  const main = document.querySelector('.layout-main');
  const cols = [...document.querySelectorAll('.ai-gen-row > .el-col')];
  const card = document.querySelector('[data-test=ai-gen-form]');
  const actions = document.querySelector('.form-actions');
  const before = cols.map(rect);
  main.scrollTop = main.scrollHeight;
  const after = cols.map(rect);
  return {
    docScrollWidth: document.documentElement.scrollWidth,
    docClientWidth: document.documentElement.clientWidth,
    mainClientHeight: main.clientHeight,
    mainScrollHeight: main.scrollHeight,
    mainScrollTop: main.scrollTop,
    mainBottom: Math.round(main.getBoundingClientRect().bottom),
    columns: before,
    columnsAtScrollEnd: after,
    card: rect(card),
    actions: rect(actions),
    submit: rect(document.querySelector('[data-test=ai-gen-batch-submit]')),
    preview: rect(document.querySelector('[data-test=ai-gen-preview-start]')),
    submitHit: hit(document.querySelector('[data-test=ai-gen-batch-submit]')),
    previewHit: hit(document.querySelector('[data-test=ai-gen-preview-start]')),
  };
}
"""


def _open_batch_mode(page):
    page.goto(f"{BASE_URL}{ROUTE}", wait_until="domcontentloaded")
    page.wait_for_selector("[data-test=ai-gen-form]", timeout=30000)
    click_after_mount(page.locator("[data-test=ai-gen-mode] .el-radio-button").nth(1))
    page.wait_for_selector("[data-test=ai-gen-batch-submit]", timeout=15000)
    expect(page.locator("[data-test=ai-gen-preview-start]")).to_be_visible()


@pytest.mark.parametrize("viewport", [(1366, 768), (1024, 640)], ids=["wide", "narrow"])
def test_generation_page_geometry(logged_in, collectors, viewport):
    page = logged_in
    page.set_viewport_size({"width": viewport[0], "height": viewport[1]})
    _open_batch_mode(page)
    g = page.evaluate(GEOMETRY)

    # No horizontal overflow at either width.
    assert g["docScrollWidth"] <= g["docClientWidth"] + 1, g

    # Both action buttons are life-size and answer a hit at their own centre.
    for name in ("submit", "preview"):
        assert g[name]["h"] >= 32, f"{name} squeezed: {g[name]}"
        assert g[f"{name}Hit"] == "self", f"{name} covered: {g}"

    # The action row keeps its protected height and stays inside its card.
    assert g["actions"]["h"] >= 40, f"action row squeezed: {g['actions']}"
    assert g["actions"]["bottom"] <= g["card"]["bottom"] + 1, g

    first, second = g["columns"]
    if viewport[0] >= 1200:
        # Wide: two columns side by side, fill-height band, no page scroll.
        assert abs(first["y"] - second["y"]) <= 1, g
        assert first["right"] <= second["x"] + 1, g
        assert g["mainScrollHeight"] <= g["mainClientHeight"] + 1, g
    else:
        # Narrow: stacked at natural height, not stretched to a whole band.
        assert second["y"] >= first["bottom"] - 1, g
        assert first["h"] < g["mainClientHeight"] - 40, f"column stretched to the band: {g}"
        # Reachable: scrolled to the end both columns sit inside the band.
        end = g["columnsAtScrollEnd"]
        assert g["mainScrollTop"] > 0, g
        assert end[1]["bottom"] <= g["mainBottom"] + 1, g
        assert end[0]["bottom"] <= end[1]["top"] + 1, g

    assert_no_errors(collectors, f"generation page geometry {viewport[0]}x{viewport[1]}")
