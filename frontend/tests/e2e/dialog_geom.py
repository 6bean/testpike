# -*- coding: utf-8 -*-
"""Shared R81 dialog-geometry gauge .

Symptom gate: a dialog/drawer body that scrolls before its content reaches
the max-height cap is a defect (phantom scrollbar). The upload-door suite
(test_r81_phantom_dialog_scrollbar.py) proved the shape; every page that
repays its own dialog must consume this single measurement instead of
copying the gauge (R40, second consumer rule).
"""


GAUGE = """(sel) => {
  const door = document.querySelector(sel);
  const dlg = door.closest('.el-dialog');
  const drawer = door.closest('.el-drawer');
  const root = dlg || drawer || door;
  const body = root.querySelector('.el-dialog__body')
    || root.querySelector('.el-drawer__body');
  if (!body) { return { missing: true }; }
  const cap = parseFloat(getComputedStyle(root).maxHeight) || Infinity;
  const rect = root.getBoundingClientRect();
  const footer = root.querySelector('.el-dialog__footer');
  const footerVisible = !!footer &&
    footer.getBoundingClientRect().bottom <= window.innerHeight + 1;
  return {
    footerAbsent: !footer,
    missing: false,
    kind: dlg ? 'dialog' : (drawer ? 'drawer' : 'plain'),
    dlgH: rect.height,
    cap: Number.isFinite(cap) ? cap : 0,
    atCap: rect.height >= cap - 1,
    viewportH: window.innerHeight,
    scroll: body.scrollHeight,
    client: body.clientHeight,
    gutter: body.offsetWidth - body.clientWidth,
    footerVisible,
  };
}"""


FIXED_PANEL_GAUGE = """(sel) => {
  const el = document.querySelector(sel);
  if (!el) { return { missing: true }; }
  const cs = getComputedStyle(el);
  return {
    missing: false,
    h: el.getBoundingClientRect().height,
    scroll: el.scrollHeight,
    client: el.clientHeight,
    gutter: el.offsetWidth - el.clientWidth,
    overflowY: cs.overflowY,
    atCap: el.scrollHeight > el.clientHeight + 1,
  };
}"""


def assert_fixed_panel_zero_phantom_scrollbar(page, panel_selector):
    """R81 for a fixed-height scrolling panel (the R62 tail window body owns
    an explicit height, so it is neither a dialog body nor a drawer body).

    The panel's own client height is the cap: while the content fits, no
    scrollbar may be reserved; once the content exceeds the cap, inner
    scrolling is the design form and the panel must really scroll. The
    at-cap branch is exercised by the worst-case tail suite, so a silent
    regression in that direction still goes red.
    """
    gauge = page.evaluate(FIXED_PANEL_GAUGE, panel_selector)
    assert not gauge.get("missing"), (
        f"fixed-height scroll panel not found: {panel_selector}"
    )
    if gauge["atCap"]:
        assert gauge["overflowY"] in ("auto", "scroll"), (
            f"at-cap panel cannot scroll its overflow: {gauge}"
        )
    else:
        assert gauge["scroll"] <= gauge["client"] + 1, (
            f"phantom scrollbar in a fixed-height panel that fits: {gauge}"
        )
        assert gauge["gutter"] == 0, (
            f"scrollbar gutter reserved while the panel content fits: {gauge}"
        )
    return gauge


def assert_dialog_zero_phantom_scrollbar(page, dialog_selector):
    """R81: below the height cap the body must not scroll and must not
    reserve a scrollbar gutter; an at-cap dialog keeps its footer on
    screen. Drawer panels are fixed-height containers by design, so real
    overflow there is legitimate — the defect form is a reserved gutter
    while the content actually fits. Returns the measured gauge so
    suites can log the numbers."""
    gauge = page.evaluate(GAUGE, dialog_selector)
    assert not gauge.get("missing"), (
        f"dialog body not found under {dialog_selector}: {gauge}"
    )
    if gauge["kind"] == "drawer":
        # Only one defect form applies here: gutter reserved while the
        # content fits. Real overflow with a zero-width (overlay) gutter
        # is not a defect, so no reverse assertion.
        assert gauge["gutter"] == 0 or gauge["scroll"] > gauge["client"] + 1, (
            f"phantom scrollbar gutter in a drawer that fits: {gauge}"
        )
        return gauge
    if gauge["atCap"]:
        # A door without any footer element has nothing to keep on screen; the
        # at-cap defect form is a footer that exists but scrolled out.
        assert gauge.get("footerAbsent") or gauge["footerVisible"], (
            f"at-cap dialog lost its footer from the viewport: {gauge}"
        )
    else:
        assert gauge["scroll"] <= gauge["client"] + 1, (
            f"phantom scrollbar below the height cap: {gauge}"
        )
        assert gauge["gutter"] == 0, (
            f"scrollbar gutter reserved below the height cap: {gauge}"
        )
    return gauge


def gauge_dialog(page, dialog_selector, door):
    """R81 gate for one dialog door: assert the geometry and log the numbers
    so a window log alone proves which doors were measured."""
    gauge = assert_dialog_zero_phantom_scrollbar(page, dialog_selector)
    print(f"[GAUGE] {door} kind={gauge['kind']} dlgH={gauge['dlgH']:.0f} "
          f"cap={gauge['cap']:.0f} atCap={gauge['atCap']} "
          f"scroll=client={gauge['scroll']}={gauge['client']} "
          f"gutter={gauge['gutter']} footerVisible={gauge['footerVisible']}")
    return gauge
