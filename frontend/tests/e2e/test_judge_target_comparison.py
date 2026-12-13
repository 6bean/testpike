"""E2E journey: reading several evaluated targets side by side in one dialog.

Opens the run ledger, loads one evaluation-set version into the target
comparison dialog and checks the three faces a reader depends on:

  * worst-case window: 32 targets all scored through the real
    core /internal/judge/records door; the newest completed run represents
    each target even when a later run of the same target is still running;
  * honesty on mixed rulers: a window whose runs sit on two rubric versions
    shows the warning strip and names both targets and their rubric versions;
  * honest empty state: a version with no completed run says so instead of
    rendering an empty table;
  * geometry (R81): the dialog body shows no scrollbar below its cap, the
    table caps and scrolls inside itself, and the footer stays pinned.

Fixture rows land in the slot database directly (fixture setup, not a chain
substitute); every run still reaches its terminal state through the product's
own scoring path, and the cost cell follows whatever price this slot has
configured.
"""
import hashlib
import json
import uuid

import httpx
import pytest
from conftest import (
    MOUNT_BUDGET_MS,
    assert_no_errors,
    click_after_mount,
    core_base_url,
    inject_token,
    pick_enum_option,
    sql_query,
)
from dialog_geom import assert_dialog_zero_phantom_scrollbar
from dialog_geometry_probe import footer_stays_pinned, measure_dialog
from playwright.sync_api import expect

pytestmark = pytest.mark.timeout(600)

NS = "t781ui."
CORE = core_base_url()
DIALOG = "[data-test='judge-target-comparison-dialog']"
TABLE = "[data-test='judge-target-comparison-table']"
TARGETS = 32

DIMS = [
    {"name": "relevance", "definition": "answers on topic", "weight": 0.5, "anchorExamples": []},
    {"name": "coverage", "definition": "covers the expected behaviour", "weight": 0.5, "anchorExamples": []},
]


def _cleanup() -> None:
    like = NS + "%"
    for q in (
        "DELETE FROM tp_judge_review WHERE run_id IN "
        f"(SELECT id FROM tp_judge_run WHERE target_ref LIKE '{like}')",
        "DELETE FROM tp_judge_record WHERE run_id IN "
        f"(SELECT id FROM tp_judge_run WHERE target_ref LIKE '{like}')",
        f"DELETE FROM tp_judge_run WHERE target_ref LIKE '{like}'",
        f"DELETE FROM tp_judge_sample WHERE set_name LIKE '{like}'",
        f"DELETE FROM tp_judge_rubric WHERE name LIKE '{like}'",
    ):
        sql_query(q)


def _sql_id(q: str) -> int:
    return int(sql_query(q).strip().splitlines()[0].strip())


def _seed_rubric(name: str, version: int) -> dict:
    sql_query(
        "INSERT INTO tp_judge_rubric (name, domain, version, dimensions, rules, "
        "pass_score, w_rule, w_llm, status, created_by) VALUES ("
        f"'{name}', 'case-gen', {version}, '{json.dumps(DIMS)}'::jsonb, "
        "'[]'::jsonb, 60, 0.400, 0.600, 1, 1)")
    return {"name": name, "domain": "case-gen", "version": version, "dimensions": DIMS,
            "rules": [], "passScore": 60, "wRule": 0.4, "wLlm": 0.6}


def _seed_sample(set_name: str, version: int, text: str) -> int:
    digest = hashlib.sha256(text.encode()).hexdigest()
    return _sql_id(
        "INSERT INTO tp_judge_sample (set_name, version, snapshot_digest, input, expected, "
        "reference_docs, source, sensitive, created_by) VALUES ("
        f"'{set_name}', {version}, '{digest}', '{text}', '{text}', '[]'::jsonb, 'manual', 0, 1) "
        "RETURNING id")


def _seed_run(snap: dict, set_name: str, version: int, digest: str, target: str,
              status: int) -> int:
    return _sql_id(
        "INSERT INTO tp_judge_run (rubric_name, rubric_domain, rubric_version, rubric_snapshot, "
        "evalset_name, evalset_version, evalset_digest, target_type, target_ref, llm_config_id, "
        "status, created_by) VALUES ("
        f"'{snap['name']}', '{snap['domain']}', {snap['version']}, "
        f"'{json.dumps(snap)}'::jsonb, '{set_name}', {version}, '{digest}', 'pipeline', "
        f"'{target}', NULL, {status}, 1) RETURNING id")


def _score(run_id: int, sample_id: int, rule: float, tokens: int) -> None:
    body = {"runId": run_id, "sampleId": sample_id, "ruleScore": rule, "ruleHits": [],
            "llmScores": {"relevance": 82.0, "coverage": 64.0},
            "reasons": {"relevance": "fixture", "coverage": "fixture"},
            "latencyMs": 120, "tokens": tokens}
    r = httpx.post(f"{CORE}/internal/judge/records", json=body, timeout=20)
    assert r.json().get("code") == "0", f"record post failed: {r.text[:200]}"


def _digest_of(texts) -> str:
    return hashlib.sha256("\n".join(sorted(texts)).encode()).hexdigest()


def _seed() -> dict:
    suffix = uuid.uuid4().hex[:8]
    _cleanup()
    snap_a = _seed_rubric(f"{NS}rubric-a-{suffix}", 1)
    snap_b = _seed_rubric(f"{NS}rubric-b-{suffix}", 2)

    set_a = f"{NS}set-a-{suffix}"
    text_a = f"{NS}case-a-{suffix}"
    sample_a = _seed_sample(set_a, 1, text_a)
    digest_a = _digest_of([text_a])

    run_ids = {}
    for i in range(TARGETS):
        target = f"{NS}{suffix}.target-{i:02d}"
        run_ids[target] = _seed_run(snap_a, set_a, 1, digest_a, target, 1)
        _score(run_ids[target], sample_a, 90 - (i % 5), 100 + i)

    # The last target also has a newer run that never left running: the reader
    # must still see the completed one, not a blank row and not the pending id.
    late_target = f"{NS}{suffix}.target-{TARGETS - 1:02d}"
    late_running = _seed_run(snap_a, set_a, 1, digest_a, late_target, 1)
    assert late_running != run_ids[late_target]

    set_b = f"{NS}set-b-{suffix}"
    text_b = f"{NS}case-b-{suffix}"
    sample_b = _seed_sample(set_b, 1, text_b)
    digest_b = _digest_of([text_b])
    t_b1, t_b2 = f"{NS}{suffix}.b-one", f"{NS}{suffix}.b-two"
    run_b1 = _seed_run(snap_a, set_b, 1, digest_b, t_b1, 1)
    run_b2 = _seed_run(snap_b, set_b, 1, digest_b, t_b2, 1)
    _score(run_b1, sample_b, 88, 90)
    _score(run_b2, sample_b, 72, 80)

    set_c = f"{NS}set-c-{suffix}"
    text_c = f"{NS}case-c-{suffix}"
    _seed_sample(set_c, 1, text_c)
    _seed_run(snap_a, set_c, 1, _digest_of([text_c]), f"{NS}{suffix}.c-one", 1)

    done = sql_query(
        "SELECT count(*) FROM tp_judge_run WHERE target_ref LIKE "
        f"'{NS}{suffix}.%' AND status = 2").strip()
    assert done == str(TARGETS + 2), f"fixture runs did not converge through scoring: {done}"

    return {"setA": set_a, "setB": set_b, "setC": set_c, "digestA": digest_a,
            "rubricA": snap_a["name"], "rubricB": snap_b["name"],
            "late": late_target, "doneLate": run_ids[late_target], "lateRunning": late_running,
            "b2": t_b2}


def _load(page, set_name: str) -> None:
    pick_enum_option(page, "judge-target-comparison-pick", set_name)
    page.locator("[data-test='judge-target-comparison-load']").click()


def _ratio_in_comfort_band(page) -> float:
    box = page.locator(DIALOG).bounding_box()
    assert box, "dialog has no box"
    ratio = box["width"] / box["height"]
    assert 1.2 <= ratio <= 1.8, f"dialog proportion drifted out of the comfortable band: {ratio:.2f}"
    return ratio


def test_target_comparison_reads_one_set_version(page, collectors):
    seed = _seed()
    try:
        inject_token(page)
        base = page.url.split("#")[0]
        page.goto(f"{base}#/judge/runs", wait_until="domcontentloaded")
        expect(page.locator("[data-test='judge-runs-page']")).to_be_visible()

        click_after_mount(page.locator("[data-test='judge-runs-compare-btn']"))
        dialog = page.locator(DIALOG)
        expect(dialog).to_be_visible()
        print("[GAUGE] judge-target-comparison-dialog "
              f"{assert_dialog_zero_phantom_scrollbar(page, DIALOG)}")
        expect(page.locator("[data-test='judge-target-comparison-hint']")).to_be_visible()
        _ratio_in_comfort_band(page)

        # 1. Worst-case window: 32 targets, one row each, newest completed run.
        _load(page, seed["setA"])
        table = page.locator(TABLE)
        expect(table).to_be_visible(timeout=MOUNT_BUDGET_MS)
        rows = table.locator(".el-table__body tr")
        expect(rows).to_have_count(TARGETS)
        text = table.inner_text()
        assert seed["late"] in text, "late target missing from the window"
        # Bind run ids to their own column: the run-id cell is the second
        # column (target, runId, finishedAt, ...). Whole-table substring
        # matching collides with digests and token counts that merely contain
        # the same digits, so compare exact cell values instead.
        run_ids = [c.strip() for c in table.locator(
            ".el-table__body tr td:nth-child(2)").all_inner_texts()]
        assert str(seed["doneLate"]) in run_ids, "the completed run of the late target was dropped"
        assert str(seed["lateRunning"]) not in run_ids, "a still-running run represented its target"
        expect(page.locator("[data-test='judge-target-comparison-note']")).to_have_count(0)

        # Cost follows the deployment price: a blank or zero price means the
        # honest "not priced" cell, never a fabricated zero. The probe reads the
        # raw configured value and applies the same rule the reader sees.
        raw = sql_query("SELECT coalesce(config_value, '') FROM tp_sys_config WHERE "
                        "config_key = 'judge.cost.price-per-1k-tokens'").strip()
        try:
            priced = float(raw) > 0
        except ValueError:
            priced = False
        unset = page.locator("[data-test='judge-target-comparison-cost-unset']")
        expect(unset).to_have_count(0 if priced else TARGETS)

        # Table absorbs the worst case (scrolls inside itself), dialog body
        # stays below its cap with no scrollbar and no reserved gutter.
        inner = page.evaluate(
            """(sel) => {
  const t = document.querySelector(sel);
  const host = t.querySelector('.el-scrollbar__wrap') || t.querySelector('.el-table__body-wrapper');
  return {scroll: host.scrollHeight, client: host.clientHeight,
          tableH: Math.round(t.getBoundingClientRect().height)};
}""", TABLE)
        assert inner["scroll"] > inner["client"], f"table did not cap its own height: {inner}"
        assert inner["tableH"] <= 420, f"table grew past its height cap: {inner}"
        hscroll = page.evaluate(
            """(sel) => {
  const t = document.querySelector(sel);
  const host = t.querySelector('.el-scrollbar__wrap') || t.querySelector('.el-table__body-wrapper');
  return {scroll: host.scrollWidth, client: host.clientWidth};
}""", TABLE)
        assert hscroll["scroll"] <= hscroll["client"] + 1, f"columns overflowed the table sideways: {hscroll}"
        geom = measure_dialog(page, DIALOG)
        assert geom["scroll"] <= geom["client"] + 1, f"dialog body overflowed below cap: {geom}"
        assert geom["gutter"] == 0, f"reserved scrollbar gutter on the dialog body: {geom}"
        assert footer_stays_pinned(page, DIALOG), "dialog footer scrolled out of view"
        _ratio_in_comfort_band(page)

        # 2. Mixed rulers: the strip names both targets and both rubric versions.
        _load(page, seed["setB"])
        note = page.locator("[data-test='judge-target-comparison-note']")
        expect(note).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(table.locator(".el-table__body tr")).to_have_count(2)
        note_text = note.inner_text()
        assert seed["rubricA"] in note_text and seed["rubricB"] in note_text, note_text
        assert "v1" in note_text and "v2" in note_text, note_text
        assert seed["b2"] in note_text, note_text
        _ratio_in_comfort_band(page)

        # 3. No completed run: an honest empty state, not a blank table.
        _load(page, seed["setC"])
        expect(page.locator("[data-test='judge-target-comparison-empty']")).to_be_visible(
            timeout=MOUNT_BUDGET_MS)
        _ratio_in_comfort_band(page)
        expect(table).to_have_count(0)
        expect(page.locator("[data-test='judge-target-comparison-note']")).to_have_count(0)

        page.locator("[data-test='judge-target-comparison-close']").click()
        expect(dialog).to_be_hidden()

        assert_no_errors(collectors, "judge target comparison")
    finally:
        _cleanup()
