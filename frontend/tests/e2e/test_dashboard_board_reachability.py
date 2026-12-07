"""Workbench board reachability, measured in a real browser.

The component contract pins the source shape; this spectrum proves the shipped
dashboard actually delivers it: the journey card foot line clears WCAG AA on
the painted card background, every card in the grid row ends on the same
bottom line, and a long favorite / recent ledger stays windowed behind an
explicit expand door that names how many rows it is hiding.
"""
from playwright.sync_api import expect

from conftest import (
    BASE_URL,
    MOUNT_BUDGET_MS,
    assert_no_errors,
)

# Reads the foot line colour against the background actually painted behind it
# (every translucent layer between the node and the root is blended in order),
# then returns the WCAG 2 contrast ratio per journey card. A card whose colour
# or background cannot be parsed comes back with an error marker instead of a
# ratio, so a blind probe can never read as a pass.
FOOT_CONTRAST_JS = """
() => {
  const parseColor = (value) => {
    const m = String(value || '').match(/rgba?\\(([^)]+)\\)/);
    if (!m) return null;
    const parts = m[1].split(/[\\s,/]+/).filter((x) => x.length > 0).map(Number);
    if (parts.length < 3) return null;
    return {
      r: parts[0], g: parts[1], b: parts[2],
      a: parts.length > 3 ? parts[3] : 1,
    };
  };
  const channel = (v) => {
    const s = v / 255;
    return s <= 0.045 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
  };
  const luminance = (c) => 0.2126 * channel(c.r) + 0.7152 * channel(c.g) + 0.0722 * channel(c.b);
  const over = (fg, bg) => ({
    r: fg.r * fg.a + bg.r * (1 - fg.a),
    g: fg.g * fg.a + bg.g * (1 - fg.a),
    b: fg.b * fg.a + bg.b * (1 - fg.a),
    a: 1,
  });
  const paintedBackground = (el) => {
    const layers = [];
    let node = el;
    while (node) {
      const c = parseColor(getComputedStyle(node).backgroundColor);
      if (c && c.a > 0) layers.push(c);
      node = node.parentElement;
    }
    if (layers.length === 0) return null;
    let out = layers[layers.length - 1];
    for (let i = layers.length - 2; i >= 0; i -= 1) out = over(layers[i], out);
    return out.a >= 1 ? out : over(out, { r: 0, g: 0, b: 0, a: 1 });
  };
  const results = [];
  document.querySelectorAll('[data-test^="journey-card-"]').forEach((card) => {
    const foot = card.querySelector('.journey-card-foot');
    const name = card.getAttribute('data-test');
    if (!foot) {
      results.push({ name, error: 'foot line absent' });
      return;
    }
    const fg = parseColor(getComputedStyle(foot).color);
    const bg = paintedBackground(foot);
    if (!fg || !bg) {
      results.push({ name, error: 'colour unreadable' });
      return;
    }
    const l1 = luminance(fg);
    const l2 = luminance(bg);
    results.push({ name, ratio: (Math.max(l1, l2) + 0.05) / (Math.min(l1, l2) + 0.05) });
  });
  return results;
}
"""


def _goto_dashboard(page):
    page.goto(f"{BASE_URL}/#/dashboard", wait_until="domcontentloaded")
    expect(page.locator('[data-test="journey-cards-row"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)


def test_journey_foot_contrast_and_card_bottom_alignment(logged_in, collectors):
    """Journey cards: foot line readable at AA, and one shared bottom line."""
    page = logged_in
    _goto_dashboard(page)

    cards = page.locator('[data-test^="journey-card-"]')
    expect(cards).not_to_have_count(0, timeout=MOUNT_BUDGET_MS)
    card_count = cards.count()
    assert card_count >= 3, f"expected a grid of journey cards, measured {card_count}"

    measured = page.evaluate(FOOT_CONTRAST_JS)
    assert len(measured) == card_count, (
        f"contrast probe walked {len(measured)} cards but the page renders {card_count}"
    )
    blind = [m for m in measured if "error" in m]
    assert not blind, f"contrast probe could not read these cards: {blind}"
    weak = [(m["name"], round(m["ratio"], 2)) for m in measured if m["ratio"] < 4.5]
    assert not weak, f"journey foot lines below the WCAG AA bar 4.5: {weak}"

    bottoms = {}
    for i in range(card_count):
        card_box = cards.nth(i).bounding_box()
        assert card_box, f"card {i} reported no geometry"
        block = cards.nth(i).locator(".journey-card-bottom")
        expect(block).to_be_visible(timeout=MOUNT_BUDGET_MS)
        box = block.bounding_box()
        assert box, f"card {i} bottom block reported no geometry"
        # The grid wraps into rows; cards only owe alignment to their own row,
        # and one row shares a single top edge, so the rounded top is the key.
        row_key = round(card_box["y"])
        bottoms.setdefault(row_key, []).append((round(box["y"] + box["height"], 1),
                                                round(card_box["height"], 1)))
    for row_key, measures in sorted(bottoms.items()):
        assert len(measures) >= 2, f"grid row at y={row_key} holds a single card: {measures}"
        ends = [m[0] for m in measures]
        heights = [m[1] for m in measures]
        assert max(ends) - min(ends) <= 2.0, (
            f"cards in the grid row at y={row_key} do not end on one line: {ends}"
        )
        assert max(heights) - min(heights) <= 2.0, (
            f"card heights drift inside the grid row at y={row_key}: {heights}"
        )

    assert_no_errors(collectors, "journey foot contrast and bottom alignment")


def test_favorite_and_recent_ledgers_window_behind_named_doors(
    logged_in, collectors, api_client, uniq
):
    """Long favorite / recent ledgers: capped rows plus an expand door that
    names the hidden count, and collapses back in place."""
    page = logged_in
    r = api_client.post("/projects", json={
        "name": f"BoardWindow {uniq}", "code": f"BW{uniq[:7]}", "description": "board windowing",
    })
    assert r.status_code == 200, r.text
    payload = r.json()["data"]
    pid = payload["id"] if isinstance(payload, dict) else payload

    case_ids = []
    for i in range(1, 10):
        r = api_client.post("/cases", json={
            "projectId": pid,
            "title": f"Board window case {uniq}-{i}",
            "precondition": "none",
            "expectedResult": "as specified",
            "priority": 2,
            "confidence": 2,
            "endType": "web",
            "phase": 1,
            "source": 2,
            "status": 1,
            "steps": [{"stepNo": 1, "description": "open the board", "isAssert": 1}],
        })
        assert r.status_code == 200, r.text
        body = r.json()["data"]
        case_ids.append(body["id"] if isinstance(body, dict) else body)
    assert len(case_ids) == 9, f"seeded {len(case_ids)} cases, the door cap assumes 9"

    try:
        for cid in case_ids:
            r = api_client.put(f"/favorites/case/{cid}")
            assert r.status_code == 200, r.text

        # Seed the recent ledger through the module the panel itself reads, so
        # the spec never hardcodes a storage key and recordVisit is exercised.
        seeded = page.evaluate(
            """async () => {
              const mod = await import('/src/composables/useRecentVisits.ts');
              for (let i = 1; i <= 9; i += 1) {
                mod.recordVisit('case', 100000000 + i, 'Recent board entry ' + i);
              }
              return mod.getRecentVisits().length;
            }"""
        )
        assert seeded == 9, f"recent ledger kept only {seeded} of 9 recorded visits"
        # A same-URL goto is a fragment navigation the browser may swallow, and
        # both panels only read their sources on mount — force a real reload.
        page.reload(wait_until="domcontentloaded")
        expect(page.locator('[data-test="favorite-section"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)

        fav_rows = page.locator('[data-test="favorite-item"]')
        expect(fav_rows).to_have_count(8, timeout=MOUNT_BUDGET_MS)
        fav_door = page.locator('[data-test="favorite-more"]')
        expect(fav_door).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(fav_door).to_contain_text("1")
        collapsed_label = fav_door.inner_text()

        fav_door.click()
        expect(fav_rows).to_have_count(9, timeout=MOUNT_BUDGET_MS)
        expect(fav_door).not_to_have_text(collapsed_label, timeout=MOUNT_BUDGET_MS)

        fav_door.click()
        expect(fav_rows).to_have_count(8, timeout=MOUNT_BUDGET_MS)
        expect(fav_door).to_have_text(collapsed_label, timeout=MOUNT_BUDGET_MS)

        recent_rows = page.locator('[data-test="recent-item"]')
        expect(recent_rows).to_have_count(8, timeout=MOUNT_BUDGET_MS)
        recent_door = page.locator('[data-test="recent-more"]')
        expect(recent_door).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(recent_door).to_contain_text("1")
        recent_collapsed_label = recent_door.inner_text()

        recent_door.click()
        expect(recent_rows).to_have_count(9, timeout=MOUNT_BUDGET_MS)
        expect(recent_door).not_to_have_text(recent_collapsed_label, timeout=MOUNT_BUDGET_MS)

        recent_door.click()
        expect(recent_rows).to_have_count(8, timeout=MOUNT_BUDGET_MS)
        expect(recent_door).to_have_text(recent_collapsed_label, timeout=MOUNT_BUDGET_MS)

        assert_no_errors(collectors, "favorite and recent ledgers window behind doors")
    finally:
        for cid in case_ids:
            api_client.delete(f"/favorites/case/{cid}")
        api_client.delete(f"/projects/{pid}/purge?force=true")
