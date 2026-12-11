# -*- coding: utf-8 -*-
"""Contract tests for the migration orchestration component (T293a MP1).

What it pins (user-facing capability, plain wording):
- `apply` runs db/migration/*.sql in strict numeric version order and stops
  on the first failing statement (ON_ERROR_STOP), recording each file in a
  ledger table so a re-run applies nothing (idempotent);
- `mark-baseline` records the current file set as applied without executing
  (for databases already built by schema-init), so a later `apply` only
  picks up files added after that point;
- `verify` derives expected tables from the CREATE TABLE statements of the
  applied files and checks each one against information_schema.tables,
  naming every missing object (no silent pass);
- the component refuses to touch the factory main database unless the
  operator passes an explicit override flag (chain-slot isolation).

These are real-database tests: they create and drop their own scratch
database inside this chain's slot namespace (testpike_slot4_*), never the
main slot. No mocks against the request path.
"""
import subprocess
import sys
from pathlib import Path

import pytest

REPO_ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(REPO_ROOT / "installkit"))

import migrate_apply  # noqa: E402

SCRATCH_DB = "testpike_slot4_orch_test"


def _exec_sql(db: str, sql: str) -> str:
    res = subprocess.run(
        ["docker", "exec", "testpike-postgres",
         "psql", "-U", "testpike", "-d", db, "-v", "ON_ERROR_STOP=1", "-tAc", sql],
        capture_output=True, text=True)
    if res.returncode != 0:
        raise RuntimeError(f"psql failed on {db}: {res.stderr.strip()[:400]}")
    return res.stdout.strip()


@pytest.fixture(scope="module")
def scratch_db():
    _exec_sql("postgres", f'DROP DATABASE IF EXISTS {SCRATCH_DB}')
    _exec_sql("postgres", f'CREATE DATABASE {SCRATCH_DB}')
    yield SCRATCH_DB
    _exec_sql("postgres", f'DROP DATABASE IF EXISTS {SCRATCH_DB}')


@pytest.fixture(autouse=True)
def clean_scratch(scratch_db):
    """Each test starts from an empty scratch database (no shared ledger state)."""
    rows = _exec_sql(
        scratch_db,
        "SELECT tablename FROM pg_tables WHERE schemaname='public'")
    for table in rows.split():
        _exec_sql(scratch_db, f'DROP TABLE IF EXISTS "{table}" CASCADE')


@pytest.fixture()
def mini_migrations(tmp_path):
    mdir = tmp_path / "migration"
    mdir.mkdir()
    (mdir / "V1__alpha.sql").write_text(
        "CREATE TABLE tp_orch_alpha (id BIGINT PRIMARY KEY);\n", encoding="utf-8")
    # V2 references V1's table: any out-of-order execution fails loudly.
    (mdir / "V2__beta.sql").write_text(
        "CREATE TABLE tp_orch_beta (id BIGINT);\n"
        "INSERT INTO tp_orch_alpha (id) VALUES (1);\n", encoding="utf-8")
    (mdir / "V3__gamma.sql").write_text(
        "CREATE TABLE IF NOT EXISTS tp_orch_gamma (id BIGINT);\n", encoding="utf-8")
    return mdir


def test_apply_runs_in_version_order(scratch_db, mini_migrations):
    result = migrate_apply.apply(scratch_db, mini_migrations)
    assert [p.name for p in result["applied"]] == [
        "V1__alpha.sql", "V2__beta.sql", "V3__gamma.sql"]
    rows = _exec_sql(scratch_db, "SELECT count(*) FROM tp_orch_alpha")
    assert rows == "1"


def test_apply_is_idempotent(scratch_db, mini_migrations):
    migrate_apply.apply(scratch_db, mini_migrations)
    second = migrate_apply.apply(scratch_db, mini_migrations)
    assert second["applied"] == []
    # Ledger keeps one row per file, no duplicates on re-run.
    ledger = _exec_sql(
        scratch_db, "SELECT count(*) FROM tp_migration_ledger")
    files = len(list(mini_migrations.glob("V*.sql")))
    assert ledger == str(files)


def test_apply_picks_up_only_new_files(scratch_db, mini_migrations):
    migrate_apply.apply(scratch_db, mini_migrations)
    (mini_migrations / "V4__delta.sql").write_text(
        "CREATE TABLE tp_orch_delta (id BIGINT);\n", encoding="utf-8")
    result = migrate_apply.apply(scratch_db, mini_migrations)
    assert [p.name for p in result["applied"]] == ["V4__delta.sql"]


def test_verify_names_missing_tables(scratch_db, tmp_path):
    mdir = tmp_path / "mig2"
    mdir.mkdir()
    (mdir / "V1__one.sql").write_text(
        "CREATE TABLE tp_orch_v2_one (id BIGINT);\n", encoding="utf-8")
    (mdir / "V2__two.sql").write_text(
        "CREATE TABLE tp_orch_v2_two (id BIGINT);\n", encoding="utf-8")
    # Apply V1 only by marking: simulate a half-migrated database.
    _exec_sql(scratch_db, "DROP TABLE IF EXISTS tp_orch_v2_one; DROP TABLE IF EXISTS tp_orch_v2_two;")
    _exec_sql(scratch_db, "CREATE TABLE tp_orch_v2_one (id BIGINT);")
    report = migrate_apply.verify(scratch_db, [mdir])
    assert report["checked"] >= 2
    assert "tp_orch_v2_two" in report["missing"]
    assert "tp_orch_v2_one" not in report["missing"]


def test_mark_baseline_then_increment(scratch_db, mini_migrations):
    # A database built out-of-band (schema-init shape): mark baseline first,
    # then a new file must be the only pending item.
    migrate_apply.mark_baseline(scratch_db, mini_migrations)
    ledger_count = _exec_sql(
        scratch_db, "SELECT count(*) FROM tp_migration_ledger")
    assert ledger_count == "3"
    (mini_migrations / "V5__echo.sql").write_text(
        "CREATE TABLE tp_orch_echo (id BIGINT);\n", encoding="utf-8")
    result = migrate_apply.apply(scratch_db, mini_migrations)
    assert [p.name for p in result["applied"]] == ["V5__echo.sql"]


def test_refuses_main_slot_database(scratch_db):
    # Chain-slot isolation: the factory database name is off-limits without
    # the explicit operator override.
    for forbidden in ("testpike", "postgres"):
        with pytest.raises(migrate_apply.TargetDatabaseRefused):
            migrate_apply.check_target(forbidden)
    # The override flag path must exist and be explicit.
    migrate_apply.check_target("testpike", allow_main=True)


# --- merge-back door: non-product tooling ledger stays out of drift  ---

def _load_schema_diff():
    import importlib.util
    path = REPO_ROOT / "scripts" / "schema_snapshot_diff.py"
    spec = importlib.util.spec_from_file_location("schema_snapshot_diff", path)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


# Line shapes as produced by snapshot(): exactly what a slot database that
# ran the migration runner once carries while the factory probe never does.
_LEDGER_LINES = [
    "T|tp_migration_ledger|version|bigint|true|",
    "T|tp_migration_ledger|filename|text|true|",
    "T|tp_migration_ledger|applied_at|timestamptz|true|now()",
    "I|tp_migration_ledger|tp_migration_ledger_pkey|"
    "CREATE UNIQUE INDEX tp_migration_ledger_pkey ON ... USING btree (version)",
    "C|tp_migration_ledger|tp_migration_ledger_pkey|p|PRIMARY KEY (version)",
]


def test_tooling_ledger_lines_excluded_from_drift():
    """Exclusion must HIT the real snapshot line shapes (R43: a branch that
    never triggers is a silent no-op, not a fix)."""
    module = _load_schema_diff()
    assert "tp_migration_ledger" in module.NON_PRODUCT_TABLES
    for line in _LEDGER_LINES:
        assert module._is_non_product(line), line


def test_product_shape_lines_never_excluded():
    """Planted counter-examples: an unknown extra table or a same-prefix
    product table must STILL surface as drift (no blanket filtering)."""
    module = _load_schema_diff()
    planted = [
        "T|tp_cluster_scale_event|id|bigint|true|",
        "T|tp_migration_ledger_shadow|note|text|false|",
        "I|tp_case|idx_case_project|CREATE INDEX ...",
    ]
    for line in planted:
        assert not module._is_non_product(line), line


# ── column/index-level drift probes and the guarded repair (the v0.1.0
# upgrade crash class: files recorded as applied whose objects the database
# never received) ────────────────────────────────────────────────────────────

def _column_drift_migrations(tmp_path):
    mdir = tmp_path / "mig-drift"
    mdir.mkdir()
    (mdir / "V1__base.sql").write_text(
        "CREATE TABLE tp_orch_job (id BIGINT PRIMARY KEY, state INT);\n",
        encoding="utf-8")
    (mdir / "V2__drift_cols.sql").write_text(
        "ALTER TABLE tp_orch_job ADD COLUMN note VARCHAR(64);\n"
        "CREATE INDEX idx_orch_job_note ON tp_orch_job (note);\n"
        "INSERT INTO tp_orch_job (id, state) VALUES (7, 1);\n",
        encoding="utf-8")
    return mdir


def test_verify_names_missing_columns_and_indexes(scratch_db, tmp_path):
    mdir = _column_drift_migrations(tmp_path)
    migrate_apply.apply(scratch_db, mdir)
    clean = migrate_apply.verify(scratch_db, [mdir])
    assert clean["missing_columns"] == [] and clean["missing_indexes"] == []
    # Poison the ledger view: objects dropped behind the ledger's back.
    _exec_sql(scratch_db, "ALTER TABLE tp_orch_job DROP COLUMN note CASCADE")
    drift = migrate_apply.verify(scratch_db, [mdir])
    assert any("tp_orch_job.note" in c for c in drift["missing_columns"])
    assert any("idx_orch_job_note" in i for i in drift["missing_indexes"])
    # The declaring file is named in every entry (no anonymous "something is off").
    assert all("V2__drift_cols.sql" in c for c in drift["missing_columns"])


def test_repair_drift_replays_guarded_ddl_only(scratch_db, tmp_path):
    mdir = _column_drift_migrations(tmp_path)
    migrate_apply.apply(scratch_db, mdir)
    _exec_sql(scratch_db, "ALTER TABLE tp_orch_job DROP COLUMN note CASCADE")
    result = migrate_apply.repair_drift(scratch_db, [mdir])
    assert any("tp_orch_job.note" in r for r in result["replayed"])
    assert any("idx_orch_job_note" in r for r in result["replayed"])
    assert result["failed"] == []
    after = migrate_apply.verify(scratch_db, [mdir])
    assert after["missing_columns"] == [] and after["missing_indexes"] == []
    # Data statements were NEVER re-run: the file holds an unguarded INSERT
    # of row 7; a file re-run would raise on the pkey clash, and no row
    # beyond the original one exists either way.
    rows = _exec_sql(scratch_db, "SELECT count(*) FROM tp_orch_job")
    assert rows == "1"


def _schema_qualified_migrations(tmp_path):
    """Migration text in the shape the pgvector chunk base uses: the table and
    its index both live outside the public schema."""
    mdir = tmp_path / "mig-qualified"
    mdir.mkdir()
    (mdir / "V1__qualified_base.sql").write_text(
        "CREATE SCHEMA IF NOT EXISTS orch;\n"
        "CREATE TABLE IF NOT EXISTS orch.tp_orch_doc (id BIGINT PRIMARY KEY,"
        " body TEXT);\n"
        "CREATE INDEX IF NOT EXISTS idx_orch_doc_body"
        " ON orch.tp_orch_doc (body);\n",
        encoding="utf-8")
    return mdir


def test_repair_drift_keeps_the_schema_qualifier(scratch_db, tmp_path):
    """An index declared on a schema-qualified table is replayed qualified.

    Losing the qualifier here means the drift can never converge (the replay
    aborts with 'relation ... does not exist') and the upgrade gate stays red
    on a database that is otherwise fine."""
    mdir = _schema_qualified_migrations(tmp_path)
    migrate_apply.apply(scratch_db, mdir)
    _exec_sql(scratch_db, "DROP INDEX IF EXISTS orch.idx_orch_doc_body")
    drift = migrate_apply.verify(scratch_db, [mdir])
    assert any("idx_orch_doc_body" in i for i in drift["missing_indexes"])
    result = migrate_apply.repair_drift(scratch_db, [mdir])
    assert result["failed"] == []
    assert any("idx_orch_doc_body" in r for r in result["replayed"])
    after = migrate_apply.verify(scratch_db, [mdir])
    assert after["missing_indexes"] == []


def _hnsw_migrations(tmp_path):
    """Vector base in the shape V64 uses: a 1536-wide column plus its HNSW
    index, declared inside a non-default schema."""
    mdir = tmp_path / "mig-hnsw"
    mdir.mkdir()
    (mdir / "V1__vector_base.sql").write_text(
        "CREATE EXTENSION IF NOT EXISTS vector;\n"
        "CREATE SCHEMA IF NOT EXISTS orch;\n"
        "CREATE TABLE IF NOT EXISTS orch.tp_orch_chunk (id UUID PRIMARY KEY,"
        " embedding vector(1536));\n"
        "CREATE INDEX IF NOT EXISTS idx_orch_chunk_hnsw"
        " ON orch.tp_orch_chunk USING hnsw (embedding vector_cosine_ops);\n",
        encoding="utf-8")
    return mdir


def test_hnsw_drift_stays_red_below_the_provider_ceiling(scratch_db, tmp_path):
    """Negative control: an index that COULD be built is still drift."""
    mdir = _hnsw_migrations(tmp_path)
    migrate_apply.apply(scratch_db, mdir)
    _exec_sql(scratch_db, "DROP INDEX IF EXISTS orch.idx_orch_chunk_hnsw")
    drift = migrate_apply.verify(scratch_db, [mdir])
    assert any("idx_orch_chunk_hnsw" in i for i in drift["missing_indexes"])
    assert drift["unbuildable_indexes"] == []
    result = migrate_apply.repair_drift(scratch_db, [mdir])
    assert result["failed"] == []
    assert any("idx_orch_chunk_hnsw" in r for r in result["replayed"])


def test_wider_embedding_column_is_named_not_chased(scratch_db, tmp_path):
    """The knowledge store rebinds its column to the model in use; above the
    pgvector HNSW ceiling the index cannot exist, so the gate names the width
    instead of staying red on a correct database."""
    mdir = _hnsw_migrations(tmp_path)
    migrate_apply.apply(scratch_db, mdir)
    _exec_sql(scratch_db, "DROP INDEX IF EXISTS orch.idx_orch_chunk_hnsw")
    _exec_sql(scratch_db,
              "ALTER TABLE orch.tp_orch_chunk ALTER COLUMN embedding"
              " TYPE vector(2048)")
    report = migrate_apply.verify(scratch_db, [mdir])
    assert report["missing_indexes"] == []
    assert any("idx_orch_chunk_hnsw" in n and "2048" in n
               for n in report["unbuildable_indexes"])
    result = migrate_apply.repair_drift(scratch_db, [mdir])
    assert result["failed"] == [] and result["replayed"] == []


def test_repair_drift_is_silent_on_a_healthy_database(scratch_db, tmp_path):
    mdir = _column_drift_migrations(tmp_path)
    migrate_apply.apply(scratch_db, mdir)
    result = migrate_apply.repair_drift(scratch_db, [mdir])
    assert result["replayed"] == [] and result["failed"] == []


# --- constraints declared on a column a later migration reshaped -----------

CAPABILITY_BASE_SQL = (
    "CREATE TABLE IF NOT EXISTS tp_orch_cap (\n"
    "    id BIGSERIAL PRIMARY KEY,\n"
    "    method VARCHAR(8) NOT NULL,\n"
    "    status VARCHAR(16) NOT NULL DEFAULT 'active'\n"
    ");\n"
    "DO $$\nBEGIN\n"
    "    IF NOT EXISTS (SELECT 1 FROM pg_constraint"
    " WHERE conname = 'ck_tp_orch_cap_method') THEN\n"
    "        ALTER TABLE tp_orch_cap ADD CONSTRAINT ck_tp_orch_cap_method\n"
    "            CHECK (method IN ('GET', 'POST'));\n"
    "    END IF;\n"
    "    IF NOT EXISTS (SELECT 1 FROM pg_constraint"
    " WHERE conname = 'ck_tp_orch_cap_status') THEN\n"
    "        ALTER TABLE tp_orch_cap ADD CONSTRAINT ck_tp_orch_cap_status\n"
    "            CHECK (status IN ('active', 'draft'));\n"
    "    END IF;\n"
    "END $$;\n")


def _constraint_migrations(tmp_path, name, second_sql):
    mdir = tmp_path / name
    mdir.mkdir()
    (mdir / "V1__capability_base.sql").write_text(CAPABILITY_BASE_SQL, encoding="utf-8")
    (mdir / "V2__reshape.sql").write_text(second_sql, encoding="utf-8")
    return mdir


def test_constraint_on_a_dropped_column_is_not_replayed(scratch_db, tmp_path):
    """A constraint whose column a later migration dropped is superseded.

    This is the shape the capability registry used: the endpoint facts were
    re-declared on the capability table and then moved onto the tool registry,
    so the declaring file still names constraints whose columns no longer
    exist. PostgreSQL drops those constraints together with the column; the
    fold must reach the same terminal state instead of replaying a statement
    that can only fail with 'column ... does not exist'.
    """
    mdir = _constraint_migrations(
        tmp_path, "mig-superseded",
        "ALTER TABLE tp_orch_cap DROP COLUMN IF EXISTS method;\n")
    migrate_apply.apply(scratch_db, mdir)
    expected = migrate_apply.expected_constraints([mdir])
    assert ("tp_orch_cap", "ck_tp_orch_cap_method") not in expected
    assert ("tp_orch_cap", "ck_tp_orch_cap_status") in expected
    report = migrate_apply.verify(scratch_db, [mdir])
    assert report["missing_constraints"] == []
    result = migrate_apply.repair_drift(scratch_db, [mdir])
    assert result["failed"] == [] and result["replayed"] == []


def test_constraint_follows_a_column_rename(scratch_db, tmp_path):
    """RENAME COLUMN keeps the constraint in PostgreSQL; the fold must too,
    otherwise the stale definition is judged as drift forever."""
    mdir = _constraint_migrations(
        tmp_path, "mig-renamed",
        "ALTER TABLE tp_orch_cap RENAME COLUMN method TO verb;\n")
    migrate_apply.apply(scratch_db, mdir)
    expected = migrate_apply.expected_constraints([mdir])
    assert "verb" in expected[("tp_orch_cap", "ck_tp_orch_cap_method")]["definition"]
    report = migrate_apply.verify(scratch_db, [mdir])
    assert report["missing_constraints"] == []
    result = migrate_apply.repair_drift(scratch_db, [mdir])
    assert result["failed"] == [] and result["replayed"] == []
    # Negative control: a genuinely missing constraint is still replayed.
    _exec_sql(scratch_db,
              "ALTER TABLE tp_orch_cap DROP CONSTRAINT ck_tp_orch_cap_method")
    drift = migrate_apply.verify(scratch_db, [mdir])
    assert any("ck_tp_orch_cap_method" in c for c in drift["missing_constraints"])
    healed = migrate_apply.repair_drift(scratch_db, [mdir])
    assert healed["failed"] == []
    assert any("ck_tp_orch_cap_method" in r for r in healed["replayed"])
    assert migrate_apply.verify(scratch_db, [mdir])["missing_constraints"] == []


def test_missing_constraint_on_a_live_column_is_still_repaired(scratch_db, tmp_path):
    """Negative control for the superseded fold: real drift is still replayed."""
    mdir = tmp_path / "mig-live"
    mdir.mkdir()
    (mdir / "V1__capability_base.sql").write_text(CAPABILITY_BASE_SQL, encoding="utf-8")
    migrate_apply.apply(scratch_db, mdir)
    _exec_sql(scratch_db,
              "ALTER TABLE tp_orch_cap DROP CONSTRAINT ck_tp_orch_cap_status")
    drift = migrate_apply.verify(scratch_db, [mdir])
    assert any("ck_tp_orch_cap_status" in c for c in drift["missing_constraints"])
    result = migrate_apply.repair_drift(scratch_db, [mdir])
    assert result["failed"] == []
    assert any("ck_tp_orch_cap_status" in r for r in result["replayed"])


# --- reconcile-ledger (stale under-recorded ledger, sh186ta01 mirror case) --

def _stale_ledger_migrations(tmp_path):
    mdir = tmp_path / "migration-reconcile"
    mdir.mkdir()
    (mdir / "V1__rt_base.sql").write_text(
        "CREATE TABLE tp_orch_rt (id BIGINT);\n", encoding="utf-8")
    # Unguarded ADD COLUMN: re-executing it against an embodied database
    # aborts apply ("column badge_token of relation tp_exec_batch already
    # exists" was the production signature).
    (mdir / "V2__rt_badge.sql").write_text(
        "ALTER TABLE tp_orch_rt ADD COLUMN badge_token uuid;\n",
        encoding="utf-8")
    # Data-only file: embodiment of a bare INSERT cannot be proven from the
    # schema, reconcile must leave it to apply.
    (mdir / "V3__rt_data.sql").write_text(
        "INSERT INTO tp_orch_rt (id) VALUES (42);\n", encoding="utf-8")
    return mdir


def _ledger_names(db):
    return set(_exec_sql(db, "SELECT filename FROM tp_migration_ledger").split())


def test_reconcile_books_embodied_pending_file_without_executing(
        scratch_db, tmp_path):
    mdir = _stale_ledger_migrations(tmp_path)
    migrate_apply.apply(scratch_db, mdir)  # full build: objects and rows exist
    # Poison in the stale direction: the ledger loses the add-column and the
    # data file even though the database embodies both.
    _exec_sql(scratch_db,
              "DELETE FROM tp_migration_ledger "
              "WHERE filename IN ('V2__rt_badge.sql', 'V3__rt_data.sql')")
    resynced = migrate_apply.reconcile_ledger(scratch_db, mdir)
    assert resynced == ["V2__rt_badge.sql"], \
        "embodied add-column file must be booked, data-only file must not"
    assert "V2__rt_badge.sql" in _ledger_names(scratch_db)
    assert "V3__rt_data.sql" not in _ledger_names(scratch_db)
    # The booked column is untouched by the booking (no statements ran):
    cols = _exec_sql(scratch_db,
                     "SELECT column_name FROM information_schema.columns "
                     "WHERE table_name='tp_orch_rt' ORDER BY column_name")
    assert cols.split() == ["badge_token", "id"]


def test_reconcile_leaves_absent_object_files_pending(scratch_db, tmp_path):
    mdir = _stale_ledger_migrations(tmp_path)
    _exec_sql(scratch_db,
              "CREATE TABLE tp_orch_rt (id BIGINT);")  # no badge_token column
    resynced = migrate_apply.reconcile_ledger(scratch_db, mdir)
    # V1's table exists (it is booked), but the unguarded add-column file must
    # stay pending — applying it is what actually creates the column.
    assert resynced == ["V1__rt_base.sql"]
    assert "V2__rt_badge.sql" not in _ledger_names(scratch_db), \
        "a file whose column is absent must stay for apply"
    migrate_apply.apply(scratch_db, mdir)
    assert "V2__rt_badge.sql" in _ledger_names(scratch_db)


def test_apply_failure_message_names_the_failing_file(scratch_db, tmp_path):
    mdir = tmp_path / "migration-broken"
    mdir.mkdir()
    (mdir / "V1__ok.sql").write_text(
        "CREATE TABLE tp_orch_ok (id BIGINT);\n", encoding="utf-8")
    (mdir / "V2__broken.sql").write_text(
        "ALTER TABLE tp_orch_ok ADD COLUMN x nonexistent_type;\n",
        encoding="utf-8")
    with pytest.raises(RuntimeError) as exc:
        migrate_apply.apply(scratch_db, mdir)
    assert "V2__broken.sql" in str(exc.value), \
        "operator-facing failure must name the file, not bare psql:<stdin>:N"


# --- lettered migration files (V13b family) were invisible to the tool ------

def test_lettered_files_apply_in_shipped_order(scratch_db, tmp_path):
    mdir = tmp_path / "migration-lettered"
    mdir.mkdir()
    (mdir / "V13__sys.sql").write_text(
        "CREATE TABLE tp_orch_l13 (id BIGINT);\n", encoding="utf-8")
    (mdir / "V13b__extra.sql").write_text(
        "CREATE TABLE tp_orch_l13b (id BIGINT);\n", encoding="utf-8")
    (mdir / "V13c__more.sql").write_text(
        "CREATE TABLE tp_orch_l13c (id BIGINT);\n", encoding="utf-8")
    (mdir / "V14__next.sql").write_text(
        "CREATE TABLE tp_orch_l14 (id BIGINT);\n", encoding="utf-8")
    result = migrate_apply.apply(scratch_db, mdir)
    assert [p.name for p in result["applied"]] == [
        "V13__sys.sql", "V13b__extra.sql", "V13c__more.sql", "V14__next.sql"]
    names = _ledger_names(scratch_db)
    assert {"V13__sys.sql", "V13b__extra.sql", "V13c__more.sql",
            "V14__next.sql"} <= names, \
        "version-primary-key must not swallow the lettered siblings"


def test_ledger_shape_migrates_from_version_pkey_losslessly(scratch_db, tmp_path):
    # Old booking shape: PRIMARY KEY on version — the shape every live
    # database received from the earlier tool. _ensure_ledger must move the
    # anchor to filename and keep every existing row.
    _exec_sql(scratch_db,
              "CREATE TABLE tp_migration_ledger (version BIGINT PRIMARY KEY,"
              " filename TEXT NOT NULL UNIQUE, applied_at TIMESTAMPTZ NOT NULL DEFAULT now())")
    _exec_sql(scratch_db,
              "INSERT INTO tp_migration_ledger (version, filename) "
              "VALUES (13, 'V13__sys.sql')")
    migrate_apply._ensure_ledger(scratch_db)
    assert _ledger_names(scratch_db) == {"V13__sys.sql"}
    pk = _exec_sql(
        scratch_db,
        "SELECT a.attname FROM pg_constraint c JOIN pg_attribute a "
        "ON a.attrelid = c.conrelid AND a.attnum = c.conkey[1] "
        "WHERE c.conrelid = 'tp_migration_ledger'::regclass AND c.contype = 'p'")
    assert pk == "filename"
    migrate_apply.record_files(scratch_db, ["V13b__extra.sql"])
    assert "V13b__extra.sql" in _ledger_names(scratch_db)
