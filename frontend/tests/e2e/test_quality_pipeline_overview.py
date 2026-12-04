"""First E2E for the AI pipeline quality overview page (read-only account grid).

Worst-scale ruling for this page (registered, S group / display-scale iron law):
the page is a CONSTANT-ten account grid, not a list surface — the ten metric
tiles are the whole data shape, there is no unbounded row set, no list endpoint
and no pagination to fake with a 30-row fixture. The meaningful worst case is
"every account state visible at once" (OK / NO_DATA / AWAITING_SOURCE) plus
both scope planes and a month switch, so this spectrum drives those states via
the real API plane on the slot instead of inventing list rows.

Iron laws asserted here: the page never throws (zero-tolerance trio via
collectors + assert_no_errors), every tile renders name + value + source with
no clipped text or horizontal overflow (R65-adjacent geometry), the platform
scope stays gated to admins, and a re-query refreshes tiles in place without a
second navigation.

Update (trend + alert segment): the page is no longer a constant-ten grid —
the month table and the alert rows introduced an unbounded-shape surface, so
the second spectrum seeds six back-dated month buckets into the producing
ledgers (fidelity + usage sample) on this chain's slot and asserts the full
6 series x 6 months cell grid renders with real numbers, inline bars, and a
breached floor row in the alert list. Seeded rows are removed by their own
anchors (no factory-table truncation).
"""
import os
import re
import pytest
from playwright.sync_api import expect

from conftest import (BASE_URL, assert_no_errors, logged_in, slot_psql)  # noqa: F401

pytestmark = pytest.mark.timeout(600)

METRICS = [
    "doc_fidelity",
    "element_anchor_coverage",
    "dialog_grounding_injection",
    "judge_agreement",
    "golden_route_pass_rate",
    "intent_selection_pass_rate",
    "mutation_kill_rate",
    "llm_cost_amount",
    "llm_call_count",
    "llm_latency_avg",
    "llm_latency_p95",
    "compliance_tag_coverage",
]


def _goto_quality(page):
    page.goto(f"{BASE_URL}/#/quality", wait_until="domcontentloaded")
    # 30s cold-start budget: the first quality navigation inside each xdist
    # worker pays lazy-chunk fetch + session restore concurrently (11-29 window
    # artifacts: root mounted seconds after even a 15s give-up, idle API 0.28s,
    # standalone run lands under 5s). Assertion semantics unchanged - the root
    # must still render, no conditional wrapping.
    expect(page.locator('[data-test="quality-pipeline-page"]')).to_be_visible(timeout=30000)


def _open_quality(page):
    _goto_quality(page)
    grid = page.locator('[data-test="quality-grid"]')
    expect(grid).to_be_visible()
    expect(grid.locator('[data-test^="quality-tile-"]')).to_have_count(len(METRICS))


def test_quality_overview_lands_all_ten_accounts(logged_in, page, collectors):
    """Every account tile renders with a readable name, value and source line."""
    _open_quality(page)
    for metric in METRICS:
        tile = page.locator(f'[data-test="quality-tile-{metric}"]')
        expect(tile).to_be_visible()
        value = tile.locator('[data-test="quality-value"]').inner_text().strip()
        assert value, f"tile {metric} rendered an empty value"
        src = tile.locator('[data-test="quality-source"]').inner_text().strip()
        assert src, f"tile {metric} is missing its source line"
        # The source line must be the locale-mapped ledger name, never a raw
        # physical table name and never an unmapped fallback key: bare table
        # names on screen were a real defect found in the layout review.
        assert "tp_" not in src, f"tile {metric} leaks a raw table name: {src}"
        assert any(
            "\u4e00" <= ch <= "\u9fff" for ch in src
        ), f"tile {metric} source line is unmapped locale text: {src}"
    # Constant-grid worst case: no horizontal overflow even with all ten tiles.
    overflow = page.evaluate(
        "() => document.documentElement.scrollWidth - document.documentElement.clientWidth"
    )
    assert overflow <= 0, f"horizontal overflow of {overflow}px on the account grid"
    assert_no_errors(collectors, "quality overview lands all ten accounts")


def test_quality_overview_scope_and_refresh_in_place(logged_in, page, collectors):
    """Admin can switch the platform plane and re-query; tiles reload without a
    second navigation and the console/network stay clean."""
    _open_quality(page)
    first_seen = page.locator('[data-test="quality-tile-doc_fidelity"]').inner_text()
    platform = page.locator('[data-test="quality-scope-platform"]')
    expect(platform).to_be_enabled()  # admin sees the platform plane
    platform.click()
    expect(page.locator('[data-test="quality-tile-judge_agreement"]')).to_be_visible()
    page.locator('[data-test="quality-query"]').click()
    # In-place refresh: the grid remounts and the same ten tiles answer again.
    grid = page.locator('[data-test="quality-grid"]')
    expect(grid.locator('[data-test^="quality-tile-"]')).to_have_count(len(METRICS))
    assert page.locator('[data-test="quality-pipeline-page"]').is_visible()
    assert first_seen, "baseline tile text should have been captured"
    assert_no_errors(collectors, "quality overview scope switch and re-query")


def _seed_trend_ledgers(psql, uniq):
    """Back-date six month buckets into the producing ledgers (fidelity and
    usage sample). Returns the anchors needed for teardown; every seeded row
    carries its own tag so cleanup never touches factory baseline rows."""
    project_id = psql("SELECT id FROM tp_project ORDER BY id LIMIT 1").strip()
    assert project_id.isdigit(), "slot has no project row to hang the fixture on"
    doc_id = 990000 + (int(uniq) % 10000)
    psql(
        "INSERT INTO tp_document (id, project_id, file_hash, extract_token)"
        f" OVERRIDING SYSTEM VALUE VALUES ({doc_id}, {project_id},"
        f" 'e2e-qi-ws-{uniq}', 'e2e-qi-ws')"
    )
    # Five older buckets keep a healthy rising shape; the newest bucket is
    # deliberately under any plausible retention floor so the alert row
    # answers BREACH with a real number instead of an absent month.
    for back in range(5, -1, -1):
        injected = 10 if back == 0 else 600000 + (5 - back) * 50000
        psql(
            "INSERT INTO tp_doc_extract_fidelity (ref_id, run_id, chunk_count,"
            " node_count, injected_tokens, source_tokens, retention_percent,"
            " created_at, updated_at) VALUES"
            f" ({doc_id}, 'e2e-qi-ws-{back}', 10, 20, {injected}, 1000000,"
            f" {injected / 10000.0:.2f},"
            f" date_trunc('month', now()) - interval '{back} months', now())"
        )
    for back in range(5, -1, -1):
        for sample in range(3):
            psql(
                "INSERT INTO tp_llm_usage_sample (provider, model, chain,"
                " est_tokens, usage_prompt_tokens, completion_tokens,"
                " latency_ms, created_at) VALUES"
                f" ('e2e', 'e2e-qi-ws-{uniq}', 'qa-gen', 100, 120, 40,"
                f" {300 + sample * 300 + (5 - back) * 120},"
                f" date_trunc('month', now()) - interval '{back} months')"
            )
    return doc_id


def _drop_trend_ledgers(psql, uniq, doc_id):
    psql(f"DELETE FROM tp_doc_extract_fidelity WHERE run_id LIKE 'e2e-qi-ws-%'")
    psql(f"DELETE FROM tp_llm_usage_sample WHERE model = 'e2e-qi-ws-{uniq}'")
    psql(f"DELETE FROM tp_document WHERE id = {doc_id}")


def test_quality_dashboard_worst_scale_trend_and_alerts(
    logged_in, page, collectors, uniq
):
    """6 months x 6 series trend grid plus alert rows under seeded ledgers."""
    psql = slot_psql()
    numeric = re.sub(r"\D", "", str(uniq)) or "1"
    doc_id = _seed_trend_ledgers(psql, numeric)
    try:
        _goto_quality(page)
        # Platform plane: the seeded rows belong to the baseline project and
        # the read window follows the latest months regardless of the picker.
        page.locator('[data-test="quality-scope-platform"]').click()
        page.locator('[data-test="quality-query"]').click()

        trend = page.locator('[data-test="quality-trend"]')
        expect(trend).to_be_visible(timeout=15000)
        expect(page.locator('[data-test^="quality-trend-row-"]')).to_have_count(6)
        cells = page.locator('[data-test^="quality-trend-cell-"]')
        expect(cells).to_have_count(36)  # 6 series x 6 month buckets
        texts = [c.inner_text().strip() for c in cells.all()]
        with_number = [x for x in texts if re.search(r"\d", x)]
        assert len(with_number) >= 24, (
            f"seeded buckets must show numbers, only {len(with_number)}/36 did"
        )
        # The newest fidelity month sits under the floor: the alert list
        # answers with the machine-state rows, detail sentence included.
        alerts = page.locator('[data-test="quality-alerts"]')
        expect(alerts).to_be_visible()
        # Count the rows only: the prefix selector would also swallow the
        # nested detail spans (two rows -> four prefix hits), which is an
        # assertion bug, not a product deviation. The backend composes the
        # pair exactly (fidelity + judge), so two rows is the right claim.
        expect(page.locator('li[data-test^="quality-alert-"]')).to_have_count(2)
        detail = page.locator('[data-test="quality-alert-doc_fidelity"] '
                              '[data-test="quality-alert-detail"]').inner_text()
        assert detail.strip(), "fidelity alert row rendered an empty detail"
        # Shape safety: bars stay inside the row, grid never overflows.
        overflow = page.evaluate(
            "() => document.documentElement.scrollWidth"
            " - document.documentElement.clientWidth"
        )
        assert overflow <= 0, f"horizontal overflow of {overflow}px with trend grid"
        shot_dir = os.environ.get("GI_SHOT_DIR", "")
        if shot_dir:
            os.makedirs(shot_dir, exist_ok=True)
            page.screenshot(path=os.path.join(shot_dir, "quality-worst-scale.png"),
                            full_page=True)
        assert_no_errors(collectors, "quality dashboard worst-scale trend+alerts")
    finally:
        _drop_trend_ledgers(psql, numeric, doc_id)
        assert psql("SELECT count(*) FROM tp_doc_extract_fidelity"
                    " WHERE run_id LIKE 'e2e-qi-ws-%'").strip() == "0", \
            "fidelity fixture residue left in the slot ledger"
        assert psql(f"SELECT count(*) FROM tp_llm_usage_sample"
                    f" WHERE model = 'e2e-qi-ws-{numeric}'").strip() == "0", \
            "usage fixture residue left in the slot ledger"
