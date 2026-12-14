# -*- coding: utf-8 -*-
"""Contract: the install/upgrade migrate step converges the knowledge vector
column to the dimension this installation declares (LLM_EMBEDDING_DIMENSION).

Why this exists (fresh-install proof window, ai-service startup assertion
crash): the factory ships vector(1536) while every installation picks its own
embedding dimension; the slot-init path already converges through the
single-source channel in scripts/chain_slot.py, but the installer migrate step
did not consume it, so a fresh or upgraded database under a non-1536 model
booted straight into the crash.

These are real-database tests: they build their own scratch database inside
the dev postgres container (never the factory main database) and replay the
genuine factory vector file. Three acceptance states, proven two-sided:
- drift on an empty factory table -> ALTER converges, the live atttypmod the
  ai-service startup probe reads equals the declared dimension, and the HNSW
  index follows the pgvector ceiling branch;
- aligned state -> the per-round unconditional call is a zero-action pass;
- table holding vectors -> refused by row count, rows never deleted.
Plus the wiring contract: cmd_migrate reaches the convergence step on every
run (R94 on-disk truth, never a git event) and fails closed on refusal.
"""
import sys
from pathlib import Path

import pytest

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))

import migrate_apply  # noqa: E402
import upgrade_recipe as ur  # noqa: E402

REPO_ROOT = ROOT.parent
SCRATCH_DB = "testpike_ikvec_test"
V64_FILE = REPO_ROOT / "db" / "migration" / "V64__knowledge_vector_base.sql"
VECTOR_TABLE = "knowledge.tp_knowledge_chunk"
HNSW_INDEX = "idx_knowledge_chunk_hnsw"


def _exec_sql(db: str, sql: str) -> str:
    res = migrate_apply._run_sql(db, sql)
    return res


@pytest.fixture(scope="module")
def scratch_db():
    migrate_apply._run_sql("postgres", f'DROP DATABASE IF EXISTS "{SCRATCH_DB}"')
    migrate_apply._run_sql("postgres", f'CREATE DATABASE "{SCRATCH_DB}"')
    yield SCRATCH_DB
    migrate_apply._run_sql("postgres", f'DROP DATABASE IF EXISTS "{SCRATCH_DB}"')


@pytest.fixture()
def factory_table(scratch_db):
    """Fresh factory vector base per test (real V64 file, no hand-copied DDL)."""
    migrate_apply._run_sql(scratch_db, "DROP SCHEMA IF EXISTS knowledge CASCADE")
    migrate_apply._run_file(scratch_db, V64_FILE.read_text(encoding="utf-8"))
    return scratch_db


def _live_dim(db: str) -> int:
    return int(_exec_sql(
        db, "SELECT atttypmod FROM pg_attribute "
            f"WHERE attrelid = '{VECTOR_TABLE}'::regclass AND attname = 'embedding'"))


def _hnsw_present(db: str) -> bool:
    return _exec_sql(
        db, f"SELECT count(*) FROM pg_indexes WHERE indexname = '{HNSW_INDEX}'") == "1"


def test_declared_2048_converges_factory_column_and_survives_startup_probe(
        factory_table, monkeypatch):
    """The red side of the incident: a factory-built (1536) database under a
    declared 2048 model. After the installer convergence step the live column
    width — exactly what the ai-service startup probe compares — is 2048, and
    the HNSW index followed the ceiling branch (dropped above 2000)."""
    monkeypatch.setenv("LLM_EMBEDDING_DIMENSION", "2048")
    assert _live_dim(factory_table) == 1536  # on-disk drift really exists
    result = migrate_apply.converge_vector_dimension(factory_table)
    assert result["action"] == "altered"
    assert result["from"] == 1536 and result["to"] == 2048
    assert result["hnsw"] == "dropped"
    assert _live_dim(factory_table) == 2048
    assert not _hnsw_present(factory_table)


def test_aligned_state_repeat_is_zero_action(factory_table, monkeypatch):
    """The converge step runs unconditionally every round (R94), so it must
    be a no-op once the on-disk width equals the declared dimension."""
    monkeypatch.setenv("LLM_EMBEDDING_DIMENSION", "2048")
    migrate_apply.converge_vector_dimension(factory_table)
    before = _live_dim(factory_table)
    result = migrate_apply.converge_vector_dimension(factory_table)
    assert result["action"] == "none"
    assert _live_dim(factory_table) == before


def test_table_holding_vectors_refuses_and_names_rows(factory_table, monkeypatch):
    """Fail-closed half: vectors are derived content owned by the rebuild
    ledger — the installer must refuse (naming the row count), never delete."""
    _exec_sql(factory_table,
              "INSERT INTO knowledge.tp_knowledge_chunk (content, embedding) "
              "VALUES ('probe', ('[' || repeat('0.1,', 1535) || '0.1]')::vector)")
    monkeypatch.setenv("LLM_EMBEDDING_DIMENSION", "2048")
    result = migrate_apply.converge_vector_dimension(factory_table)
    assert result["action"] == "rebuild-required"
    assert result["rows"] == 1
    assert "1" in result["detail"]
    assert _live_dim(factory_table) == 1536  # untouched
    assert _exec_sql(factory_table,
                     f"SELECT count(*) FROM {VECTOR_TABLE}") == "1"


# --- cmd_migrate wiring (stubs: this unit pins the call site, not psql) ----

class _NS:
    def __init__(self, **kw):
        self.__dict__.update(kw)


def _clean_verify_report():
    return {"checked": 1, "missing": [], "checked_columns": 0,
            "missing_columns": [], "checked_indexes": 0, "missing_indexes": [],
            "checked_constraints": 0, "missing_constraints": [],
            "unbuildable_indexes": []}


def _stub_migrate_pass(monkeypatch):
    monkeypatch.setattr(ur, "_resolve_db", lambda: "testpike")
    monkeypatch.setattr(migrate_apply, "_ensure_ledger", lambda db: None)
    monkeypatch.setattr(migrate_apply, "_applied_names", lambda db: {"V1__a.sql"})
    monkeypatch.setattr(migrate_apply, "reconcile_ledger",
                        lambda db, d, allow_main: [])
    monkeypatch.setattr(migrate_apply, "apply",
                        lambda db, d, allow_main: {"applied": [], "skipped": []})
    monkeypatch.setattr(migrate_apply, "repair_drift",
                        lambda db, dirs, allow_main: {"replayed": [], "failed": []})
    monkeypatch.setattr(migrate_apply, "verify",
                        lambda db, dirs, allow_main: _clean_verify_report())


def test_migrate_always_reaches_vector_convergence_step(monkeypatch, capsys):
    """Zero DDL applied this round (nothing new migrated) must NOT skip the
    convergence step — drift lives on-disk, not in the ledger."""
    _stub_migrate_pass(monkeypatch)
    calls = []

    def fake_converge(db):
        calls.append(db)
        return {"action": "none", "table": VECTOR_TABLE, "from": 1536, "to": 1536}

    monkeypatch.setattr(migrate_apply, "converge_vector_dimension", fake_converge)
    rc = ur.cmd_migrate(_NS(state_dir=""))
    assert rc == 0
    assert calls == ["testpike"], "convergence must run on every migrate pass"
    out = capsys.readouterr().out
    assert "already aligned" in out and "zero action" in out


def test_migrate_refuses_and_names_rows_when_vectors_held(monkeypatch, capsys):
    """Data-state refusal fails the step loudly (ai-service would crash on
    the mismatch) and names the row count from the channel verdict."""
    _stub_migrate_pass(monkeypatch)
    monkeypatch.setattr(migrate_apply, "converge_vector_dimension", lambda db: {
        "action": "rebuild-required", "table": VECTOR_TABLE, "from": 1536,
        "to": 2048, "rows": 7, "detail": "holds 7 vectors built for the old dimension"})
    rc = ur.cmd_migrate(_NS(state_dir=""))
    assert rc == 1
    err = capsys.readouterr().err
    assert "vector alignment refused" in err
    assert "7" in err, "the refusal must name the row count"


if __name__ == "__main__":
    sys.exit(pytest.main([__file__, "-v"]))
