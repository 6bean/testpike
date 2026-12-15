# -*- coding: utf-8 -*-
"""Migration orchestration: apply db/migration/*.sql in order, prove the result.

Why this exists: Flyway is not enabled in this project, so landing schema
changes into a database was a manual chore (copy files, watch for gaps).
This component replaces that chore with three deterministic actions:

- apply   run pending migration files in strict numeric version order with
          ON_ERROR_STOP, recording each file in tp_migration_ledger so a
          re-run is a no-op (idempotent, resumable mid-way);
- mark-baseline  record the current file set as applied WITHOUT executing
          it, for databases already built by db/schema-init.sql (a fresh
          container does that on first boot); afterwards `apply` only
          picks up files added since the baseline mark;
- verify  derive the expected public-table set AND the expected column and
          index set from the migration files (final-state fold) and check
          them against information_schema, naming every missing object
          instead of passing silently;
- repair-drift  self-heal schema drift a poisoned ledger hides: when files
          are recorded as applied but the objects they declare are absent
          (a wrong one-off baseline, a restored older dump), replay ONLY
          the guarded DDL fragments for the missing columns/indexes — no
          data statements are ever re-run;
- reconcile-ledger  the mirror case: files the ledger does not record but
          the database already embodies (schema-init-built database, an
          ad-hoc DBA run) — record them WITHOUT executing, so apply never
          blindly replays their unguarded old statements onto live objects.

Safety: the tool refuses to write to the factory main database or the
postgres maintenance database unless the operator passes --allow-main
(explicit override only). Chain-slot isolation rules stay intact.

Database access goes through the project's standard psql channel
(`docker exec testpike-postgres psql ...`), credentials never inlined —
the target database name comes from DB_URL in the environment.
"""
from __future__ import annotations

import argparse
import instance_names
import os
import re
import subprocess
import sys
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[1]
DEFAULT_MIGRATIONS_DIR = REPO_ROOT / "db" / "migration"

# Databases that must never be written by this tool without an explicit
# operator override (factory main lane + server maintenance database).
PROTECTED_DATABASES = {"testpike", "testpike_prod", "postgres"}

LEDGER_TABLE = "tp_migration_ledger"


def _db_user() -> str:
    # Single source: the install .env key is DB_USERNAME (compose and every
    # consumer read it); DB_USER stays honored as an explicit override so
    # existing slot recipes keep working.
    return (os.environ.get("DB_USER") or os.environ.get("DB_USERNAME")
            or "testpike").strip()

_VNUM_RE = re.compile(r"^V(\d+)([a-z]*)__")
_CREATE_TABLE_RE = re.compile(
    r"CREATE\s+TABLE\s+(?:IF\s+NOT\s+EXISTS\s+)?"
    r"(?:[\w\".]+\.)?\"?(?!(?:IF|NOT|EXISTS)\b)([a-zA-Z_][\w]*)\"?", re.IGNORECASE)
_DROP_TABLE_RE = re.compile(
    r"DROP\s+TABLE\s+(?:IF\s+EXISTS\s+)?(?:[\w\".]+\.)?\"?([a-zA-Z_][\w]*)\"?",
    re.IGNORECASE)


class TargetDatabaseRefused(RuntimeError):
    """Raised when the target database is protected and no override was given."""


def _psql_cmd(db: str, extra: list[str]) -> list[str]:
    prefix = os.environ.get("INSTALLKIT_DOCKER_EXEC_PREFIX", "docker exec")
    return (prefix.split() + [instance_names.name("postgres"),
                              "psql", "-U", _db_user(),
                              "-d", db, "-v", "ON_ERROR_STOP=1"] + extra)


def _run_sql(db: str, sql: str) -> str:
    res = subprocess.run(_psql_cmd(db, ["-tAc", sql]),
                         capture_output=True, text=True)
    if res.returncode != 0:
        raise RuntimeError(
            f"psql on database '{db}' failed: {res.stderr.strip()[:500]}")
    return res.stdout.strip()


def _run_file(db: str, content: str) -> None:
    cmd = (["docker", "exec", "-i", instance_names.name("postgres"), "psql",
            "-U", _db_user(), "-d", db,
            "-v", "ON_ERROR_STOP=1", "-f", "-"])
    res = subprocess.run(cmd, capture_output=True, text=True, input=content)
    if res.returncode != 0:
        raise RuntimeError(
            f"migration file failed on database '{db}': "
            f"{res.stderr.strip()[:500]}")


def vnum(filename: str) -> int:
    m = _VNUM_RE.match(filename)
    if not m:
        raise ValueError(f"not a versioned migration file: {filename}")
    return int(m.group(1))


def vkey(filename: str) -> tuple[int, str]:
    """Ordering key: numeric base then the letter suffix chain
    (V13 < V13b < V13c < V14) — the order the file series ships in."""
    m = _VNUM_RE.match(filename)
    if not m:
        raise ValueError(f"not a versioned migration file: {filename}")
    return (int(m.group(1)), m.group(2))


def list_migrations(migrations_dir: Path) -> list[Path]:
    """All V<digits>__*.sql files sorted by numeric version order."""
    files = [p for p in Path(migrations_dir).glob("V*__*.sql")
             if _VNUM_RE.match(p.name)]
    return sorted(files, key=lambda p: vkey(p.name))


def db_from_url(db_url: str | None = None) -> str:
    """Extract the database name from a JDBC URL (env DB_URL by default)."""
    url = db_url or os.environ.get("DB_URL", "")
    tail = url.rsplit("/", 1)[-1]
    name = tail.split("?")[0]
    if not name:
        raise RuntimeError("DB_URL is empty — cannot derive the database name")
    return name


def check_target(db: str, allow_main: bool = False) -> None:
    if db in PROTECTED_DATABASES and not allow_main:
        raise TargetDatabaseRefused(
            f"database '{db}' is protected (factory main lane or maintenance); "
            "pass --allow-main only when you really intend to write it")


def _ensure_ledger(db: str) -> None:
    _run_sql(db, (
        f"CREATE TABLE IF NOT EXISTS {LEDGER_TABLE} ("
        "version BIGINT NOT NULL,"
        "filename TEXT PRIMARY KEY,"
        "applied_at TIMESTAMPTZ NOT NULL DEFAULT now())"))
    # Shape migration for databases booked by the pre-letter-suffix tool:
    # the primary key used to sit on version, which cannot hold both V13 and
    # V13b (eleven lettered files shipped from day one were therefore invisible
    # to apply/verify — never bookable, never judged). Anchor moves to the
    # filename (already unique per file); version stays informational data.
    pk_col = _run_sql(db, (
        "SELECT a.attname FROM pg_constraint c"
        " JOIN pg_attribute a ON a.attrelid = c.conrelid"
        f"  AND a.attnum = c.conkey[1] WHERE c.conrelid = '{LEDGER_TABLE}'::regclass"
        " AND c.contype = 'p'"))
    if pk_col.strip() == "version":
        _run_sql(db, (
            f"ALTER TABLE {LEDGER_TABLE} DROP CONSTRAINT "
            f"{LEDGER_TABLE}_pkey, ADD PRIMARY KEY (filename)"))


def _applied_names(db: str) -> set[str]:
    rows = _run_sql(db, f"SELECT filename FROM {LEDGER_TABLE}")
    return {r for r in rows.splitlines() if r}


def apply(db: str, migrations_dir: Path, allow_main: bool = False) -> dict:
    """Run pending migrations in version order; return applied/skipped lists."""
    check_target(db, allow_main=allow_main)
    _ensure_ledger(db)
    applied_names = _applied_names(db)
    applied, skipped = [], []
    for path in list_migrations(Path(migrations_dir)):
        if path.name in applied_names:
            skipped.append(path)
            continue
        try:
            _run_file(db, path.read_text(encoding="utf-8"))
        except RuntimeError as exc:
            # The operator-facing message must name the failing file (R63:
            # point at the input value); "psql:<stdin>:2" alone is undebuggable.
            raise RuntimeError("%s: %s" % (path.name, exc)) from exc
        _run_sql(db, (
            f"INSERT INTO {LEDGER_TABLE} (version, filename) "
            f"VALUES ({vnum(path.name)}, '{path.name}') "
            "ON CONFLICT (filename) DO NOTHING"))
        applied.append(path)
        applied_names.add(path.name)
    return {"applied": applied, "skipped": skipped}


def record_files(db: str, names) -> int:
    """Book named files in the ledger WITHOUT executing anything.

    Evidence-driven resync primitive: the caller proves each name's effects are
    already embodied or superseded (see upgrade_recipe collision resync); this
    only writes the bookkeeping row (version parsed from the file name)."""
    _ensure_ledger(db)
    count = 0
    for name in names:
        _run_sql(db, (
            f"INSERT INTO {LEDGER_TABLE} (version, filename) "
            f"VALUES ({vnum(name)}, '{name}') "
            "ON CONFLICT (filename) DO NOTHING"))
        count += 1
    return count


def reconcile_ledger(db: str, migrations_dir: Path,
                     allow_main: bool = False) -> list[str]:
    """Resync a stale (under-recorded) ledger from the object probe.

    The mirror of ledger poisoning: files whose objects the database ALREADY
    embodies (a schema-init-built database, an ad-hoc DBA execution) sit
    unrecorded and `apply` would blindly re-execute them — older files carry
    unguarded ALTER/INSERT statements that abort on the first already-present
    object and wedge the whole upgrade (sh186ta01: V59 added the badge_token
    column, already embodied by schema-init, so the blind replay died).
    Every pending file whose surviving folded
    declarations (created tables, added columns) are all present is recorded
    WITHOUT executing one statement. Files with no surviving object
    declarations (pure data files) stay pending for apply — a data-only file
    cannot be proven embodied from the schema, and blindly replaying its
    inserts against live data is exactly what repair must never do.
    """
    check_target(db, allow_main=allow_main)
    _ensure_ledger(db)
    mdir = Path(migrations_dir)
    pending = [p for p in list_migrations(mdir)
               if p.name not in _applied_names(db)]
    if not pending:
        return []
    tables = expected_tables([mdir])
    cols = expected_columns([mdir])
    have_tables = actual_tables(db)
    have_cols = actual_columns(db)
    resynced = []
    for path in pending:
        ver = vnum(path.name)
        own_tables = [t for t, v in tables.items() if v == ver]
        own_cols = [(t, c) for (t, c), d in cols.items() if d["version"] == ver]
        if not own_tables and not own_cols:
            continue
        if all(t in have_tables for t in own_tables) and all(
                c in have_cols.get(t, set()) for t, c in own_cols):
            _run_sql(db, (
                f"INSERT INTO {LEDGER_TABLE} (version, filename) "
                f"VALUES ({ver}, '{path.name}') "
                "ON CONFLICT (filename) DO NOTHING"))
            resynced.append(path.name)
    return resynced


def mark_baseline(db: str, migrations_dir: Path,
                  allow_main: bool = False) -> int:
    """Record the current file set as applied without executing anything."""
    check_target(db, allow_main=allow_main)
    _ensure_ledger(db)
    count = 0
    for path in list_migrations(Path(migrations_dir)):
        _run_sql(db, (
            f"INSERT INTO {LEDGER_TABLE} (version, filename) "
            f"VALUES ({vnum(path.name)}, '{path.name}') "
            "ON CONFLICT (filename) DO NOTHING"))
        count += 1
    return count


def expected_tables(migrations_dirs) -> dict[str, int]:
    """Fold CREATE/DROP TABLE across files in order; table -> last version seen."""
    live: dict[str, int] = {}
    for mdir in migrations_dirs:
        for path in list_migrations(Path(mdir)):
            version = vnum(path.name)
            text = path.read_text(encoding="utf-8", errors="replace")
            for m in _DROP_TABLE_RE.finditer(text):
                live.pop(m.group(1).lower(), None)
            for m in _CREATE_TABLE_RE.finditer(text):
                live[m.group(1).lower()] = version
    return live


def actual_tables(db: str) -> set[str]:
    # User schemas only: some objects legitimately live outside public (the
    # pgvector chunk base), and listing bare names keeps the comparison with
    # expected_tables (which also folds schema-qualified DDL to bare names).
    rows = _run_sql(
        db,
        "SELECT table_name FROM information_schema.tables "
        "WHERE table_schema NOT IN ('pg_catalog', 'information_schema') "
        "AND table_type='BASE TABLE'")
    return {r for r in rows.splitlines() if r}


# ── column / index fold (the drift this must catch: a poisoned ledger records
# files as applied whose objects the database never received — table-only
# verification passed while schedulers and startup runners crashed on
# missing columns) ──────────────────────────────────────────────────────────

_TABLE_CONSTRAINT_WORDS = re.compile(
    r"^(CONSTRAINT|PRIMARY|UNIQUE|CHECK|FOREIGN|EXCLUDE)\b", re.IGNORECASE)
_ALTER_TABLE_RE = re.compile(
    r"ALTER\s+TABLE\s+(?:IF\s+EXISTS\s+)?(?:[\w\".]+\.)?\"?([a-zA-Z_][\w]*)\"?",
    re.IGNORECASE)
_ADD_COL_RE = re.compile(
    r"\bADD\s+(?:COLUMN\s+)?(?:IF\s+NOT\s+EXISTS\s+)?\"?([a-zA-Z_][\w]*)\"?",
    re.IGNORECASE)
_DROP_COL_RE = re.compile(
    r"\bDROP\s+(?:COLUMN\s+)?(?:IF\s+EXISTS\s+)?\"?([a-zA-Z_][\w]*)\"?",
    re.IGNORECASE)
_RENAME_COL_RE = re.compile(
    r"\bRENAME\s+COLUMN\s+\"?(\w+)\"?\s+TO\s+\"?(\w+)\"?", re.IGNORECASE)
_RENAME_TBL_RE = re.compile(
    r"\bALTER\s+TABLE\s+(?:[\w\".]+\.)?\"?(\w+)\"?\s+RENAME\s+TO\s+\"?(\w+)\"?",
    re.IGNORECASE)
_CREATE_INDEX_RE = re.compile(
    r"CREATE\s+(UNIQUE\s+)?INDEX\s+(?:IF\s+NOT\s+EXISTS\s+)?"
    r"\"?([a-zA-Z_][\w]*)\"?\s+ON\s+(?:\"?([a-zA-Z_][\w]*)\"?\s*\.\s*)?"
    r"\"?([a-zA-Z_][\w]*)\"?", re.IGNORECASE)
_DROP_INDEX_RE = re.compile(
    r"DROP\s+INDEX\s+(?:IF\s+EXISTS\s+)?(?:[\w\".]+\.)?\"?([a-zA-Z_][\w]*)\"?",
    re.IGNORECASE)
# `USING <access_method> ( <column> ...` tail of a CREATE INDEX statement: the
# vector access methods refuse columns beyond a fixed width, so the replay must
# know which column the index is built on.
_INDEX_TAIL_RE = re.compile(
    r"USING\s+([a-zA-Z_][\w]*)\s*\(\s*\"?([a-zA-Z_][\w]*)\"?", re.IGNORECASE)

# pgvector 0.8.x refuses an HNSW index on a vector column wider than 2000
# dimensions. The knowledge store rebinds its column to the embedding model in
# use (a 2048-wide model is in service), so the V64 index is intentionally
# absent there — chasing it would keep the upgrade gate red forever on a
# database that is correct. Hot-tunable ceiling, never a silent whitelist.
def hnsw_dim_ceiling() -> int:
    return int(os.environ.get("TP_PGVECTOR_HNSW_MAX_DIM", "2000"))


def vector_width(db: str, relation: str, column: str) -> int | None:
    """Live dimension of a vector column (None: unknown or not a vector type)."""
    if not re.fullmatch(r"[\w\".]+", relation) or not re.fullmatch(r"[\w\"]+", column):
        return None
    row = _run_sql(db, (
        "SELECT format_type(a.atttypid, a.atttypmod) FROM pg_attribute a "
        "WHERE a.attrelid = to_regclass('%s')::oid AND a.attname = '%s' "
        "AND a.attnum > 0" % (relation.replace("'", "''"),
                              column.replace("'", "''"))))
    m = re.search(r"\((\d+)\)", row or "")
    return int(m.group(1)) if m else None


def _vector_align_channel():
    """Import the repository's single-source alignment channel.

    The ALTER/HNSW-branch logic lives exactly once, in scripts/chain_slot.py
    (slot init and check-slot consume it there); the installer only adapts
    its psql channel to the seam that function exposes — no second copy of
    the DDL here (reuse-first rule)."""
    scripts_dir = str(REPO_ROOT / "scripts")
    if scripts_dir not in sys.path:
        sys.path.insert(0, scripts_dir)
    import chain_slot
    return chain_slot


def _align_psql(db: str, sql: str) -> subprocess.CompletedProcess:
    """CompletedProcess view of one psql call: the channel judges the return
    code itself, so a failing statement must not raise at this seam."""
    return subprocess.run(_psql_cmd(db, ["-tAc", sql]),
                          capture_output=True, text=True)


def converge_vector_dimension(db: str) -> dict:
    """Converge the knowledge vector column to this installation's declared
    embedding dimension (LLM_EMBEDDING_DIMENSION, same factory default as
    ai-service) and re-read the live width as proof.

    Called unconditionally on every migrate pass: drift is judged from the
    on-disk atttypmod, never from a git event. Success states are 'none'
    (already aligned, zero DDL — safe to repeat) and 'altered' (empty table
    switched in place, HNSW index dropped above the pgvector ceiling or
    rebuilt within it). 'rebuild-required' and 'table-missing' are returned
    untouched for the caller to refuse by name: a table holding vectors is a
    rebuild-ledger operation and this path never deletes derived content."""
    channel = _vector_align_channel()
    desired = channel.installed_embedding_dimension()
    result = channel.align_vector_dimension(db, desired, sql=_align_psql)
    if result.get("action") in ("none", "altered"):
        live = vector_width(db, f"{channel.VECTOR_SCHEMA}.{channel.VECTOR_TABLE}",
                            "embedding")
        if live != desired:
            raise RuntimeError(
                f"vector column re-read on '{db}' shows {live} dimensions, "
                f"expected {desired}: the alignment did not land; re-run the "
                "same command and check the postgres container is reachable")
    return result


def default_embedding_row_width(db: str) -> int | None:
    """The vector width the live default embedding model row declares.

    Reads the model catalogue the user actually configured (System settings ->
    Model catalogue, active default row of model_type 2). None = unreadable
    (table absent on a minimal database, or no active default row): the
    cross-check below treats that as unknown and stays silent, the migration
    itself never fails on an advisory read."""
    try:
        out = _run_sql(
            db,
            "SELECT embedding_dimension FROM tp_llm_config "
            "WHERE model_type = 2 AND is_default = 1 AND status = 1 "
            "ORDER BY id LIMIT 1")
    except RuntimeError:
        return None
    if not out:
        return None
    try:
        return int(out)
    except ValueError:
        return None


def width_declared_vs_catalogue_drift(db: str) -> str | None:
    """Advisory line when the installation declares one width in the .env key
    while the default model row in the database declares another.

    Why (D3 ledger): the vector column converges to LLM_EMBEDDING_DIMENSION on
    every migrate pass, while the trial-run/ingest path reads the width from
    the model catalogue row. Both homes must agree or the next re-ingest fails
    the dimension guard after a silent switch-back. Refusing here would block
    unrelated upgrades, so this stays a WARN that names both values, the .env
    key and the page holding the row."""
    declared = int(os.environ.get("LLM_EMBEDDING_DIMENSION", "1536"))
    catalogue = default_embedding_row_width(db)
    if catalogue is None or catalogue == declared:
        return None
    return (f"vector width declared by LLM_EMBEDDING_DIMENSION is {declared}, but the "
            f"default embedding model row in the database declares {catalogue}: "
            f"upgrade passes converge the vector column onto {declared}, so "
            f"knowledge ingestion of {catalogue}-dimensional vectors will fail the "
            f"dimension guard afterwards. Set LLM_EMBEDDING_DIMENSION={catalogue} in "
            f"the .env file (or pick the intended row as the default on the "
            f"System settings - Model catalogue page), then re-run the same command.")


def unbuildable_reason(db: str, decl: dict, cache: dict) -> str | None:
    """Why a declared index cannot exist on this database, or None (real drift).

    Three-state on purpose: an unreadable width is NOT folded into 'buildable',
    so the drift list stays honest when the probe fails."""
    if decl.get("am") != "hnsw":
        return None
    if not decl.get("relation") or not decl.get("column"):
        return None
    key = (decl.get("relation"), decl.get("column"))
    if key not in cache:
        try:
            cache[key] = vector_width(db, key[0], key[1])
        except RuntimeError:
            cache[key] = -1
    width = cache[key]
    if width is None or width < 0:
        return None
    if width > hnsw_dim_ceiling():
        return ("%s.%s is %d dimensions, above the pgvector HNSW ceiling of %d "
                "(declared in %s)" % (key[0], key[1], width, hnsw_dim_ceiling(),
                                      decl["file"]))
    return None


def _iter_statements(text: str) -> list[str]:
    """Split SQL on top-level semicolons, respecting '' quotes and $$ bodies."""
    stmts, buf = [], []
    i, n, quote, dollar = 0, len(text), False, None
    while i < n:
        ch = text[i]
        if dollar:
            if text.startswith(dollar, i):
                dollar = None
                i += 1
            i += 1
            continue
        if quote:
            if ch == "'":
                if i + 1 < n and text[i + 1] == "'":
                    i += 2
                    continue
                quote = False
            i += 1
            continue
        if ch == "'":
            quote = True
        elif ch == "$":
            m = re.match(r"\$[A-Za-z_0-9]*\$", text[i:])
            if m:
                dollar = m.group(0)
                i += len(dollar)
                continue
        elif ch == ";":
            stmts.append("".join(buf))
            buf = []
            i += 1
            continue
        buf.append(ch)
        i += 1
    if "".join(buf).strip():
        stmts.append("".join(buf))
    return stmts


def _strip_comments(stmt: str) -> str:
    out = []
    for line in stmt.splitlines():
        cut = re.search(r"--(?![^']*')", line)
        out.append(line[:cut.start()] if cut else line)
    return "\n".join(out)


def _create_table_body(stmt: str) -> str | None:
    """Balanced-paren body of a CREATE TABLE statement (None when absent)."""
    start = stmt.find("(")
    if start < 0:
        return None
    depth, quote = 0, False
    for i in range(start, len(stmt)):
        ch = stmt[i]
        if quote:
            if ch == "'":
                quote = False
            continue
        if ch == "'":
            quote = True
        elif ch == "(":
            depth += 1
        elif ch == ")":
            depth -= 1
            if depth == 0:
                return stmt[start + 1:i]
    return None


def _split_top_level(body: str) -> list[str]:
    parts, buf, depth, quote = [], [], 0, False
    for ch in body:
        if quote:
            buf.append(ch)
            if ch == "'":
                quote = False
            continue
        if ch == "'":
            quote = True
        elif ch == "(":
            depth += 1
        elif ch == ")":
            depth -= 1
        elif ch == "," and depth == 0:
            parts.append("".join(buf))
            buf = []
            continue
        buf.append(ch)
    parts.append("".join(buf))
    return [p.strip() for p in parts if p.strip()]


def expected_columns(migrations_dirs) -> dict[tuple[str, str], dict]:
    """Fold the migration set in version order: (table, column) -> declaration.

    Declaration carries the file/version plus a definition fragment usable in
    `ALTER TABLE t ADD COLUMN IF NOT EXISTS <fragment>` (guarded replay)."""
    live: dict[tuple[str, str], dict] = {}
    for mdir in migrations_dirs:
        for path in list_migrations(Path(mdir)):
            tag = {"version": vnum(path.name), "file": path.name}
            text = _strip_comments(path.read_text(encoding="utf-8", errors="replace"))
            for stmt in _iter_statements(text):
                low = stmt.strip()
                if not low:
                    continue
                cm = re.match(
                    r"CREATE\s+TABLE\s+(?:IF\s+NOT\s+EXISTS\s+)?(?:[\w\".]+\.)?\"?([a-zA-Z_][\w]*)\"?",
                    low, re.IGNORECASE)
                if cm:
                    body = _create_table_body(low)
                    if body is None:
                        continue
                    for piece in _split_top_level(body):
                        if _TABLE_CONSTRAINT_WORDS.match(piece):
                            continue
                        m = re.match(r"\"?([a-zA-Z_][\w]*)\"?\s+(.+)",
                                     piece, re.DOTALL)
                        if m and m.group(1).upper() not in {
                                "CONSTRAINT", "PRIMARY", "UNIQUE", "CHECK",
                                "FOREIGN", "EXCLUDE", "LIKE"}:
                            live[(cm.group(1).lower(), m.group(1).lower())] = {
                                **tag, "definition": piece}
                    continue
                am = _ALTER_TABLE_RE.search(low)
                if not am:
                    continue
                table = am.group(1).lower()
                tail = low[am.end():]
                rm = _RENAME_TBL_RE.match(low)
                if rm:
                    new = rm.group(2).lower()
                    for (t, c) in [k for k in live if k[0] == table]:
                        live[(new, c)] = live.pop((t, c))
                    continue
                rc = _RENAME_COL_RE.search(tail)
                if rc:
                    key = (table, rc.group(1).lower())
                    if key in live:
                        decl = live.pop(key)
                        decl["definition"] = re.sub(
                            r'^"?\w+"?', rc.group(2), decl["definition"], count=1)
                        live[(table, rc.group(2).lower())] = decl
                    continue
                # ADD and DROP segments can chain in one statement:
                # ALTER TABLE t ADD a, DROP b. Walk each ADD/DROP segment.
                for seg in re.split(r",(?![^()]*\))", tail):
                    seg = seg.strip()
                    if re.match(r"ADD\b", seg, re.IGNORECASE):
                        m = _ADD_COL_RE.match(seg)
                        if not m or m.group(1).upper() in {
                                "CONSTRAINT", "PRIMARY", "UNIQUE", "CHECK",
                                "FOREIGN", "EXCLUDE", "COLUMN"}:
                            continue
                        live[(table, m.group(1).lower())] = {
                            **tag, "definition": seg[m.end():].strip()
                            and m.group(1) + " " + seg[m.end():].strip()
                            or m.group(1)}
                    elif re.match(r"DROP\b", seg, re.IGNORECASE):
                        m = _DROP_COL_RE.match(seg)
                        if m:
                            live.pop((table, m.group(1).lower()), None)
    return live


def expected_indexes(migrations_dirs) -> dict[str, dict]:
    live: dict[str, dict] = {}
    for mdir in migrations_dirs:
        for path in list_migrations(Path(mdir)):
            text = _strip_comments(path.read_text(encoding="utf-8", errors="replace"))
            for stmt in _iter_statements(text):
                for m in _CREATE_INDEX_RE.finditer(stmt):
                    # Keep the declaring schema: an index on a table outside
                    # the search path can only be replayed with the qualifier.
                    relation = ("%s.%s" % (m.group(3), m.group(4))
                                if m.group(3) else m.group(4))
                    tail = _INDEX_TAIL_RE.search(stmt)
                    guarded = _CREATE_INDEX_RE.sub(
                        lambda mm: "CREATE %sINDEX IF NOT EXISTS %s ON %s"
                        % (mm.group(1) or "", mm.group(2), relation),
                        stmt.strip().rstrip(";"), count=1)
                    live[m.group(2).lower()] = {
                        "version": vnum(path.name), "file": path.name,
                        "table": m.group(4).lower(),
                        "relation": relation.lower(),
                        "am": tail.group(1).lower() if tail else None,
                        "column": tail.group(2).lower() if tail else None,
                        "statement": guarded}
                for m in _DROP_INDEX_RE.finditer(stmt):
                    live.pop(m.group(1).lower(), None)
    return live


def actual_columns(db: str) -> dict[str, set[str]]:
    rows = _run_sql(db, (
        "SELECT table_name, column_name FROM information_schema.columns "
        "WHERE table_schema NOT IN ('pg_catalog','information_schema')"))
    out: dict[str, set[str]] = {}
    for line in rows.splitlines():
        parts = line.split("|")
        if len(parts) == 2:
            out.setdefault(parts[0], set()).add(parts[1])
    return out


def actual_indexes(db: str) -> set[str]:
    rows = _run_sql(db, (
        "SELECT indexname FROM pg_indexes "
        "WHERE schemaname NOT IN ('pg_catalog','information_schema')"))
    return {r for r in rows.splitlines() if r}


def column_index_drift(db: str, migrations_dirs) -> tuple[list[str], list[str]]:
    """(missing columns, missing indexes), each entry naming its declaring file."""
    have_tables = actual_tables(db)
    cols = actual_columns(db)
    missing_cols = []
    for (table, col), decl in sorted(expected_columns(migrations_dirs).items()):
        if table not in have_tables or table not in cols:
            continue  # table absence is reported by the table probe already
        if col not in cols[table]:
            missing_cols.append("%s.%s (declared in %s)" % (table, col, decl["file"]))
    idx_have = actual_indexes(db)
    missing_idx = []
    width_cache: dict = {}
    for name, decl in sorted(expected_indexes(migrations_dirs).items()):
        if decl["table"] in have_tables and name not in idx_have:
            if unbuildable_reason(db, decl, width_cache):
                continue  # reported by unbuildable_index_notes, never red
            missing_idx.append("%s (declared in %s)" % (name, decl["file"]))
    return missing_cols, missing_idx


def unbuildable_index_notes(db: str, migrations_dirs) -> list[str]:
    """Declared indexes this database physically cannot host, named with the
    reason. Printed alongside the drift report so a legitimate absence never
    reads as a silent pass."""
    have_tables = actual_tables(db)
    idx_have = actual_indexes(db)
    cache: dict = {}
    notes = []
    for name, decl in sorted(expected_indexes(migrations_dirs).items()):
        if decl["table"] not in have_tables or name in idx_have:
            continue
        reason = unbuildable_reason(db, decl, cache)
        if reason:
            notes.append("%s: %s" % (name, reason))
    return notes


def constraint_drift(db: str, migrations_dirs) -> list[str]:
    have_tables = actual_tables(db)
    cons_have = actual_constraints(db)
    missing = []
    for (table, name), decl in sorted(expected_constraints(migrations_dirs).items()):
        if table in have_tables and (table, name) not in cons_have:
            missing.append("%s.%s (declared in %s)" % (table, name, decl["file"]))
    return missing


def _references_column(definition, column: str) -> bool:
    """True when a constraint expression names `column` outside string literals.

    PostgreSQL drops a table constraint together with the column it involves,
    so a later DROP COLUMN supersedes the declaration. String literals are
    blanked first: a value list such as IN ('method') is not a column."""
    if not definition:
        return False
    bare = re.sub(r"'[^']*'", "''", definition)
    return re.search(r"\b%s\b" % re.escape(column), bare, re.IGNORECASE) is not None


def expected_constraints(migrations_dirs) -> dict[tuple[str, str], dict]:
    """Fold named table constraints (UNIQUE/CHECK/FK/EXCLUDE) the same way as
    columns. ON CONFLICT targets and CHECK guards die silently with CASCADE
    drops or poisoned baselines; verification must own them too.

    Two declaration shapes are folded: inline rows of CREATE TABLE bodies,
    and `ALTER TABLE t ADD CONSTRAINT name ...` matched at raw-text level —
    the repo's idempotency convention wraps those in DO $$ guard blocks,
    which the statement splitter (deliberately) does not descend into.
    Replay stays double-guarded (existence checked again, "already exists"
    tolerated), so a heuristic fold can never corrupt an intact database."""
    live: dict[tuple[str, str], dict] = {}
    alter_add = re.compile(
        r"ALTER\s+TABLE\s+(?:[\w\".]+\.)?\"?([a-zA-Z_][\w]*)\"?\s+ADD\s+CONSTRAINT\s+\"?([a-zA-Z_][\w]*)\"?\s+"
        r"((?:UNIQUE|CHECK|FOREIGN\s+KEY|EXCLUDE)[^;]*)", re.IGNORECASE)
    alter_drop = re.compile(
        r"ALTER\s+TABLE\s+(?:[\w\".]+\.)?\"?([a-zA-Z_][\w]*)\"?\s+DROP\s+CONSTRAINT\s+(?:IF\s+EXISTS\s+)?\"?([a-zA-Z_][\w]*)\"?",
        re.IGNORECASE)
    alter_drop_col = re.compile(
        r"ALTER\s+TABLE\s+(?:[\w\".]+\.)?\"?([a-zA-Z_][\w]*)\"?\s+"
        r"DROP\s+(?:COLUMN\s+)?(?:IF\s+EXISTS\s+)?(?!COLUMN\b|CONSTRAINT\b)"
        r"\"?([a-zA-Z_][\w]*)\"?",
        re.IGNORECASE)
    alter_rename_col = re.compile(
        r"ALTER\s+TABLE\s+(?:[\w\".]+\.)?\"?([a-zA-Z_][\w]*)\"?\s+"
        r"RENAME\s+(?:COLUMN\s+)?\"?([a-zA-Z_][\w]*)\"?\s+TO\s+\"?([a-zA-Z_][\w]*)\"?",
        re.IGNORECASE)
    for mdir in migrations_dirs:
        for path in list_migrations(Path(mdir)):
            tag = {"version": vnum(path.name), "file": path.name}
            raw = path.read_text(encoding="utf-8", errors="replace")
            text = _strip_comments(raw)
            # inline CREATE TABLE constraint rows
            for stmt in _iter_statements(text):
                low = stmt.strip()
                cm = re.match(
                    r"CREATE\s+TABLE\s+(?:IF\s+NOT\s+EXISTS\s+)?(?:[\w\".]+\.)?\"?([a-zA-Z_][\w]*)\"?",
                    low, re.IGNORECASE)
                if not cm:
                    continue
                body = _create_table_body(low)
                if body is None:
                    continue
                table = cm.group(1).lower()
                for piece in _split_top_level(body):
                    m = re.match(r"CONSTRAINT\s+\"?([a-zA-Z_][\w]*)\"?\s+(.+)",
                                 piece, re.IGNORECASE | re.DOTALL)
                    if m:
                        live[(table, m.group(1).lower())] = {**tag, "definition": piece}
            # raw-text ALTER folds (position order, DO bodies included):
            # constraint add/drop plus the column reshapes PostgreSQL applies
            # to the constraints of that table.
            events = []
            for m in alter_add.finditer(text):
                definition = m.group(3).strip().rstrip(";").rstrip("'").strip()
                events.append((m.start(), "add", (m.group(1).lower(),
                                                  m.group(2).lower(), definition)))
            for m in alter_drop.finditer(text):
                events.append((m.start(), "drop", (m.group(1).lower(),
                                                   m.group(2).lower())))
            for m in alter_drop_col.finditer(text):
                events.append((m.start(), "drop_column", (m.group(1).lower(),
                                                          m.group(2).lower())))
            for m in alter_rename_col.finditer(text):
                events.append((m.start(), "rename_column",
                               (m.group(1).lower(), m.group(2).lower(),
                                m.group(3).lower())))
            for _, kind, payload in sorted(events, key=lambda e: e[0]):
                if kind == "add":
                    table, name, definition = payload
                    live[(table, name)] = {**tag, "definition": definition}
                elif kind == "drop":
                    live.pop(payload, None)
                elif kind == "drop_column":
                    table, column = payload
                    for (t, n) in [k for k in live
                                   if k[0] == table
                                   and _references_column(live[k].get("definition"), column)]:
                        live.pop((t, n), None)
                else:
                    table, old, new = payload
                    for (t, n) in [k for k in live if k[0] == table]:
                        decl = live[(t, n)]
                        decl["definition"] = re.sub(
                            r"\b%s\b" % re.escape(old), new,
                            decl.get("definition") or "", flags=re.IGNORECASE)
            # table rename / drop folds
            for stmt in _iter_statements(text):
                low = stmt.strip()
                am = _ALTER_TABLE_RE.search(low)
                if am:
                    rm = _RENAME_TBL_RE.match(low)
                    if rm:
                        new = rm.group(2).lower()
                        for (t, c) in [k for k in live if k[0] == am.group(1).lower()]:
                            live[(new, c)] = live.pop((t, c))
                dm = re.match(
                    r"DROP\s+TABLE\s+(?:IF\s+EXISTS\s+)?(?:[\w\".]+\.)?\"?([a-zA-Z_][\w]*)\"?",
                    low, re.IGNORECASE)
                if dm:
                    table = dm.group(1).lower()
                    for (t, c) in [k for k in live if k[0] == table]:
                        live.pop((t, c))
    return live


def actual_constraints(db: str) -> set[tuple[str, str]]:
    rows = _run_sql(db, (
        "SELECT relname, conname FROM pg_constraint c "
        "JOIN pg_class r ON r.oid = c.conrelid "
        "JOIN pg_namespace n ON n.oid = r.relnamespace "
        "WHERE n.nspname NOT IN ('pg_catalog','information_schema')"))
    out = set()
    for line in rows.splitlines():
        parts = line.split("|")
        if len(parts) == 2:
            out.add((parts[0].strip().lower(), parts[1].strip().lower()))
    return out


def repair_drift(db: str, migrations_dirs, allow_main: bool = False) -> dict:
    """Replay guarded DDL for missing columns/indexes only.

    Data statements are never touched (103 INSERTs in the migration set lack
    an ON CONFLICT guard — a file re-run could double rows), so repair works
    at object granularity: every replayed statement is an
    `ALTER TABLE ... ADD COLUMN IF NOT EXISTS ...` or a
    `CREATE INDEX IF NOT EXISTS ...` derived from the declaring migration."""
    check_target(db, allow_main=allow_main)
    have_tables = actual_tables(db)
    cols = actual_columns(db)
    expected_cols = expected_columns(migrations_dirs)
    replayed, failed = [], []
    for (table, col), decl in sorted(expected_cols.items()):
        if table not in have_tables or table not in cols or col in cols[table]:
            continue
        stmt = 'ALTER TABLE %s ADD COLUMN IF NOT EXISTS %s' % (table, decl["definition"])
        try:
            _run_sql(db, stmt)
            replayed.append("%s.%s (from %s)" % (table, col, decl["file"]))
        except RuntimeError as exc:
            failed.append({"object": "%s.%s" % (table, col), "file": decl["file"],
                           "error": str(exc)[:300]})
    index_cache: dict = {}
    for name, decl in sorted(expected_indexes(migrations_dirs).items()):
        if decl["table"] not in have_tables or name in actual_indexes(db):
            continue
        if unbuildable_reason(db, decl, index_cache):
            continue  # the ceiling is a provider limit, not a replayable drift
        try:
            _run_sql(db, decl["statement"])
            replayed.append("index %s (from %s)" % (name, decl["file"]))
        except RuntimeError as exc:
            failed.append({"object": "index %s" % name, "file": decl["file"],
                           "error": str(exc)[:300]})
    cons_have = actual_constraints(db)
    for (table, name), decl in sorted(expected_constraints(migrations_dirs).items()):
        if table not in have_tables or (table, name) in cons_have:
            continue
        stmt = ("ALTER TABLE %s ADD CONSTRAINT %s %s" % (table, name, decl["definition"])).rstrip(";")
        if not re.match(r"(?i)^\s*(UNIQUE|CHECK|FOREIGN\s+KEY|EXCLUDE)", decl["definition"]):
            stmt = ("ALTER TABLE %s ADD %s" % (table, decl["definition"])).rstrip(";")
        try:
            _run_sql(db, stmt)
            replayed.append("constraint %s.%s (from %s)" % (table, name, decl["file"]))
        except RuntimeError as exc:
            if "already exists" in str(exc):
                continue  # double-guard: a concurrent/replay hit is a no-op
            failed.append({"object": "constraint %s.%s" % (table, name),
                           "file": decl["file"], "error": str(exc)[:300]})
    return {"replayed": replayed, "failed": failed}


def verify(db: str, migrations_dirs, allow_main: bool = False) -> dict:
    """Check the expected tables, columns and indexes against the database.

    Returns {"checked", "missing", "checked_columns", "missing_columns",
    "checked_indexes", "missing_indexes"} — missing objects are named one by
    one, never summarised away."""
    check_target(db, allow_main=allow_main)
    expected = expected_tables(migrations_dirs)
    have = actual_tables(db)
    missing = sorted(t for t in expected if t not in have)
    missing_cols, missing_idx = column_index_drift(db, migrations_dirs)
    missing_cons = constraint_drift(db, migrations_dirs)
    return {"checked": len(expected), "missing": missing,
            "checked_columns": len(expected_columns(migrations_dirs)),
            "missing_columns": missing_cols,
            "checked_indexes": len(expected_indexes(migrations_dirs)),
            "missing_indexes": missing_idx,
            "unbuildable_indexes": unbuildable_index_notes(db, migrations_dirs),
            "checked_constraints": len(expected_constraints(migrations_dirs)),
            "missing_constraints": missing_cons}


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(
        description="Apply/verify database migrations in version order")
    parser.add_argument("action", choices=["apply", "verify", "mark-baseline",
                                           "repair-drift", "reconcile-ledger"])
    parser.add_argument("--db", default=None,
                        help="target database (default: parsed from DB_URL)")
    parser.add_argument("--dir", default=str(DEFAULT_MIGRATIONS_DIR),
                        help="migration files directory")
    parser.add_argument("--allow-main", action="store_true",
                        help="explicit override to write a protected database")
    args = parser.parse_args(argv)
    db = args.db or db_from_url()
    try:
        if args.action == "apply":
            result = apply(db, Path(args.dir), allow_main=args.allow_main)
            for path in result["applied"]:
                print(f"applied: {path.name}")
            print(f"done: applied={len(result['applied'])} "
                  f"skipped={len(result['skipped'])} database={db}")
        elif args.action == "mark-baseline":
            n = mark_baseline(db, Path(args.dir), allow_main=args.allow_main)
            print(f"marked {n} files as baseline on database={db}")
        elif args.action == "repair-drift":
            result = repair_drift(db, [Path(args.dir)], allow_main=args.allow_main)
            for obj in result["replayed"]:
                print(f"replayed: {obj}")
            for bad in result["failed"]:
                print(f"replay failed: {bad['object']} (from {bad['file']}): "
                      f"{bad['error']}", file=sys.stderr)
            print(f"repair done: replayed={len(result['replayed'])} "
                  f"failed={len(result['failed'])} database={db}")
            if result["failed"]:
                return 1
        elif args.action == "reconcile-ledger":
            names = reconcile_ledger(db, Path(args.dir),
                                     allow_main=args.allow_main)
            for name in names:
                print(f"resynced (objects already present, file not executed): "
                      f"{name}")
            print(f"reconcile done: resynced={len(names)} database={db}")
        else:
            report = verify(db, [Path(args.dir)], allow_main=args.allow_main)
            for note in report["unbuildable_indexes"]:
                print(f"note: declared index cannot exist here — {note}")
            if (report["missing"] or report["missing_columns"]
                    or report["missing_indexes"] or report["missing_constraints"]):
                print(f"MISSING schema objects on {db}: "
                      f"{len(report['missing'])} table(s), "
                      f"{len(report['missing_columns'])} column(s), "
                      f"{len(report['missing_indexes'])} index(es), "
                      f"{len(report['missing_constraints'])} constraint(s):")
                for t in report["missing"]:
                    print(f"  - table {t}")
                for c in (report["missing_columns"] + report["missing_indexes"]
                          + report["missing_constraints"]):
                    print(f"  - {c}")
                return 1
            print(f"ok: all {report['checked']} tables, {report['checked_columns']} "
                  f"columns, {report['checked_indexes']} indexes and "
                  f"{report['checked_constraints']} constraints expected by the "
                  f"migration set present on database={db}")
    except TargetDatabaseRefused as refused:
        print(f"refused: {refused}", file=sys.stderr)
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
