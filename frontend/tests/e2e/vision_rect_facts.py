"""Shared builder for the injected DOM-geometry probe used by the vision
capture windows.

Both capture windows (the case-facet filter band and the variant-expansion
dialogs) read element rects through the same probe prologue. A second
consumer must reuse the single source instead of copying the block, so the
prologue lives here; each window only lists its selectors and any
window-specific tail JS.
"""

_PROLOGUE = """\
(() => {
  const rects = {};
  const put = (k, sel) => {
    const el = document.querySelector(sel);
    if (!el) { rects[k] = null; return; }
    const b = el.getBoundingClientRect();
    rects[k] = {x: Math.round(b.x), y: Math.round(b.y),
                w: Math.round(b.width), h: Math.round(b.height)};"""

_TEXT_LINE = "    rects[k].text = (el.innerText || '').slice(0, 160);"


def facts_js(selectors, include_text=False, tail_js=""):
    """Build the injected expression evaluated by ``page.evaluate``.

    selectors: sequence of (fact_key, css_selector) pairs -> one put() per pair;
    include_text: True captures a 160-char innerText label on every rect;
    tail_js: window-specific JS inserted before ``return rects;``.
    """
    parts = [_PROLOGUE]
    if include_text:
        parts.append(_TEXT_LINE)
    parts.append("  };")
    for key, sel in selectors:
        parts.append("  put(%r, %r);" % (key, sel))
    if tail_js:
        parts.append(tail_js.strip("\n"))
    parts.append("  return rects;")
    parts.append("})()")
    return "\n".join(parts)
