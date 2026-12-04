# -*- coding: utf-8 -*-
"""Variant-expansion doors spectrum on the evaluation-set page.

Covers the whole accepted journey behind the new doors:
  - strategy door: a closed model-driven row stays visible but unselectable
    and its hint names the very configuration key (R32/R63 guidance);
  - requirement source warns that drafted answers need a human review
    instead of being silently accepted;
  - submit -> tail window follow -> sealed badge -> batch ledger row;
  - row-level replay door + one-click exact rollback really drops the
    produced rows from the set (lineage count decreases);
  - R81 dialog geometry for both new dialogs (a below-cap dialog must not
    show a phantom scrollbar; the cap branch is proven by a negative
    control on a squeezed viewport, R43 hit-case discipline).

Fixtures ride the worst-size posture (S group): the seeded set holds 32
samples so the ledger and the tables are exercised at a realistic scale.
"""
import re

import pytest

from conftest import (  # noqa: F401
    _set_sys_config_value,
    get_sys_config_value,
    pick_project_in_header,
)
from dialog_geometry_probe import footer_stays_pinned, measure_dialog
from r81_doors_shared import (  # noqa: F401
    BASE_URL,
    assert_dialog_zero_phantom_scrollbar,
    assert_no_errors,
    expect,
    open_page,
)

pytestmark = pytest.mark.timeout(300)

WIZARD = '[data-test="variant-wizard-dialog"]'
LEDGER = '[data-test="variant-batches-dialog"]'
CLOSED_KEY = "ai.judge.variant.multi-language.enabled"


def _seed_project(api_client, uniq):
    r = api_client.post("/projects", json={"name": f"VX {uniq[:8]}", "code": f"VX{uniq[:8]}"})
    assert r.json().get("code") == "0", f"project seed failed: {r.text[:300]}"
    return r.json()["data"]


def _publish_set(api_client, set_name, n):
    samples = [
        {
            "input": f"Check order {100 + i} of the checkout module returns status 200 "
                     f"within {20 + i} seconds",
            "expected": f"status 200, elapsed below {20 + i} seconds",
            "referenceDocs": [],
            "source": "manual",
            "sensitive": 0,
        }
        for i in range(n)
    ]
    r = api_client.post("/eval-sets/publish", json={"setName": set_name, "samples": samples})
    assert r.json().get("code") == "0", f"eval-set seed failed: {r.text[:300]}"


def _ledger_rows(api_client):
    r = api_client.get("/eval-sets/variant-batches")
    assert r.json().get("code") == "0", f"ledger read failed: {r.text[:300]}"
    return r.json()["data"]


def _open_wizard(page, set_name, project_name=None):
    """Deep-link the page with the seeded set pinned (page-state URL, R22):
    the name dropdown lists sets seen in judge-run history, so a fresh
    published set reaches the wizard through the query params. The header
    project context lands first (R30: the header is the only project
    switch, and the submit guard needs a resolved project selection before the dialog
    can open its doors)."""
    open_page(page, f"judge/evalset?setName={set_name}&version=1", "judge-evalset-page")
    if project_name:
        pick_project_in_header(page, project_name)
    page.locator('[data-test="evalset-variant-btn"]').click()
    expect(page.locator(WIZARD)).to_be_visible(timeout=8000)


def _close_wizard(page):
    """Dismiss the wizard so page-level doors stop being intercepted by
    the modal overlay."""
    page.keyboard.press("Escape")
    expect(page.locator(WIZARD)).to_be_hidden(timeout=5000)


def _pick_strategy(page, code):
    page.locator('[data-test="variant-strategy-select"]').click()
    row = page.locator(f'[data-test="variant-strategy-{code}"]').first
    expect(row).to_be_visible(timeout=8000)
    row.click()
    page.keyboard.press("Escape")


def _submit_and_seal(page, api_client):
    """Submit 10 case-variant expansions and follow the tail to its seal."""
    _pick_strategy(page, "case-variant")
    cnt = page.locator('[data-test="variant-count-input"] input')
    cnt.click()
    cnt.fill("10")
    submit = page.locator('[data-test="variant-submit-btn"]')
    expect(submit).to_be_enabled(timeout=5000)
    submit.click()
    badge = page.locator('[data-test="variant-batch-id"]')
    expect(badge).to_be_visible(timeout=30000)
    # The badge renders the human acceptance sentence that names the batch
    # id (R63 requires the object to be pointed out), so the fixture must
    # extract the id token instead of comparing the whole sentence.
    badge_text = badge.inner_text().strip()
    id_match = re.search(r"vb-[0-9a-f]{4,}", badge_text)
    assert id_match, f"the accepted batch id anchor rendered no id token: {badge_text!r}"
    batch_id = id_match.group(0)
    expect(page.locator('[data-test="variant-tail-sealed"]')).to_be_visible(timeout=120000)
    return batch_id


def _set_sample_total(api_client, set_name):
    r = api_client.get("/eval-sets/evalsets")
    assert r.json().get("code") == "0", f"version list read failed: {r.text[:300]}"
    versions = [v["version"] for v in r.json()["data"] if v.get("setName") == set_name]
    if not versions:
        return 0
    top = max(versions)
    s = api_client.get("/eval-sets/samples", params={"setName": set_name, "version": top})
    assert s.json().get("code") == "0", f"samples read failed: {s.text[:300]}"
    return len(s.json()["data"])


def test_variant_doors_and_lineage_journey(logged_in, api_client, uniq, collectors):
    """Closed door names its key; the accepted journey reaches the ledger and
    the row-level rollback really drops the produced samples."""
    page = logged_in
    pid = _seed_project(api_client, uniq)
    set_name = f"vx-set-{uniq[:8]}"
    _publish_set(api_client, set_name, 32)
    before = _set_sample_total(api_client, set_name)
    assert before >= 32, f"worst-size seed did not land (total={before})"
    original = get_sys_config_value(CLOSED_KEY)
    assert original is not None, f"catalog switch key {CLOSED_KEY} is not seeded"
    try:
        _set_sys_config_value(CLOSED_KEY, "0")
        _open_wizard(page, set_name, f"VX {uniq[:8]}")
        # Door: the closed model-driven row is visible, unselectable, and its
        # on-screen hint carries the literal parameter key (three-element).
        page.locator('[data-test="variant-strategy-select"]').click()
        closed = page.locator('[data-test="variant-strategy-multi-language"]').first
        expect(closed).to_be_visible(timeout=8000)
        hint = page.locator('[data-test="variant-strategy-off-hint"]').first
        expect(hint).to_be_visible(timeout=8000)
        assert CLOSED_KEY in hint.inner_text(), (
            f"closed-row hint must name the key {CLOSED_KEY}, got: {hint.inner_text()!r}"
        )
        closed.click()
        page.keyboard.press("Escape")
        # Clicking the closed row must select nothing: the submit guard
        # (zero strategies) stays on screen with its guidance text.
        expect(page.locator('[data-test="variant-submit-guard"]')).to_be_visible(timeout=5000)

        batch_id = _submit_and_seal(page, api_client)
        after_expand = _set_sample_total(api_client, set_name)
        assert after_expand > before, (
            f"expansion produced no rows in the set (before={before}, after={after_expand})"
        )
        rows = _ledger_rows(api_client)
        mine = [r for r in rows if r["genBatch"] == batch_id]
        assert mine and mine[0]["sampleCount"] >= 1, (
            f"ledger missing the accepted batch {batch_id}: {rows}"
        )

        # Replay door: the row-level tail opens the same window shape.
        _close_wizard(page)
        page.locator('[data-test="evalset-variant-batches-btn"]').click()
        expect(page.locator(LEDGER)).to_be_visible(timeout=8000)
        page.locator(f'[data-test^="variant-batch-tail-{batch_id}"]').first.click()
        expect(page.locator('[data-test="variant-batches-tail-dialog"]')).to_be_visible(timeout=8000)
        page.keyboard.press("Escape")

        # Rollback door: named confirm, then the ledger rows and the produced
        # samples both disappear (exact lineage removal across every version
        # carrying the batch, never a set rebuild).
        page.locator(f'[data-test^="variant-batch-remove-{batch_id}"]').first.click()
        box = page.locator(".el-message-box")
        expect(box).to_be_visible(timeout=8000)
        assert batch_id in box.inner_text(), (
            f"rollback confirm must name the batch object, got: {box.inner_text()!r}"
        )
        box.locator(".el-button--primary").click()
        expect(page.locator(f'[data-test^="variant-batch-remove-{batch_id}"]')).to_have_count(0, timeout=15000)
        page.keyboard.press("Escape")
        assert batch_id not in [r["genBatch"] for r in _ledger_rows(api_client)]
        after_remove = _set_sample_total(api_client, set_name)
        assert after_remove < after_expand, (
            f"rollback did not drop produced rows (expand={after_expand}, remove={after_remove})"
        )
        assert_no_errors(collectors, "variant doors journey")
    finally:
        _set_sys_config_value(CLOSED_KEY, original)
        try:
            api_client.delete(f"/projects/{pid}")
        except Exception:
            pass


def test_requirement_source_warns_about_draft_answers(logged_in, api_client, uniq, collectors):
    """Switching the source to requirements must show the review warning
    instead of silently accepting model-drafted answers."""
    page = logged_in
    pid = _seed_project(api_client, uniq)
    set_name = f"vx-warn-{uniq[:8]}"
    _publish_set(api_client, set_name, 3)
    try:
        _open_wizard(page, set_name)
        radios = page.locator('[data-test="variant-source-radio"] label')
        expect(radios).to_have_count(2, timeout=5000)
        radios.nth(1).click()
        expect(page.locator('[data-test="variant-draft-hint"]')).to_be_visible(timeout=5000)
        assert_no_errors(collectors, "variant requirement-source hint")
    finally:
        try:
            api_client.delete(f"/projects/{pid}")
        except Exception:
            pass


def test_variant_dialogs_below_cap_have_no_phantom_scrollbar(
        logged_in, api_client, uniq, collectors):
    """Both new dialogs below the height cap render without a scrollbar."""
    page = logged_in
    pid = _seed_project(api_client, uniq)
    set_name = f"vx-geom-{uniq[:8]}"
    _publish_set(api_client, set_name, 40)
    try:
        _open_wizard(page, set_name)
        assert_dialog_zero_phantom_scrollbar(page, WIZARD)
        _close_wizard(page)
        page.locator('[data-test="evalset-variant-batches-btn"]').click()
        expect(page.locator(LEDGER)).to_be_visible(timeout=8000)
        assert_dialog_zero_phantom_scrollbar(page, LEDGER)
        page.keyboard.press("Escape")
        assert_no_errors(collectors, "variant dialogs geometry")
    finally:
        try:
            api_client.delete(f"/projects/{pid}")
        except Exception:
            pass


def test_variant_wizard_cap_scroll_is_legitimate(logged_in, api_client, uniq, collectors):
    """Negative control: on a squeezed viewport the wizard reaches its height
    cap and the body MUST scroll (a cap branch with no hit case is a silent
    no-op gate, R43; header/footer stay pinned)."""
    page = logged_in
    pid = _seed_project(api_client, uniq)
    set_name = f"vx-cap-{uniq[:8]}"
    _publish_set(api_client, set_name, 3)
    try:
        page.set_viewport_size({"width": 1280, "height": 380})
        _open_wizard(page, set_name)
        m = measure_dialog(page, WIZARD)
        assert m["atCap"], (
            f"wizard did not reach its height cap on the squeezed viewport "
            f"(h={m['dlgH']} cap={m['cap']}); the control is void"
        )
        assert m["scroll"] > m["client"], "at-cap body must scroll (designed behavior)"
        assert footer_stays_pinned(page, WIZARD), (
            "footer left the viewport while the body scrolls"
        )
        page.keyboard.press("Escape")
    finally:
        page.set_viewport_size({"width": 1600, "height": 900})
        try:
            api_client.delete(f"/projects/{pid}")
        except Exception:
            pass
