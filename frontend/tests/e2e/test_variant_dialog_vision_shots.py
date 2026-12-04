# -*- coding: utf-8 -*-
"""Vision/UX capture window for the variant-expansion dialogs.

Faces captured per theme:
  - wizard-sealed: the wizard after the accepted submit, with the batch id
    badge and the sealed tail visible on screen (the posture the user sees
    at the moment of hand-off);
  - ledger-open: the batch ledger with at least one own row (worst-size
    posture: the seeded set carries 32 samples).

Everything heavy is reused, never copied (R40): fixtures come from the
doors spectrum module, the geometry numbers come from the shared
dialog_geometry_probe so the R81 record and the passing gate read the
same source, and the settle-guarded capture comes from vision_rig.

The window also writes one geometry sidecar per face
(<prefix>-<name>-geo.json) with the measure_dialog numbers, and purges
its own batches through the tested rollback door before the seeded
project is deleted (R37: fixture-built rows leave with the fixture).
"""
import json
import os
import sys

_HERE = os.path.dirname(os.path.abspath(__file__))
for _p in (os.path.normpath(os.path.join(_HERE, "..", "..", "..", "scripts")), _HERE):
    if _p not in sys.path:
        sys.path.insert(0, _p)

import pytest

import vision_rig  # noqa: E402
from vision_rect_facts import facts_js  # noqa: E402
from conftest import purge_project  # noqa: E402
from dialog_geometry_probe import measure_dialog  # noqa: E402
from test_variant_expansion_doors_spectrum import (  # noqa: E402
    LEDGER,
    WIZARD,
    _close_wizard,
    _open_wizard,
    _publish_set,
    _seed_project,
    _submit_and_seal,
)
from r81_doors_shared import expect  # noqa: E402

pytestmark = pytest.mark.timeout(900)

OUT = os.path.expanduser("~/.hermes/cache/ux-audit/variant-dialog")
CDP_PORT = int(os.environ.get("TP_VARIANTVISION_CDP", "9352"))
BATCHES_BTN = '[data-test="evalset-variant-batches-btn"]'

# Rect/label sources for the scoring sidecar: DOM facts the vision
# assertions must be checked against (anti-hallucination rule of the
# rubric: every "what/where" claim returns to these numbers).
_FACTS_JS = facts_js(
    [("dialog", '.el-dialog:not([style*="display: none"])'),
     ("footer", ".el-dialog__footer"),
     ("badge", '[data-test="variant-batch-id"]'),
     ("sealed", '[data-test="variant-tail-sealed"]')],
    include_text=True,
    tail_js="""
  const rows = document.querySelectorAll(
    '[data-test="variant-batches-dialog"] tbody tr.el-table__row');
  rects.ledgerRowCount = rows.length;
  const labels = [...document.querySelectorAll(
    '.el-dialog:not([style*="display: none"]) .el-button')];
  rects.footerButtons = labels
    .filter(b => b.closest('.el-dialog__footer'))
    .map(b => (b.innerText || '').trim()).filter(Boolean);
  rects.pageUrl = location.href;""")


def _face(page, prefix, name, dialog):
    path = vision_rig.capture_face(page, OUT, prefix, name, dialog=dialog)
    facts = page.evaluate(_FACTS_JS)
    facts["geometry"] = measure_dialog(page, dialog)
    facts["frame_health"] = vision_rig.frame_health(path)
    with open(os.path.join(OUT, f"{prefix}-{name}-geo.json"), "w",
              encoding="utf-8") as fh:
        json.dump(facts, fh, ensure_ascii=False, indent=1)
    print(f"[vision] face={prefix}-{name} rows={facts.get('ledgerRowCount')} "
          f"atCap={facts['geometry']['atCap']} url={facts.get('pageUrl')}")
    return path


def _seal_with_diag(page, api):
    """Delegate to the shared spectrum door; when the submit stays disabled
    (the only failure this window has hit), print the guard sentence so the
    red is self-attributing instead of a bare aria snapshot."""
    try:
        return _submit_and_seal(page, api)
    except Exception as exc:
        guard = page.locator('[data-test="variant-submit-guard"]')
        hint = guard.inner_text() if guard.count() else "<no guard rendered>"
        print(f"[diag] seal failed url={page.url} "
              f"guard='{hint}' err={exc.__class__.__name__}: {str(exc)[:200]}")
        raise


def _drive_faces(page, fx, *, themes=("dark", "light"), with_gate=False):
    """Walk the two postures per theme; return (shots, gate_rcs).

    Each theme pass submits one batch (the sealed badge only exists on the
    live submit path), opens the ledger for the open-book face, then rolls
    its own batches back through the tested row-level door, so the window
    never leaves rows behind (R37/R57)."""
    api, (pid, set_name, project_name) = fx
    shots, gate_rcs, batches = [], [], []
    for theme in themes:
        vision_rig.set_theme(page, theme)
        # Prime on a different route: if the app is already mounted on the
        # bare evalset URL, the deep-link below is a hash-only change and
        # the list view's onMounted (the only place the setName query is
        # read) never re-runs, leaving the guard on "select a set name".
        vision_rig.open_route(page, "/#/judge/report")
        _open_wizard(page, set_name, project_name)
        batches.append(_seal_with_diag(page, api))
        tag = f"variant-dialog-{theme}"
        if with_gate:
            # The UX gate measures the live posture over CDP; the sealed
            # wizard is on screen right here.
            rc, verdict = vision_rig.run_ux_gate(
                CDP_PORT, f"{OUT}/{tag}-wizard-sealed-ux.json")
            print(f"[ux] face={tag}-wizard-sealed rc={rc} {verdict}")
            gate_rcs.append(rc)
        shots.append(_face(page, tag, "wizard-sealed", WIZARD))
        _close_wizard(page)
        page.locator(BATCHES_BTN).click()
        expect(page.locator(LEDGER)).to_be_visible(timeout=8000)
        if with_gate:
            rc, verdict = vision_rig.run_ux_gate(
                CDP_PORT, f"{OUT}/{tag}-ledger-open-ux.json")
            print(f"[ux] face={tag}-ledger-open rc={rc} {verdict}")
            gate_rcs.append(rc)
        shots.append(_face(page, tag, "ledger-open", LEDGER))
        page.keyboard.press("Escape")
    # Roll every batch this pass produced, through the tested door.
    page.locator(BATCHES_BTN).click()
    expect(page.locator(LEDGER)).to_be_visible(timeout=8000)
    for batch_id in batches:
        # A batch spans every version carrying it, so several rows share the
        # batch id; buttons are keyed batch+version. Roll through the first
        # row and wait until the whole batch leaves the ledger (core delete
        # is batch-scoped across versions).
        rem = page.locator(f'[data-test^="variant-batch-remove-{batch_id}"]')
        expect(rem.first).to_be_visible(timeout=8000)
        rem.first.click()
        box = page.locator(".el-message-box")
        expect(box).to_be_visible(timeout=8000)
        box.locator(".el-button--primary").click()
        expect(page.locator(
            f'[data-test^="variant-batch-remove-{batch_id}"]')).to_have_count(
            0, timeout=15000)
    page.keyboard.press("Escape")
    print(f"[vision] PASS_DONE themes={list(themes)} shots={len(shots)} "
          f"rolled_back={len(batches)}")
    if with_gate:
        reds = sum(1 for c in gate_rcs if c != 0)
        print(f"[ux] UX_REDS={reds} of {len(gate_rcs)} runs")
        assert reds == 0, f"experience gate red in {reds} postures (see {OUT})"
    return shots, gate_rcs


def drive_vision(page, fx):
    shots, _ = _drive_faces(page, fx)
    assert len(shots) == 4, f"expected 4 faces, got {len(shots)}"
    print(f"[vision] SHOTS_DONE={len(shots)}")


def drive_ux(page, fx):
    # One theme is enough for the geometry gate (targets are theme-agnostic).
    _, gate_rcs = _drive_faces(page, fx, themes=("dark",), with_gate=True)
    assert len(gate_rcs) == 2, f"expected 2 gate runs, got {len(gate_rcs)}"


def _seed():
    import uuid
    api = vision_rig.conftest_client(delete_timeout=60)
    # Same id form as the conftest uniq fixture (uuid4 hex prefix).
    uniq = uuid.uuid4().hex
    # The project create endpoint returns the numeric id in data; the name
    # is deterministic from the uniq, so rebuild it instead of reading a key.
    pid = _seed_project(api, uniq)
    set_name = f"vx-shot-{uniq[:8]}"
    _publish_set(api, set_name, 32)
    return api, (pid, set_name, f"VX {uniq[:8]}")


def _purge(fx):
    api, (pid, set_name, _) = fx
    try:
        purge_project(api, pid)
        print(f"[cleanup] project={pid} set={set_name} purged")
    except Exception as exc:
        print(f"[cleanup] purge door failed: {exc}")


def test_variant_dialog_vision_and_ux_capture():
    os.makedirs(OUT, exist_ok=True)
    saved = list(sys.argv)
    try:
        for mode in ("vision", "ux"):
            sys.argv = ["variant-dialog-capture", mode]
            vision_rig.run_capture_modes(
                out_dir=OUT, cdp_port=CDP_PORT, seed=_seed, purge=_purge,
                drivers={"vision": drive_vision, "ux": drive_ux})
    finally:
        sys.argv = saved
    print(f"[capture] DONE out={OUT}")
