# -*- coding: utf-8 -*-
"""
R81 phantom-dialog-scrollbar gate (11-29 user report, site-wide).

Symptom: the upload-contract dialog showed a vertical scrollbar while holding
three fields. Mechanism: `.file-upload-drop-host` bled `margin: -10px` out of
the body box while theme.scss keeps `.el-dialog__body { overflow-y: auto }` on
every dialog — the spill rendered as a permanent scrollbar (and clipped the
top of the drop frame).

This gate measures the real render (D-group: geometry, not declarations):
  - at a normal desktop viewport a content-fit dialog must have
    scrollHeight == clientHeight and a zero scrollbar gutter;
  - the height-cap escape hatch is proven with a negative control: squeezing
    the viewport under the content makes the dialog hit its 85vh cap and the
    body MUST scroll (a cap branch with no hit case = silent no-op gate, R43).
"""

from conftest import BASE_URL, MOUNT_BUDGET_MS, click_after_mount
from dialog_geometry_probe import footer_stays_pinned, measure_dialog
from playwright.sync_api import expect

BASE = BASE_URL

# every FileUploadDialog consumer surface + the api-inventory door itself
ENTRIES = [
    ("/api-inventory", '[data-test="api-inventory-upload-btn"]', True),
    ("/documents", '[data-test="doc-upload-btn"]', True),
    ("/skill-market", '[data-test="market-import-open"]', False),
    ("/tool-market", '[data-test="tool-market-import-open"]', False),
    ("/plugins", '[data-test="plugin-upload-open"]', False),
]

DIALOG_ANCHOR = '[data-test="file-upload-dialog"]'


def _mk_project(api_client, uniq):
    r = api_client.post("/projects", json={"name": f"R81 gate {uniq[:6]}", "code": f"R81{uniq[:6]}"})
    assert r.json().get("code") == "0", f"project creation failed: {r.text[:300]}"
    return r.json()["data"]


def _cleanup_project(api_client, pid):
    try:
        api_client.delete(f"/projects/{pid}")
    except Exception:
        pass


def _open(page, route, trigger, pid):
    url = f"{BASE}/#{route}"
    if pid is not None:
        url = f"{url}?projectId={pid}"
    page.goto(url, wait_until="domcontentloaded")
    btn = page.locator(trigger).first
    try:
        expect(btn).to_be_visible(timeout=MOUNT_BUDGET_MS)
    except AssertionError:
        # Same transient shape as the pick_project_in_header reload retry (R30
        # precedent): on a loaded machine /me/permissions can still be in
        # flight when the view mounts, so the write-gated button has no door
        # yet. A reload re-reads the now-settled auth store.
        page.reload(wait_until="domcontentloaded")
        expect(btn).to_be_visible(timeout=MOUNT_BUDGET_MS)
    click_after_mount(btn)
    dialog = page.locator('[data-test="file-upload-dialog"]')
    expect(dialog).to_be_visible(timeout=5000)


def test_r81_upload_dialogs_have_no_phantom_scrollbar(logged_in, api_client, uniq, collectors):
    page = logged_in
    pid = _mk_project(api_client, uniq)
    try:
        for route, trigger, needs_pid in ENTRIES:
            _open(page, route, trigger, pid if needs_pid else None)
            m = measure_dialog(page, DIALOG_ANCHOR)
            assert not m["atCap"], f"{route}: dialog already at its height cap; this case only judges the below-cap shape (see the negative control)"
            assert m["scroll"] <= m["client"], (
                f"{route}: vertical overflow while below the height cap (scroll={m['scroll']} > client={m['client']}) = phantom scrollbar"
            )
            assert m["gutter"] == 0, f"{route}: body reserves a {m['gutter']}px scrollbar gutter without any overflow"
            page.keyboard.press("Escape")
            expect(page.locator('[data-test="file-upload-dialog"]')).to_be_hidden(timeout=5000)
    finally:
        _cleanup_project(api_client, pid)


def test_r81_height_cap_scroll_is_legitimate(logged_in, api_client, uniq, collectors):
    """Negative control: below-cap spill is the defect, at-cap scrolling is the
    designed behavior — the cap branch must actually fire on some viewport."""
    page = logged_in
    pid = _mk_project(api_client, uniq)
    try:
        page.set_viewport_size({"width": 1280, "height": 380})
        _open(page, "/api-inventory", ENTRIES[0][1], pid)
        m = measure_dialog(page, DIALOG_ANCHOR)
        assert m["atCap"], f"dialog did not reach the 85vh cap on the squeezed viewport (h={m['dlgH']} cap={m['cap']}); negative control is void"
        assert m["scroll"] > m["client"], "at-cap body must scroll (M7); otherwise the cap spectrum is not covered by this gate"
        # footer must stay visible and fixed while the body scrolls (M7)
        footer_ok = footer_stays_pinned(page, DIALOG_ANCHOR)
        assert footer_ok, "footer pushed out of the viewport while the body scrolls (header/footer must stay fixed)"
        page.keyboard.press("Escape")
    finally:
        page.set_viewport_size({"width": 1600, "height": 900})
        _cleanup_project(api_client, pid)
