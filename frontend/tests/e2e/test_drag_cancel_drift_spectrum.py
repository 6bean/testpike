"""Drag-abort drift spectrum (report-driven defect: the AI chat dock/bubble
"drift to other positions on their own").

Root cause this spec locks out: window-level drag listeners survived an
interrupted drag (pointercancel, or a release that never arrived), so every
LATER unpressed pointer move kept driving the dock width / bubble position —
and the live persistence watchers wrote those ghost values into the user's
preference buckets.

Real chain browser -> admin 8081, zero mocks, the same posture as the
composer-height spectrum:

1) dock grab strip: a genuine drag grows the width and persists it; after a
   pointercancel, unpressed hover moves must change NOTHING (width and bucket
   frozen at the last genuine value), a reload keeps that genuine value, and a
   double-click reset genuinely CLEARS the bucket (not rewrites today's
   default into it);
2) dock lost release: press, drag, no pointerup — the first unpressed move
   ends the session (self-recovery); nothing afterwards moves the edge;
3) chat bubble: a cancelled drag snaps back to the last committed slot,
   persists nothing, a stray release neither opens the dock nor commits a
   position, and later hover moves leave the bubble parked.

Headless=new and the console/network/Issues zero-tolerance sweep ride the
shared conftest collectors.
"""
import pytest
from chat_spectrum_support import DOCK, inject_token, assert_no_errors
from conftest import BASE_URL
from conftest import (
    MOUNT_BUDGET_MS,
    click_after_mount,
)
from playwright.sync_api import expect

pytestmark = [pytest.mark.timeout(300)]

FAB = '[data-test="ai-chat-fab"]'
STRIP = '[data-test="chat-dock-resize"]'


def _strip_width(page):
    return int(page.locator(STRIP).get_attribute("aria-valuenow"))


def _bucket(page, prefix):
    return page.evaluate(
        "(prefix) => {"
        "  const k = Object.keys(localStorage).find((x) => x.startsWith(prefix));"
        "  return k === undefined ? null : localStorage.getItem(k);"
        "}", prefix)


def _cancel_at(page, x, y):
    page.evaluate(
        "([x, y]) => window.dispatchEvent(new PointerEvent('pointercancel',"
        " {bubbles: true, clientX: x, clientY: y, pointerId: 1,"
        " isPrimary: true, pointerType: 'mouse', button: 0, buttons: 0}))",
        [x, y])


def _wait_strip_settled(page, cap_ms=4000):
    """Hold the geometry read until the strip's rect stops moving.

    The dock reports visible while its slide-in transition is still running:
    the handle then sits hundreds of px away from its settled spot, so a
    coordinate-based double-click aims at stale geometry and misses the
    handle entirely (the reset never fires and the dragged width stays
    persisted — measured mid-flight x=1543 vs settled x=1100, ~336ms).
    Bounded rAF poll: four consecutive identical reads, cap keeps it from
    hanging; the hard assertions afterwards still decide the verdict.
    """
    page.evaluate(
        """([cap]) => new Promise((done) => {
          const el = document.querySelector('[data-test="chat-dock-resize"]');
          const read = () => { const r = el.getBoundingClientRect();
            return [Math.round(r.x), Math.round(r.width)]; };
          let prev = read(); let same = 0; const t0 = performance.now();
          const step = () => {
            const now = read();
            same = (now[0] === prev[0] && now[1] === prev[1]) ? same + 1 : 0;
            prev = now;
            if (same >= 4 || performance.now() - t0 > cap) return done();
            requestAnimationFrame(step);
          };
          requestAnimationFrame(step);
        })""", [cap_ms])


def _open_dock(page):
    inject_token(page)
    page.goto(f"{BASE_URL}/#/dashboard", wait_until="domcontentloaded")
    expect(page.locator(FAB)).to_be_visible(timeout=15000)
    click_after_mount(page.locator(FAB))
    expect(page.locator(DOCK)).to_be_visible(timeout=MOUNT_BUDGET_MS)
    page.wait_for_timeout(600)  # drawer slide-in settles before geometry reads
    _wait_strip_settled(page)  # deterministic cap on top of the fixed settle


def test_dock_resize_cancel_never_drifts_afterwards(page, collectors):
    _open_dock(page)
    box = page.locator(STRIP).bounding_box()
    assert box, "the grab strip has a box"
    x, y = box["x"] + 2, box["y"] + box["height"] / 2
    w0 = _strip_width(page)
    page.mouse.move(x, y)
    page.mouse.down()
    page.mouse.move(x - 80, y, steps=4)
    page.wait_for_timeout(200)
    w_mid = _strip_width(page)
    assert w_mid == w0 + 80, f"genuine drag grows the dock: {w0} -> {w_mid}"
    _cancel_at(page, x - 80, y)
    page.mouse.up()
    # Later UNPRESSED hover moves across the page: the session is closed, the
    # edge must not twitch, the bucket must not change.
    page.mouse.move(60, 300, steps=6)
    page.mouse.move(900, 800, steps=6)
    page.wait_for_timeout(300)
    assert _strip_width(page) == w_mid, "ghost hover drifts the dock after a cancel"
    assert _bucket(page, "tp_chat_dock_width:") == str(w_mid)
    page.reload(wait_until="domcontentloaded")
    page.wait_for_timeout(1200)
    expect(page.locator(FAB)).to_be_visible(timeout=15000)
    page.locator(FAB).click()
    expect(page.locator(DOCK)).to_be_visible(timeout=MOUNT_BUDGET_MS)
    assert _strip_width(page) == w_mid, "reload lost the user's own width"
    # Double-click reset CLEARS the bucket (factory default may move later;
    # rewriting today's default into it would pin it forever). The reopen
    # path skipped the settle the initial open gets, so wait out the slide-in
    # before aiming the double-click (see _wait_strip_settled).
    _wait_strip_settled(page)
    box = page.locator(STRIP).bounding_box()
    page.mouse.dblclick(box["x"] + 2, box["y"] + box["height"] / 2)
    page.wait_for_timeout(300)
    assert _bucket(page, "tp_chat_dock_width:") is None
    assert_no_errors(collectors, "drag-abort drift")


def test_dock_lost_release_recovers_on_first_ghost_move(page, collectors):
    _open_dock(page)
    box = page.locator(STRIP).bounding_box()
    x, y = box["x"] + 2, box["y"] + box["height"] / 2
    page.mouse.move(x, y)
    page.mouse.down()
    page.mouse.move(x - 60, y, steps=4)
    page.wait_for_timeout(200)
    w_mid = _strip_width(page)
    # The release never arrives (dropped outside the window / alt+tab): the
    # first unpressed move must END the session instead of resizing further.
    page.evaluate(
        "([gx, gy]) => window.dispatchEvent(new PointerEvent('pointermove',"
        " {bubbles: true, clientX: gx, clientY: gy, pointerId: 1,"
        " isPrimary: true, pointerType: 'mouse', button: 0, buttons: 0}))",
        [10, 300])
    page.mouse.move(500, 500, steps=5)  # more unpressed travel afterwards
    page.wait_for_timeout(300)
    assert _strip_width(page) == w_mid, "width kept drifting after the lost release"
    page.mouse.up()
    assert_no_errors(collectors, "drag-abort drift")


def test_fab_drag_cancel_snaps_back_and_ignores_ghosts(page, collectors):
    inject_token(page)
    page.goto(f"{BASE_URL}/#/dashboard", wait_until="domcontentloaded")
    expect(page.locator(FAB)).to_be_visible(timeout=15000)
    p0 = page.locator(FAB).bounding_box()
    x, y = p0["x"] + p0["width"] / 2, p0["y"] + p0["height"] / 2
    page.mouse.move(x, y)
    page.mouse.down()
    page.mouse.move(x - 200, y - 120, steps=6)  # well past the drag threshold
    page.wait_for_timeout(150)
    _cancel_at(page, x - 200, y - 120)
    page.wait_for_timeout(250)
    p = page.locator(FAB).bounding_box()
    assert abs(p["x"] - p0["x"]) < 2 and abs(p["y"] - p0["y"]) < 2, \
        "a cancelled bubble drag must snap back to the committed slot"
    # Fresh context starts with no saved slot: a cancelled drag must NOT
    # persist anything (the ghost mid-drag value never reaches the bucket).
    assert _bucket(page, "tp_chat_fab:") is None
    # A stray release must neither commit a position nor open the dock
    # (a cancel is never the click door), and later hover travel must not move it.
    page.mouse.up()
    page.mouse.move(300, 200, steps=6)
    page.mouse.move(1200, 700, steps=6)
    page.wait_for_timeout(400)
    expect(page.locator(DOCK)).not_to_be_visible()
    p = page.locator(FAB).bounding_box()
    assert abs(p["x"] - p0["x"]) < 2 and abs(p["y"] - p0["y"]) < 2, \
        "ghost moves relocated the bubble after a cancelled drag"
    assert _bucket(page, "tp_chat_fab:") is None
    assert_no_errors(collectors, "drag-abort drift")
