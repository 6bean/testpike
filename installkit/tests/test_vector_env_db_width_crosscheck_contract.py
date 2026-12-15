# -*- coding: utf-8 -*-
"""Contract (D3 ledger): every migrate pass cross-checks the width declared by
the .env key LLM_EMBEDDING_DIMENSION against the width the live default
embedding model row declares, and prints a WARN naming both values when they
drift.

Why this exists: the vector column converges onto the .env value on every
upgrade pass (test_migration_vector_alignment_contract.py), while the trial-run
and ingest paths read the width from the model catalogue row. Two homes for one
fact — a user who switches the default model row through the UI without editing
the .env silently re-points the column on the next upgrade, and the first
re-ingest then dies on the dimension guard. The check is advisory (a WARN,
never a refusal) because blocking unrelated upgrades would be worse.

Real-database tests on a scratch database (never the factory main database).
Two-sided proven: mismatch warns with both numbers plus the key and page,
aligned state stays silent, an unreadable/absent catalogue reads as unknown and
must never crash the migrate step, and only the ACTIVE DEFAULT row drives the
verdict. Plus the wiring contract: cmd_migrate reaches the cross-check on the
success path after the convergence step (R94: unconditional every round).
"""
import sys
from pathlib import Path

import pytest

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))

import migrate_apply  # noqa: E402

SCRATCH_DB = "testpike_ikwidth_test"


def _exec(db: str, sql: str) -> str:
    return migrate_apply._run_sql(db, sql)


@pytest.fixture(scope="module")
def scratch_db():
    _exec("postgres", f'DROP DATABASE IF EXISTS "{SCRATCH_DB}"')
    _exec("postgres", f'CREATE DATABASE "{SCRATCH_DB}"')
    yield SCRATCH_DB
    _exec("postgres", f'DROP DATABASE IF EXISTS "{SCRATCH_DB}"')


@pytest.fixture()
def clean(scratch_db):
    _exec(scratch_db, "DROP TABLE IF EXISTS tp_llm_config")
    return scratch_db


def _catalogue(db: str, rows: list[tuple[int, int, int, int, int]]) -> None:
    cols = ", ".join(str(r) for r in rows)
    _exec(db, "CREATE TABLE tp_llm_config (id bigint, model_type int, is_default int,"
              " status int, embedding_dimension int)")
    if rows:
        _exec(db, "INSERT INTO tp_llm_config (id, model_type, is_default, status,"
                  " embedding_dimension) VALUES " + cols)


def test_absent_catalogue_is_unknown_never_crashes(clean, monkeypatch):
    """Red-side guard: a database without the table must read as unknown and
    stay silent — an advisory check must never break the migrate step."""
    monkeypatch.setenv("LLM_EMBEDDING_DIMENSION", "2048")
    assert migrate_apply.default_embedding_row_width(clean) is None
    assert migrate_apply.width_declared_vs_catalogue_drift(clean) is None


def test_mismatch_warns_naming_both_values_key_and_page(clean, monkeypatch):
    _catalogue(clean, [(1, 2, 1, 1, 2048)])  # default embedding row at 2048
    monkeypatch.setenv("LLM_EMBEDDING_DIMENSION", "1536")
    drift = migrate_apply.width_declared_vs_catalogue_drift(clean)
    assert drift is not None
    for needle in ("1536", "2048", "LLM_EMBEDDING_DIMENSION", ".env"):
        assert needle in drift, f"warning must name {needle}, got: {drift}"


def test_aligned_declarations_stay_silent(clean, monkeypatch):
    _catalogue(clean, [(1, 2, 1, 1, 2048)])
    monkeypatch.setenv("LLM_EMBEDDING_DIMENSION", "2048")
    assert migrate_apply.width_declared_vs_catalogue_drift(clean) is None


def test_only_active_default_row_drives_the_verdict(clean, monkeypatch):
    # disabled default and an enabled non-default row must not count; the one
    # active default row (id 5, width 1024) is the source of truth.
    _catalogue(clean, [
        (1, 2, 1, 0, 2048),   # default but disabled
        (3, 2, 0, 1, 4096),   # enabled but not default
        (5, 2, 1, 1, 1024),   # the active default
    ])
    monkeypatch.setenv("LLM_EMBEDDING_DIMENSION", "1024")
    assert migrate_apply.default_embedding_row_width(clean) == 1024
    assert migrate_apply.width_declared_vs_catalogue_drift(clean) is None
    monkeypatch.setenv("LLM_EMBEDDING_DIMENSION", "2048")
    assert migrate_apply.width_declared_vs_catalogue_drift(clean) is not None


def test_cmd_migrate_wires_the_crosscheck_after_convergence():
    """Wiring contract (R94): the check runs on the success path of every
    migrate round, right after the column convergence step — never behind a
    git-event or version-diff gate."""
    src = (ROOT / "upgrade_recipe.py").read_text(encoding="utf-8")
    at_converge = src.index("migrate_apply.converge_vector_dimension(db)")
    at_crosscheck = src.index("migrate_apply.width_declared_vs_catalogue_drift(db)")
    assert at_converge < at_crosscheck, "cross-check must judge the post-converge state"
    assert 'WARN: ' in src[at_crosscheck:at_crosscheck + 200], \
        "the drift line must reach the operator output, not the log only"
