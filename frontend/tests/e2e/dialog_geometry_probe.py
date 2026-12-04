# -*- coding: utf-8 -*-
"""Legacy-key view over the shared R81 gauge in `dialog_geom`.

The browser-side measurement lives in exactly one place (`dialog_geom.GAUGE`);
this module only remaps its result to the keys the older suites already read,
so a second copy of the geometry script cannot drift (R40 single source).
"""

from dialog_geom import GAUGE


def measure_dialog(page, dialog_anchor: str) -> dict:
    """Measure the rendered .el-dialog that hosts `dialog_anchor`."""
    gauge = page.evaluate(GAUGE, dialog_anchor)
    return {
        "dlgH": gauge.get("dlgH", 0.0),
        "cap": gauge.get("cap") or float("inf"),
        "atCap": bool(gauge.get("atCap")),
        "scroll": gauge.get("scroll", 0),
        "client": gauge.get("client", 0),
        "gutter": gauge.get("gutter", 0),
    }


def measure_drawer(page, drawer_anchor: str) -> dict:
    """Measure the rendered .el-drawer body that hosts `drawer_anchor`.

    Same gate as dialogs: a drawer body may scroll only when its content
    genuinely exceeds the height cap, and a content-fit drawer must not reserve
    a scrollbar gutter (R81 phantom-scrollbar rule, one measurement source).
    A drawer's cap is the viewport height (its default size is a width).
    """
    gauge = page.evaluate(GAUGE, drawer_anchor)
    viewport = gauge.get("viewportH", 0.0)
    return {
        "dlgH": gauge.get("dlgH", 0.0),
        "cap": viewport,
        "atCap": gauge.get("dlgH", 0.0) >= viewport - 1,
        "scroll": gauge.get("scroll", 0),
        "client": gauge.get("client", 0),
        "gutter": gauge.get("gutter", 0),
    }


def footer_stays_pinned(page, dialog_anchor: str) -> bool:
    """True while the dialog footer stays visible and non-zero while the body
    scrolls (header/footer must stay fixed under the height cap)."""
    script = """(anchor) => {
  const dlg = document.querySelector(anchor).closest('.el-dialog');
  const f = dlg.querySelector('.el-dialog__footer').getBoundingClientRect();
  return f.bottom <= window.innerHeight + 1 && f.height > 0;
}"""
    return page.evaluate(script, dialog_anchor)
