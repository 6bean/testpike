#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""SQL table-reference gate.

SQL that lives in Java text blocks is invisible to the compiler and to the unit
tier (the JDBC template is mocked), so a mistyped or renamed table only fails at
run time — typically inside a scheduled job whose failure nobody watches. The
measured case: a distillation source joined ``tp_case`` while the schema only
carries ``tp_test_case``; the daily job failed on every pass while its unit test
stayed green.

The gate reads every Java text block that carries SQL, extracts the FROM/JOIN
targets and proves each target exists in ``db/schema-init.sql`` (the generated,
migration-derived schema truth). Static: no database, deterministic in CI.

Deliberately NOT flagged (the false-positive taxonomy this gate was tuned on):

* CTE names — collected per FILE (``WITH x AS (`` and ``..., x AS (``), because
  SQL is routinely split across several text blocks of one statement;
* derived-table aliases — the token after ``FROM``/``JOIN`` is ``(`` and is
  skipped before any name is read;
* function calls (``FROM unnest(...)``) and keyword pseudo-tables
  (``LATERAL``, ``EXCLUDED``, ``VALUES``, ``AND``...);
* PostgreSQL catalog relations (``pg_class``, ``pg_attribute``, ...);
* the FROM-as-argument-separator syntax (``EXTRACT(EPOCH FROM col)``,
  ``SUBSTRING(x FROM y)``, ``TRIM(BOTH FROM x)``, ``OVERLAY``, ``POSITION``);
* non-SQL text blocks (prompt prose such as "from the requirement text").

Usage:
    python3 tools/sql_table_reference_gate.py [--root .] [--json]
    python3 tools/sql_table_reference_gate.py --selftest

Exit codes: 0 clean, 1 unresolved references, 2 refused (schema unreadable or
the source population is empty — a green on an unread tree is a silent no-op).
"""
import argparse
import json
import re
import sys
from pathlib import Path

SCAN_ROOTS = ("ai-service/src/main", "core/src/main", "admin/src/main", "mock-server/src/main")

# A text block only counts as SQL when it carries one of these verbs; this is
# what keeps prompt prose ("... derived from the screenshot ...") out.
SQL_VERB = re.compile(r"\b(?:SELECT|INSERT\s+INTO|UPDATE|DELETE\s+FROM)\b", re.I)
TEXT_BLOCK = re.compile(r'"""(.*?)"""', re.S)
REF = re.compile(r"\b(FROM|JOIN)\s+([A-Za-z_][A-Za-z0-9_.]*)", re.I)
CTE = re.compile(r"(?:\bWITH(?:\s+RECURSIVE)?\s+|,\s*)([A-Za-z_][A-Za-z0-9_]*)\s+AS\s*(?:MATERIALIZED\s*)?\(", re.I)
# FROM used as an argument separator inside a function call.
ARG_SEPARATOR = re.compile(r"\b(?:EXTRACT|SUBSTRING|TRIM|OVERLAY|POSITION)\s*\([^()]*$", re.I)
KEYWORD_TARGETS = {
    "lateral", "excluded", "true", "false", "and", "values", "only", "unnest",
    "select", "distinct", "case",
}
CATALOG_TARGETS = {
    "pg_class", "pg_constraint", "pg_attribute", "pg_namespace", "pg_index",
    "pg_catalog", "information_schema", "pg_type", "pg_tables", "pg_am",
}
CREATE_TABLE = re.compile(r"CREATE\s+TABLE(?:\s+IF\s+NOT\s+EXISTS)?\s+([A-Za-z_][A-Za-z0-9_.]*)", re.I)


def schema_tables(schema_text):
    """Table names from the generated schema, keyed by bare name (schema-qualified accepted)."""
    names = set()
    for m in CREATE_TABLE.finditer(schema_text):
        full = m.group(1).lower()
        names.add(full)
        names.add(full.split(".")[-1])
    return names


def file_cte_names(java_text):
    """CTE aliases declared anywhere in the file (SQL is often split across blocks)."""
    return {m.group(1).lower() for m in CTE.finditer(java_text)}


def block_references(block):
    """(name, offset) for every FROM/JOIN target that survives the taxonomy filters."""
    for m in REF.finditer(block):
        name = m.group(2)
        low = name.lower()
        bare = low.split(".")[-1]
        head = low.split(".")[0]
        if block[m.end():m.end() + 1] == "(":
            continue                                  # function call, not a relation
        if low in KEYWORD_TARGETS or head in KEYWORD_TARGETS:
            continue
        if bare in CATALOG_TARGETS or head in CATALOG_TARGETS:
            continue
        if ARG_SEPARATOR.search(block[max(0, m.start() - 48):m.start()]):
            continue                                  # EXTRACT(x FROM col) family
        yield name, m.start()


def scan_file(path, tables, display=None, stats=None):
    """Unresolved references of one Java file: [(display, line, name)]."""
    text = path.read_text(encoding="utf-8", errors="replace")
    display = display or str(path)
    ctes = file_cte_names(text)
    out = []
    for block_match in TEXT_BLOCK.finditer(text):
        block = block_match.group(1)
        if not SQL_VERB.search(block):
            continue
        base_line = text.count("\n", 0, block_match.start()) + 2
        if stats is not None:
            stats["sql_blocks"] += 1
        for name, offset in block_references(block):
            if stats is not None:
                stats["references"] += 1
            low = name.lower()
            if low in ctes or low.split(".")[-1] in ctes:
                continue
            if low in tables or low.split(".")[-1] in tables:
                continue
            out.append((display, base_line + block.count("\n", 0, offset), name))
    return out


def scan(root, roots=SCAN_ROOTS):
    root = Path(root)
    schema_file = root / "db" / "schema-init.sql"
    try:
        tables = schema_tables(schema_file.read_text(encoding="utf-8", errors="replace"))
    except OSError as exc:
        return None, [], "schema unreadable: %s" % exc, {}
    if len(tables) < 50:
        return None, [], ("schema parsed %d tables — population below floor, refusing to pass"
                          % len(tables)), {}
    files = []
    for rel in roots:
        base = root / rel
        if not base.is_dir():
            continue
        files.extend(sorted(base.rglob("*.java")))
    if not files:
        return None, [], "no Java sources under %s — refusing to pass" % (", ".join(roots),), {}
    hits = []
    stats = {"files": len(files), "sql_blocks": 0, "references": 0}
    for path in files:
        try:
            display = str(path.relative_to(root))
        except ValueError:
            display = str(path)
        hits.extend(scan_file(path, tables, display, stats))
    return tables, hits, "", stats


def selftest():
    """Bidirectional fixtures: every accepted shape stays green, every real defect goes red."""
    tables = {"tp_test_case", "tp_review_log", "tp_sys_config"}
    cases = [
        # (label, java source, expected offenders)
        ("valid relation", 'String q = """SELECT 1 FROM tp_test_case WHERE id = ?""";', []),
        ("unknown relation", 'String q = """SELECT 1 FROM tp_case WHERE id = ?""";', ["tp_case"]),
        ("join unknown", 'String q = """SELECT r.id FROM tp_review_log r JOIN tp_case c ON c.id = r.case_id""";',
         ["tp_case"]),
        ("cte across blocks", 'String a = """WITH ranked AS (SELECT id FROM tp_test_case)""";\n'
                              'String b = """SELECT id FROM ranked""";', []),
        ("cte inline", 'String q = """WITH x AS (SELECT 1) SELECT * FROM x""";', []),
        ("function target", 'String q = """SELECT * FROM unnest(?) AS t(id)""";', []),
        ("extract separator", 'String q = """SELECT EXTRACT(EPOCH FROM updated_at) FROM tp_sys_config""";', []),
        ("prose block", 'String p = """Respond from the requirement text only.""";', []),
        ("catalog relation", 'String q = """SELECT relname FROM pg_class""";', []),
        ("schema qualified", 'String q = """SELECT * FROM public.tp_test_case""";', []),
    ]
    failed = 0
    for label, source, want in cases:
        path = Path("/tmp/_sqlgate_selftest_%s.java" % label.replace(" ", "_"))
        path.write_text(source, encoding="utf-8")
        try:
            got = [name for _, _, name in scan_file(path, tables)]
        finally:
            path.unlink(missing_ok=True)
        if got != want:
            print("SELFTEST FAIL %-18s got=%s want=%s" % (label, got, want), file=sys.stderr)
            failed += 1
    print("SELFTEST|cases=%d|failed=%d" % (len(cases), failed))
    return 0 if failed == 0 else 1


def main(argv=None):
    parser = argparse.ArgumentParser(description="prove every SQL FROM/JOIN target exists in the schema")
    parser.add_argument("--root", default=".")
    parser.add_argument("--json", action="store_true", help="machine-readable verdict")
    parser.add_argument("--selftest", action="store_true")
    args = parser.parse_args(argv)
    if args.selftest:
        return selftest()
    tables, hits, refusal, stats = scan(args.root)
    if refusal or tables is None:
        print("SQL-TABLE-REF REFUSED: %s" % refusal, file=sys.stderr)
        return 2
    if args.json:
        print(json.dumps({"tables": len(tables), "stats": stats, "unresolved": hits},
                         ensure_ascii=False))
    elif hits:
        for path, line, name in hits:
            print("UNRESOLVED %s:%d %s" % (path, line, name))
        print("SQL-TABLE-REF RED: %d unresolved reference(s) of %d checked (%d tables, %d files, %d SQL blocks)"
              % (len(hits), stats["references"], len(tables), stats["files"], stats["sql_blocks"]))
    else:
        print("SQL-TABLE-REF OK: %d tables, %d files, %d SQL blocks, %d references, 0 unresolved"
              % (len(tables), stats["files"], stats["sql_blocks"], stats["references"]))
    return 1 if hits else 0


if __name__ == "__main__":
    sys.exit(main())
