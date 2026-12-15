# -*- coding: utf-8 -*-
"""Upgrade scenario implement (S6) — bring an installed checkout onto newer
code without touching the data volumes.

Pipeline owned by install.sh --scenario=upgrade, one subcommand per step:

  fetch       fast-forward the tracked branch only (never rewrites local
              history; a dirty tree or a diverged branch refuses by name);
  baseline    first real upgrade against a schema-init-built database: the
              migration ledger is empty while every V file is already
              embodied, so the file set of the OLD commit is marked applied
              WITHOUT executing anything (replay would crash the live schema);
  migrate     convergence pass, never gated on the git fetch event (an
              external `git pull` must not leave the database behind the
              checked-out code): an empty ledger on a schema-built database
              is booked without executing, then the files added since the
              ledger mark are applied (ledger-bound, resumable mid-way; a
              file whose replay collides with already-embodied or superseded
              effects is booked from evidence instead of wedging the run), the
              guarded DDL of every missing column/index/constraint is
              replayed, and the result is verified against information_schema;
  envsync     append the .env.example keys the live installer .env lacks
              (shipped defaults; append-only — operator-set values are a
              protected baseline and never rewritten; one backup, report
              names keys only);
  images      deliver any newly referenced middleware images through the
              relay, then rebuild the application images for the installed
              resource tier's profiles;
  rollout     rolling re-create with the same profile set;
  probe       bounded wait for the admin service to answer (hot-updatable
              UPGRADE_PROBE_TIMEOUT_S), refusing with the literal log entry;
  status      read-only version anchor (installed commit x migration ledger):
              reports ALREADY_TARGET instead of walking the pipeline again
              when the checkout already sits on the target version.

Every step prints its position, its elapsed time and a heartbeat when it goes
silent beyond UPGRADE_PROGRESS_FIRST_FRAME_MS (see installkit/progress.py).

Database access and credentials never inline here: everything routes through
migrate_apply's psql channel (which mirrors the install .env keys), and no
step ever echoes a secret value.
"""

import argparse
import json
import os
import re
import subprocess
import sys
import time
from pathlib import Path

import host_ports
import image_relay
import migrate_apply
import compose_env
import mock_door
import progress
import resource_tiers
import s1_bootstrap

REPO_ROOT = Path(__file__).resolve().parents[1]
COMPOSE_FILE = REPO_ROOT / "docker-compose.yml"
MIGRATIONS_DIR = REPO_ROOT / "db" / "migration"
HEADS_NAME = "upgrade-heads.json"


def _load_tree_env():
    """Mirror the compose env precedence: exported values win, the project
    .env fills the gaps, so DB_URL/DB_USERNAME resolve identically here and
    in docker-compose interpolation."""
    try:
        for key, value in host_ports.read_dotenv(str(REPO_ROOT)).items():
            os.environ.setdefault(key, value)
    except OSError:
        pass


def _git(*args):
    proc = subprocess.run(["git", *args], cwd=str(REPO_ROOT),
                          capture_output=True, text=True)
    if proc.returncode != 0:
        raise RuntimeError("git %s failed: %s" % (" ".join(args),
                                                  (proc.stderr or "").strip()[:300]))
    return (proc.stdout or "").strip()


def _git_stream(*args):
    """Run a git command with its output streamed to the console; returns rc."""
    return subprocess.run(["git", *args], cwd=str(REPO_ROOT), text=True).returncode


def _heads_path(state_dir):
    return Path(state_dir) / HEADS_NAME


@progress.tracked("fetch")
def cmd_fetch(args):
    state = Path(args.state_dir)
    state.mkdir(parents=True, exist_ok=True)
    _load_tree_env()
    try:
        dirty = [ln for ln in _git("status", "--porcelain", "--untracked-files=no").splitlines() if ln.strip()]
    except RuntimeError as exc:
        print(str(exc), file=sys.stderr)
        return 1
    if dirty:
        print("refused: the checkout has uncommitted changes (%d file(s)) — the "
              "upgrade never touches local edits. Commit or move them aside, then "
              "re-run this command." % len(dirty), file=sys.stderr)
        for ln in dirty[:10]:
            print("  " + ln, file=sys.stderr)
        return 2
    try:
        branch = _git("rev-parse", "--abbrev-ref", "HEAD")
        if branch == "HEAD":
            print("refused: the checkout is detached (installed at an exact commit). "
                  "Checkout the tracked branch first, then re-run.", file=sys.stderr)
            return 2
        old = _git("rev-parse", "HEAD")
        if _git_stream("fetch", "origin", branch) != 0:
            print("refused: git fetch origin %s failed — check network/remote access, "
                  "then re-run the same command" % branch, file=sys.stderr)
            return 1
        remote = _git("rev-parse", "origin/" + branch)
        if old == remote:
            _write_heads(state, {"old": old, "new": old, "pulled": False})
            print("code already at the newest published commit (%s): PULLED=0"
                  % old[:10])
            return 0
        ff = subprocess.run(["git", "merge-base", "--is-ancestor", old, remote],
                            cwd=str(REPO_ROOT)).returncode == 0
        if not ff:
            print("refused: origin/%s is not a fast-forward of this checkout "
                  "(local commits ahead or branch rewritten upstream). The upgrade "
                  "never rewrites history — rebase or reset this checkout first, "
                  "then re-run." % branch, file=sys.stderr)
            return 2
        if _git_stream("merge", "--ff-only", "origin/" + branch) != 0:
            print("refused: fast-forward merge failed despite the ancestry check — "
                  "inspect git status output above, then re-run", file=sys.stderr)
            return 1
        new = _git("rev-parse", "HEAD")
        _write_heads(state, {"old": old, "new": new, "pulled": True})
        print("code fast-forwarded %s -> %s (PULLED=1)" % (old[:10], new[:10]))
        return 0
    except RuntimeError as exc:
        print(str(exc), file=sys.stderr)
        return 1


def _write_heads(state, payload):
    (state / HEADS_NAME).write_text(json.dumps(payload, indent=1), encoding="utf-8")


def cmd_current_head(args):
    print(_git("rev-parse", "--short", "HEAD"))
    return 0


def _read_heads(state_dir):
    path = _heads_path(Path(state_dir))
    if not path.exists():
        return None
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except ValueError:
        return None


def _resolve_db():
    _load_tree_env()
    return migrate_apply.db_from_url()


def _resolve_target(branch, explicit):
    """Read-only resolution of the upgrade target commit.

    Without an explicit ref, the remote-tracking branch is used: it is what
    the fetch step will fast-forward onto, and reading it costs no network
    (the upgrade scenario fetches first, so the operator sees the published
    head there). Returns (commit, label, note).
    """
    if explicit:
        commit = _git("rev-parse", "--verify", "%s^{commit}" % explicit)
        return commit, explicit, ""
    ref = "origin/" + branch if branch and branch != "HEAD" else "origin/HEAD"
    try:
        return _git("rev-parse", "--verify", "%s^{commit}" % ref), ref, ""
    except RuntimeError:
        head = _git("rev-parse", "HEAD")
        return head, "HEAD", ("no remote-tracking ref for %s: this checkout "
                              "compares against itself, run the upgrade "
                              "scenario to fetch first" % ref)


def _migration_names():
    return [p.name for p in migrate_apply.list_migrations(MIGRATIONS_DIR)]


def upgrade_anchor(target_ref=""):
    """Collect the version anchor: installed commit against the upgrade
    target, plus the migration ledger's real state on the installed database.

    Read-only by design (the web console polls it): git rev-parse/describe and
    one SELECT against tp_migration_ledger, nothing else.
    """
    info = {"head": "", "branch": "", "target": "", "target_ref": "",
            "build_version": "", "database": "", "ledger_applied": None,
            "migrations_total": 0, "pending": [], "note": "",
            "verdict": progress.VERDICT_UNKNOWN, "reason": ""}
    # The file side of the anchor costs nothing and stays useful even when the
    # database is unreachable, so it is collected first.
    on_disk = _migration_names()
    info["migrations_total"] = len(on_disk)
    try:
        info["branch"] = _git("rev-parse", "--abbrev-ref", "HEAD")
        info["head"] = _git("rev-parse", "HEAD")
        info["target"], info["target_ref"], info["note"] = _resolve_target(
            info["branch"], target_ref)
        try:
            info["build_version"] = _git("describe", "--tags", "--always",
                                         info["head"])
        except RuntimeError:
            info["build_version"] = ""
    except RuntimeError as exc:
        info["reason"] = str(exc)
        return info
    try:
        info["database"] = _resolve_db()
        applied = migrate_apply._applied_names(info["database"])
    except (RuntimeError, ValueError) as exc:
        info["reason"] = str(exc)
        return info
    info["ledger_applied"] = len(applied)
    info["pending"] = [n for n in on_disk if n not in applied]
    if info["head"] != info["target"]:
        info["verdict"] = progress.VERDICT_UPGRADE_AVAILABLE
    elif info["pending"]:
        info["verdict"] = progress.VERDICT_SCHEMA_PENDING
    else:
        info["verdict"] = progress.VERDICT_ALREADY_TARGET
    return info


def _print_anchor(info):
    """Human-readable anchor report; the same fields feed the JSON channel."""
    head = info["head"][:10] or "unknown"
    target = info["target"][:10] or "unknown"
    build = (" " + info["build_version"]) if info["build_version"] else ""
    print("upgrade anchor check (read-only, no writes)")
    print("  code head:  %s @ %s%s" % (info["branch"] or "detached", head, build))
    print("  target:     %s @ %s%s" % (info["target_ref"] or "-", target,
                                       " (same commit)" if head == target else ""))
    if info["note"]:
        print("  note:       %s" % info["note"])
    if info["verdict"] != progress.VERDICT_UNKNOWN:
        print("  database:   %s - %d migration file(s), %d recorded in the "
              "ledger, %d pending" % (info["database"], info["migrations_total"],
                                      info["ledger_applied"], len(info["pending"])))
    verdict = info["verdict"]
    if verdict == progress.VERDICT_ALREADY_TARGET:
        print("verdict: %s - this checkout is already at the upgrade target: "
              "nothing to apply, the upgrade re-runs no step and changes no "
              "data (no writes)" % verdict)
    elif verdict == progress.VERDICT_UPGRADE_AVAILABLE:
        print("verdict: %s - the target is ahead of this checkout (%s -> %s); "
              "run: bash installkit/install.sh --scenario=upgrade"
              % (verdict, head, target))
    elif verdict == progress.VERDICT_SCHEMA_PENDING:
        print("verdict: %s - the code is current but %d migration file(s) are "
              "not recorded on %s:" % (verdict, len(info["pending"]),
                                       info["database"]))
        for name in info["pending"]:
            print("  - %s" % name)
        print("run: bash installkit/install.sh --scenario=upgrade (the ledger "
              "replays only these files)")
    else:
        # Keep the report in reading order even when stdout is redirected to a
        # log file (stdout is block-buffered there, stderr is not).
        sys.stdout.flush()
        print("  migrations on disk: %d file(s); ledger state unreadable, so "
              "pending files cannot be listed" % info["migrations_total"],
              file=sys.stderr)
        print("verdict: %s - the anchor cannot be proven: %s" % (verdict,
                                                                 info["reason"]),
              file=sys.stderr)
        print("fix: start the middleware and re-check (automatic repair path: "
              "bash installkit/install.sh --scenario=repair); the database must "
              "be reachable to read the migration ledger", file=sys.stderr)


def cmd_status(args):
    info = upgrade_anchor(args.target or "")
    if args.as_json:
        json.dump(info, sys.stdout, ensure_ascii=False)
        sys.stdout.write("\n")
    else:
        _print_anchor(info)
    return 0 if info["verdict"] != progress.VERDICT_UNKNOWN else 1


@progress.tracked("baseline")
def cmd_baseline(args):
    heads = _read_heads(args.state_dir)
    if heads is None:
        print("refused: no upgrade fetch record found (run the upgrade scenario "
              "from its start; this step needs the recorded old commit)", file=sys.stderr)
        return 1
    if not heads.get("pulled"):
        print("no code change this run: migration ledger untouched")
        return 0
    try:
        db = _resolve_db()
        migrate_apply._ensure_ledger(db)
        recorded = migrate_apply._applied_names(db)
    except RuntimeError as exc:
        print("refused: cannot read the migration ledger — %s (the PostgreSQL "
              "container must be running; if middleware is down run the repair "
              "scenario first)" % exc, file=sys.stderr)
        return 1
    if recorded:
        print("ledger already aligned (%d files recorded): baseline skipped" % len(recorded))
        return 0
    worktree = Path(args.state_dir) / "upgrade-old-base"
    if worktree.exists():
        _git_stream("worktree", "remove", "--force", str(worktree))
    try:
        if _git_stream("worktree", "add", "--detach", str(worktree), heads["old"]) != 0:
            print("refused: could not materialize the old commit for the baseline "
                  "set — see git output above", file=sys.stderr)
            return 1
        old_dir = worktree / "db" / "migration"
        if not old_dir.is_dir():
            print("refused: the recorded old commit predates db/migration — nothing "
                  "to baseline, run migrate directly instead", file=sys.stderr)
            return 1
        # Baseline only the names this checkout still ships: the migration
        # ledger keys on version, so a renumbered file in the old tree (two
        # names, one version) would collide with the successor here. The
        # successor file replays through migrate instead — its inserts are
        # guarded, so a re-run is a no-op on already-built schemas.
        keep = set(_migration_names())
        scratch_dir = Path(worktree) / "db" / "migration-baseline-mark"
        scratch_dir.mkdir(exist_ok=True)
        for path in migrate_apply.list_migrations(old_dir):
            if path.name in keep:
                (scratch_dir / path.name).write_bytes(path.read_bytes())
        count = migrate_apply.mark_baseline(db, scratch_dir, allow_main=True)
        print("ledger baseline marked from %s (%d files recorded without execution)"
              % (heads["old"][:10], count))
        return 0
    finally:
        if worktree.exists():
            _git_stream("worktree", "remove", "--force", str(worktree))


def _schema_tables_in_place(db: str) -> bool:
    """True when every table the migration set folds to already exists."""
    expected = set(migrate_apply.expected_tables([MIGRATIONS_DIR]))
    return bool(expected) and expected.issubset(migrate_apply.actual_tables(db))


@progress.tracked("migrate")
def cmd_migrate(args):
    # Convergence is judged from the state on disk, never from a git
    # fast-forward event. An operator may run `git pull` before the scenario
    # (sh186ta01 incident: the fetch record then reads pulled=False while the
    # schema lagged the checked-out code by several files, the skip printed a
    # clean "no code change this run", and images + rollout shipped the new
    # code onto the old schema — startup runners and schedulers crashed on
    # the columns the skipped migrations add). apply/repair/verify are all
    # idempotent and cheap on an aligned database (one ledger read plus the
    # file fold), so the judgement itself is never skipped.
    try:
        db = _resolve_db()
        migrate_apply._ensure_ledger(db)
        if not migrate_apply._applied_names(db) and _schema_tables_in_place(db):
            # Ledger-free schema-init built database: executing the whole
            # file set against live data is unsafe (some seed INSERTs carry
            # no conflict guard). Book the files as recorded WITHOUT running
            # one statement, then let the object-level repair below heal the
            # DDL gaps. A genuinely fresh database fails the table probe and
            # bootstraps through apply instead.
            n = migrate_apply.mark_baseline(db, MIGRATIONS_DIR, allow_main=True)
            print("empty ledger on a schema-built database: %d files marked "
                  "baseline without execution; object repair below fills drift"
                  % n)
        else:
            # Stale (under-recorded) ledger mirror of poisoning: pending files
            # whose objects the database already embodies get BOOKED, not
            # replayed — their old unguarded statements abort apply and wedge
            # the upgrade (sh186ta01: V59 badge_token already exists).
            for name in migrate_apply.reconcile_ledger(
                    db, MIGRATIONS_DIR, allow_main=True):
                print("ledger resynced from object probe (recorded without "
                      "re-executing): %s" % name)
        result = _apply_with_collision_resync(db)
        for path in result["applied"]:
            print("applied: %s" % path.name)
        print("migrations done: applied=%d skipped=%d database=%s"
              % (len(result["applied"]), len(result["skipped"]), db))
        # Ledger poisoning (a wrong one-off baseline records files that were
        # never executed) cannot be told apart from a healthy ledger by the
        # file list alone; the object-level repair re-plays the guarded DDL
        # of every missing column/index, then verification judges the result.
        repair = migrate_apply.repair_drift(db, [MIGRATIONS_DIR], allow_main=True)
        for obj in repair["replayed"]:
            print("replayed: %s" % obj)
        for bad in repair["failed"]:
            print("replay failed: %s (from %s): %s"
                  % (bad["object"], bad["file"], bad["error"]), file=sys.stderr)
        report = migrate_apply.verify(db, [MIGRATIONS_DIR], allow_main=True)
    except RuntimeError as exc:
        print("refused: %s — fix what is named, then re-run the same command to "
              "resume (the ledger makes completed files replay-free)" % exc,
              file=sys.stderr)
        return 1
    if report["missing"]:
        print("MISSING %d table(s) out of %d expected on %s:"
              % (len(report["missing"]), report["checked"], db), file=sys.stderr)
        for table in report["missing"]:
            print("  - %s" % table, file=sys.stderr)
        return 1
    if (report["missing_columns"] or report["missing_indexes"]
            or report["missing_constraints"] or repair["failed"]):
        print("MISSING schema objects remain on %s after repair (%d column(s), "
              "%d index(es), %d constraint(s), %d replay failure(s)):"
              % (db, len(report["missing_columns"]), len(report["missing_indexes"]),
                 len(report["missing_constraints"]), len(repair["failed"])),
              file=sys.stderr)
        for obj in (report["missing_columns"] + report["missing_indexes"]
                    + report["missing_constraints"]):
            print("  - %s" % obj, file=sys.stderr)
        for bad in repair["failed"]:
            print("  - %s: %s" % (bad["object"], bad["error"]), file=sys.stderr)
        return 1
    print("schema verified: all %d tables, %d columns, %d indexes and %d "
          "constraints expected by the migration set present on %s"
          % (report["checked"], report["checked_columns"],
             report["checked_indexes"], report["checked_constraints"], db))
    # Convergence on the live object, unconditional every round (same rule as
    # the ledger pass above): the knowledge vector column must carry this
    # installation's declared embedding dimension before services boot — an
    # empty drift is switched in place through the single-source align channel
    # (no second ALTER logic here); a table holding vectors refuses by row
    # count instead of deleting derived content, because booting ai-service
    # onto a mismatched column crashes its startup assertion later.
    try:
        align = migrate_apply.converge_vector_dimension(db)
    except RuntimeError as exc:
        print("vector alignment failed: %s — fix what is named, then re-run "
              "the same command to resume" % exc, file=sys.stderr)
        return 1
    if align.get("action") == "none":
        print("vector column already aligned at %d dimensions (zero action)"
              % align.get("to", 0))
    elif align.get("action") == "altered":
        print("vector column converged: %d -> %d dimensions (hnsw %s)"
              % (align.get("from"), align.get("to"), align.get("hnsw", "-")))
    else:
        print("vector alignment refused: %s — fix what is named, then re-run "
              "the same command to resume" % align.get("detail", align),
              file=sys.stderr)
        return 1
    drift = migrate_apply.width_declared_vs_catalogue_drift(db)
    if drift:
        print("WARN: " + drift, file=sys.stderr)
    return 0


_COLLISION_ERROR_RE = re.compile(
    r"already exists|violated by some row|duplicate key value", re.IGNORECASE)
_FAILING_FILE_RE = re.compile(r"^(V\d+__[^:]+?\.sql): ")
_PSQL_LINE_RE = re.compile(r"psql:<stdin>:(\d+): ERROR")
# Unguarded removal statements: their "does not exist" failure is positive
# evidence the removal already happened (the object is gone for good or the
# name was superseded) — booking is safe. A "does not exist" raised by a READ
# or WRITE statement (relation missing under an INSERT/UPDATE/SELECT) is a
# real dependency failure and must never be booked.
_TRANSIENT_REMOVAL_RE = re.compile(
    r"^\s*(?:ALTER\s+TABLE\b[^;]*?DROP\s+(?:CONSTRAINT|COLUMN)\b"
    r"|DROP\s+(?:CONSTRAINT|INDEX|TABLE)\b)", re.IGNORECASE)


def _collision_resync_max() -> int:
    # Hot-updatable bound (thresholds never hard-coded): a ledger gap in an
    # embodied database resyncs one colliding file per apply attempt.
    return int(os.environ.get("UPGRADE_COLLISION_RESYNC_MAX", "400"))


def _statement_is_transient_removal(path, text: str) -> bool:
    """True when the psql-reported failing statement is an unguarded removal.

    The error names the line (psql:<stdin>:N). The object that removal wanted
    to delete is provably absent, so the file's effect is already embodied;
    rebooking it is exactly what the ledger lacks. Only removal-class
    statements qualify — a missing relation hit by a data statement stays a
    hard failure."""
    m = _PSQL_LINE_RE.search(text)
    if not m:
        return False
    try:
        lines = path.read_text(encoding="utf-8", errors="replace").splitlines()
    except OSError:
        return False
    idx = int(m.group(1)) - 1
    if not 0 <= idx < len(lines):
        return False
    start = idx
    while start > 0:
        prev = lines[start - 1].rstrip()
        if prev.endswith(";") or not prev:
            break
        start -= 1
    end = idx
    while end + 1 < len(lines) and not lines[end].rstrip().endswith(";"):
        end += 1
    body = [ln.strip() for ln in lines[start:end + 1]
            if not re.match(r"^(--|/\*|\*)", ln.strip())]
    stmt = " ".join(body)
    return bool(_TRANSIENT_REMOVAL_RE.match(stmt))


def _apply_with_collision_resync(db: str) -> dict:
    """apply(), re-booked on evidence each time an unrecorded historical file
    collides with the live schema.

    A stale (under-recorded) ledger leaves middle-of-history files pending on
    a database whose objects and data already sit on the FINAL folded state of
    the migration set. Replaying such a file is wrong, not just noisy: the
    sh186ta01 signature was V134 (drop constraint + re-add CHECK IN (1..4))
    failing with "ck_tool_exec_kind ... violated by some row" because the
    database carries the wider V335 value domain (kind 5 rows). The repo ships
    ten such superseded drop/add constraint pairs and unguarded seed inserts —
    every one would wedge the sequential replay in turn (whack-a-mole).

    Evidence rule per collision: the error names the file and is an
    embodiment/supersession class (already exists / violated by some row /
    duplicate key), so the file's effects are present or superseded — book it
    without re-executing and resume. Any other failure class (syntax, missing
    type, unexpected constraint content) keeps failing closed by name. The
    final judge stays object verification: if booking a file really lost an
    object the final state needs, repair/verify below names it.
    """
    last: RuntimeError | None = None
    for _ in range(_collision_resync_max()):
        try:
            return migrate_apply.apply(db, MIGRATIONS_DIR, allow_main=True)
        except RuntimeError as exc:
            text = str(exc)
            name = _FAILING_FILE_RE.match(text)
            if not name:
                raise
            booked = name.group(1)
            if not _COLLISION_ERROR_RE.search(text) and not _statement_is_transient_removal(
                    MIGRATIONS_DIR / booked, text):
                raise
            migrate_apply.record_files(db, [booked])
            print("collision resync: %s effects already embodied or superseded "
                  "by later files — recorded without re-executing" % booked)
            last = exc
    raise RuntimeError(
        "collision resync bound reached (%d files) without convergence — last "
        "collision: %s; inspect the ledger gap, the pipeline refuses to loop "
        "blind" % (_collision_resync_max(), last))


def env_sync(live_path, template_path):
    """Append every template key the live installer .env lacks (R69 self-heal:
    a missing config is filled on the spot with its shipped default, never
    printed as a human chore).

    Hard rules:
    - append-only: a key the operator already set (any value, even blank) is
      user configuration and stays byte-untouched (protected baseline);
    - one timestamped backup in front of every real write;
    - the report names keys only; live values are never echoed (secrets live
      in this file), template defaults are not secrets and may appear;
    - idempotent: the second pass appends nothing.
    Returns {"appended": [keys], "backup": path-or-None}."""
    import datetime
    live = Path(live_path)
    template = Path(template_path)
    if not template.is_file():
        raise RuntimeError(
            "config template %s is missing — the checkout is incomplete; run "
            "git pull (or the repair scenario) before the upgrade" % template)
    if not live.is_file():
        raise RuntimeError(
            "installer .env is missing at %s — this is not an installed "
            "checkout; finish the install scenario first" % live)
    def _keys(text):
        out = []
        for ln in text.splitlines():
            m = re.match(r"^([A-Za-z_][A-Za-z0-9_]*)=(.*)$", ln.strip())
            if m:
                out.append((m.group(1), m.group(2)))
        return out
    live_keys = {k for k, _ in _keys(live.read_text(encoding="utf-8", errors="replace"))}
    missing = [(k, v) for k, v in _keys(template.read_text(encoding="utf-8", errors="replace"))
               if k not in live_keys]
    if not missing:
        return {"appended": [], "backup": None}
    stamp = datetime.datetime.now(datetime.timezone.utc).strftime("%Y%m%dT%H%M%SZ")
    backup = live.with_name(live.name + ".bak-" + stamp)
    backup.write_text(live.read_text(encoding="utf-8", errors="replace"),
                      encoding="utf-8")
    with live.open("a", encoding="utf-8") as fh:
        fh.write("\n# ---- appended by upgrade env-sync %s (shipped defaults; "
                 "edit freely, the next sync never rewrites these) ----\n" % stamp)
        for key, value in missing:
            fh.write("%s=%s\n" % (key, value))
    return {"appended": [k for k, _ in missing], "backup": backup.name}


@progress.tracked("envsync")
def cmd_envsync(args):
    try:
        result = env_sync(REPO_ROOT / ".env", REPO_ROOT / ".env.example")
    except RuntimeError as exc:
        print("refused: %s" % exc, file=sys.stderr)
        return 1
    if not result["appended"]:
        print("env-sync: .env already carries every template key, nothing appended")
        return 0
    print("env-sync: %d new key(s) appended to .env with shipped defaults: %s "
          "(backup: %s; review the block and adjust values as needed — keys "
          "you keep are never rewritten by later syncs)"
          % (len(result["appended"]), ", ".join(result["appended"]), result["backup"]))
    return 0


def _profile_args(answers_file):
    tier = None
    try:
        with open(answers_file, encoding="utf-8") as fh:
            tier = json.load(fh).get("tier")
    except (OSError, ValueError):
        pass
    args = []
    for profile in resource_tiers.compose_profiles(tier):
        args += ["--profile", profile]
    return args


def _compose_base():
    return [os.environ.get("INSTALLKIT_COMPOSE_BIN", "").strip() or "docker",
            "compose", "-f", str(COMPOSE_FILE)]


@progress.tracked("images")
def cmd_images(args):
    if os.environ.get("INSTALLKIT_COMPOSE_BIN", "").strip():
        print("image build: skipped in compose substitute mode (test shape)")
        return 0
    profiles = _profile_args(args.answers_file)
    if not image_relay.ensure_for_compose(str(COMPOSE_FILE),
                                          profiles=profiles[1::3] or (),
                                          printer=print):
        print("new middleware images were not delivered — follow the recovery "
              "options printed above, then re-run the same command", file=sys.stderr)
        return 1
    rc = subprocess.run(_compose_base() + profiles + ["build"], cwd=str(REPO_ROOT),
                        env=compose_env.build_env()).returncode
    if rc != 0:
        print("image rebuild failed (exit %s) — the docker output above is the "
              "reason" % rc, file=sys.stderr)
    return rc


@progress.tracked("rollout")
def cmd_rollout(args):
    if os.environ.get("INSTALLKIT_COMPOSE_BIN", "").strip():
        print("rolling re-create: skipped in compose substitute mode (test shape)")
        return 0
    rc = subprocess.run(_compose_base() + _profile_args(args.answers_file)
                        + ["up", "-d"], cwd=str(REPO_ROOT),
                        env=compose_env.build_env()).returncode
    if rc != 0:
        print("rolling re-create failed (exit %s) — the docker output above names "
              "the service; after fixing, re-run the same command to resume" % rc,
              file=sys.stderr)
    return rc


@progress.tracked("probe")
def cmd_probe(args):
    _load_tree_env()
    deadline = time.time() + float(os.environ.get("UPGRADE_PROBE_TIMEOUT_S", "300"))
    url = s1_bootstrap.resolve_admin_base_url()
    while time.time() < deadline:
        if s1_bootstrap.admin_ready(url):
            try:
                head = _git("rev-parse", "--short", "HEAD")
            except RuntimeError:
                head = "unknown"
            print("upgrade verified: admin answers at %s (head %s); login and "
                  "demo entry follow the first-install guide" % (url, head))
            # mock serving-door ledger: advisory card reachability
            # check after the rollout, so an upgrade that changes the web image
            # or the mock keys reports the door state instead of leaving the
            # URL card silently pointing at a firewalled traffic port. The
            # upgrade converges the untouched factory card exactly like the
            # first install does — an upgrade that adds the web entry door must
            # stop advertising the firewalled traffic port, and only a row still
            # holding the factory default is ever moved.
            try:
                mock_door.cmd_check(argparse.Namespace(repo_root=str(REPO_ROOT), strict=False,
                                                       converge=True))
            except Exception as e:  # never let the ledger break the probe verdict
                print("mock door ledger skipped: %s" % e)
            return 0
        time.sleep(5)
    print("admin service still not answering at %s within the probe window — look "
          "at docker compose logs admin; after fixing, re-run the same command "
          "(completed checkpoints stay, only this step re-runs)" % url, file=sys.stderr)
    return 1


def _kernel_selftest(args):
    """Post-upgrade checkpoint: browser kernel must really launch and open a page."""
    import browser_kernel_selftest
    return browser_kernel_selftest.main(["probe"] if args.probe_only else ["ensure"])


def main(argv=None):
    parser = argparse.ArgumentParser(
        prog="upgrade_recipe.py",
        description="S6 upgrade implement (fetch / ledger baseline / migrate / "
                    "images / rollout / probe)")
    sub = parser.add_subparsers(dest="command", required=True)
    p_fetch = sub.add_parser("fetch")
    p_fetch.add_argument("--state-dir", required=True)
    p_fetch.set_defaults(func=cmd_fetch)
    p_head = sub.add_parser("current-head")
    p_head.set_defaults(func=cmd_current_head)
    p_base = sub.add_parser("baseline")
    p_base.add_argument("--state-dir", required=True)
    p_base.set_defaults(func=cmd_baseline)
    p_mig = sub.add_parser("migrate")
    p_mig.add_argument("--state-dir", default="")
    p_mig.set_defaults(func=cmd_migrate)
    p_env = sub.add_parser(
        "envsync",
        help="append template keys the live installer .env lacks (shipped "
             "defaults, append-only, one backup, never echoes values)")
    p_env.set_defaults(func=cmd_envsync)
    p_img = sub.add_parser("images")
    p_img.add_argument("--answers-file", required=True)
    p_img.set_defaults(func=cmd_images)
    p_roll = sub.add_parser("rollout")
    p_roll.add_argument("--answers-file", required=True)
    p_roll.set_defaults(func=cmd_rollout)
    p_probe = sub.add_parser("probe")
    p_probe.set_defaults(func=cmd_probe)
    p_status = sub.add_parser(
        "status",
        help="read-only upgrade anchor: installed commit against the target "
             "plus the migration ledger state (says when the version is "
             "already current instead of re-running the pipeline)")
    p_status.add_argument("--target", default="",
                          help="ref to compare against (default: the "
                               "remote-tracking branch of this checkout)")
    p_status.add_argument("--json", dest="as_json", action="store_true",
                          help="machine-readable payload for scripted consumers")
    p_status.set_defaults(func=cmd_status)
    p_kernel = sub.add_parser(
        "kernel-selftest",
        help="post-upgrade execution-chain kernel smoke + autonomous repair "
             "(the web run path must really open a page, not just answer HTTP)")
    p_kernel.add_argument("--probe-only", dest="probe_only", action="store_true")
    p_kernel.set_defaults(func=_kernel_selftest)
    args = parser.parse_args(argv)
    return args.func(args)


if __name__ == "__main__":
    sys.exit(main())
