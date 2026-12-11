# -*- coding: utf-8 -*-
"""R81 zero-phantom-scrollbar gate for the multi-file document upload dialog.

The batch upload shape (multiple selection + selected-file echo list) extends
the shared FileUploadDialog body with data-driven height. This gate measures
the real render on the document management page:

  - at a standard desktop viewport, with several files selected, a content-fit
    dialog must show no vertical scrollbar and no reserved gutter;
  - the height-cap branch is proven with a negative control: a squeezed
    viewport must drive the body into legitimate internal scrolling with the
    footer pinned (a cap branch with no hit case = silent no-op gate, R43).

The run also writes vision-scoring screenshots (list page + open dialog with
the selection echo) into the agent scratch dir for the five-dimension layout
review that closes the frontend package.
"""

import os

from dialog_geometry_probe import footer_stays_pinned, measure_dialog
from playwright.sync_api import expect

from conftest import BASE_URL, MOUNT_BUDGET_MS, click_after_mount

SHOT_DIR = os.environ.get(
    "TP_R81_SHOT_DIR",
    os.path.expanduser("~/.hermes/cache/scratch/t18-shots"),
)

TRIGGER = '[data-test="doc-upload-btn"]'
DIALOG = '[data-test="file-upload-dialog"]'

DIALOG_ANCHOR = '[data-test="file-upload-dialog"]'

FILE_NAMES = [
    "spec-alpha.md",
    "spec-beta.md",
    "mockup-one.png",
    "mockup-two.png",
    "notes-three.md",
    "sketch-four.png",
]


def _mk_files(tmp_path):
    os.makedirs(SHOT_DIR, exist_ok=True)
    paths = []
    for name in FILE_NAMES:
        p = os.path.join(tmp_path, name)
        with open(p, "w", encoding="utf-8") as fh:
            fh.write("# " + name + "\n\nBatch upload fixture body.\n" if name.endswith(".md") else "PNG-FIXTURE")
        paths.append(p)
    return paths


def _open_upload(page, pid):
    page.goto(f"{BASE_URL}/#/documents?projectId={pid}", wait_until="domcontentloaded")
    btn = page.locator(TRIGGER).first
    try:
        expect(btn).to_be_visible(timeout=MOUNT_BUDGET_MS)
    except AssertionError:
        page.reload(wait_until="domcontentloaded")
        expect(btn).to_be_visible(timeout=MOUNT_BUDGET_MS)
    click_after_mount(btn)
    expect(page.locator(DIALOG)).to_be_visible(timeout=5000)


def _mk_project(api_client, uniq):
    r = api_client.post("/projects", json={"name": f"R81 batch {uniq[:6]}", "code": f"R81B{uniq[:6]}"})
    # the shared response envelope serializes code as the string "0"
    assert str(r.json().get("code")) == "0", f"project creation failed: {r.text[:300]}"
    return r.json()["data"]


def _cleanup_project(api_client, pid):
    try:
        api_client.delete(f"/projects/{pid}")
    except Exception:
        pass


def test_batch_selection_keeps_dialog_scrollbar_free(logged_in, api_client, uniq, collectors, tmp_path):
    """Below the height cap the selected-file echo must not introduce a
    phantom scrollbar or a reserved gutter (R81 symptom definition)."""
    page = logged_in
    page.set_viewport_size({"width": 1600, "height": 900})
    pid = _mk_project(api_client, uniq)
    try:
        _open_upload(page, pid)
        page.locator(f'{DIALOG} input[type="file"]').first.set_input_files(_mk_files(str(tmp_path)))
        echo = page.locator(DIALOG).get_by_text(FILE_NAMES[0], exact=False)
        expect(echo.first).to_be_visible(timeout=5000)
        page.locator(DIALOG).screenshot(path=os.path.join(SHOT_DIR, "t18-dialog-batch.png"))
        m = measure_dialog(page, DIALOG)
        # The dialog clamps at its 85vh cap; the design intent is that the
        # visible scrollbar appears if and only if the body actually overflows.
        # A gutter with no overflow (phantom) or overflow with no way to scroll
        # are both defects; scrolling while pinned at the cap is the designed
        # M7 shape and is proven mandatory by the negative control below.
        assert m["dlgH"] <= m["cap"] + 1, (
            f"dialog grows past its height cap (h={m['dlgH']} cap={m['cap']}) instead of clamping"
        )
        if not m["atCap"]:
            assert m["scroll"] <= m["client"], (
                f"vertical overflow while below the height cap (scroll={m['scroll']} > client={m['client']}) = phantom scrollbar"
            )
            assert m["gutter"] == 0, f"body reserves a {m['gutter']}px scrollbar gutter without any overflow"
        else:
            assert m["scroll"] > m["client"], (
                f"dialog pinned at the height cap but the body cannot scroll (scroll={m['scroll']} client={m['client']}) = clipped content"
            )
        page.keyboard.press("Escape")
        expect(page.locator(DIALOG)).to_be_hidden(timeout=5000)
        page.screenshot(path=os.path.join(SHOT_DIR, "t18-document-list.png"))
    finally:
        _cleanup_project(api_client, pid)


def test_batch_selection_cap_scroll_is_legitimate(logged_in, api_client, uniq, collectors, tmp_path):
    """Negative control: on a squeezed viewport the same selection must hit
    the 85vh cap and the body MUST scroll while the footer stays pinned."""
    page = logged_in
    page.set_viewport_size({"width": 1280, "height": 380})
    pid = _mk_project(api_client, uniq)
    try:
        _open_upload(page, pid)
        page.locator(f'{DIALOG} input[type="file"]').first.set_input_files(_mk_files(str(tmp_path)))
        m = measure_dialog(page, DIALOG)
        assert m["atCap"], (
            f"dialog did not reach the height cap on the squeezed viewport (h={m['dlgH']} cap={m['cap']}); "
            "negative control is void"
        )
        assert m["scroll"] > m["client"], "at-cap body must scroll (M7); the cap branch is otherwise untested"
        footer_ok = footer_stays_pinned(page, DIALOG)
        assert footer_ok, "footer pushed out of the viewport while the body scrolls (header/footer must stay fixed)"
        page.keyboard.press("Escape")
    finally:
        _cleanup_project(api_client, pid)
