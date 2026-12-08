# -*- coding: utf-8 -*-
"""Upgrade step progress reporter and the same-version anchor check.

Why these contracts exist: an upgrade that runs for minutes in silence makes
the operator wonder whether anything is alive, and a re-run of an
already-applied version must not walk the pipeline again. The reporter owns
the per-step visibility shape (step position, elapsed time, silence
heartbeat); the anchor owns the "current version equals target version"
comparison the command line and the web console both consume (single source,
so the two faces can never disagree).
"""

import json
import sys
from pathlib import Path

import pytest

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))

import progress  # noqa: E402
import upgrade_recipe as ur  # noqa: E402


class _NS:
    def __init__(self, **kw):
        self.__dict__.update(kw)


class _Clock:
    """Hand-driven clock so timing behaviour is asserted, not raced."""

    def __init__(self, start=1000.0):
        self.now = start

    def __call__(self):
        return self.now

    def advance(self, seconds):
        self.now += seconds


def _reporter(clock, lines, first_frame_ms=1000, beat_max_ms=8000, step="migrate"):
    return progress.StepProgress(step, clock=clock, printer=lines.append,
                                 first_frame_ms=first_frame_ms,
                                 beat_max_ms=beat_max_ms)


# --- reporter shape ---------------------------------------------------------

def test_step_banner_names_position_total_and_label():
    clock = _Clock()
    lines = []
    _reporter(clock, lines).begin()
    assert lines[0].startswith("[STEP 3/7]"), lines
    assert progress.STEP_LABELS["migrate"] in lines[0], lines


def test_step_order_matches_the_upgrade_pipeline():
    assert list(progress.STEP_ORDER) == ["fetch", "baseline", "migrate",
                                        "envsync", "images", "rollout", "probe"]
    assert set(progress.STEP_LABELS) == set(progress.STEP_ORDER)


def test_first_frame_threshold_reads_env_and_survives_garbage(monkeypatch):
    monkeypatch.delenv("UPGRADE_PROGRESS_FIRST_FRAME_MS", raising=False)
    assert progress.first_frame_ms() == progress.DEFAULT_FIRST_FRAME_MS
    assert progress.DEFAULT_FIRST_FRAME_MS == 2000
    monkeypatch.setenv("UPGRADE_PROGRESS_FIRST_FRAME_MS", "250")
    assert progress.first_frame_ms() == 250
    monkeypatch.setenv("UPGRADE_PROGRESS_FIRST_FRAME_MS", "soon")
    assert progress.first_frame_ms() == progress.DEFAULT_FIRST_FRAME_MS


def test_beat_max_threshold_reads_env(monkeypatch):
    monkeypatch.delenv("UPGRADE_PROGRESS_BEAT_MAX_MS", raising=False)
    assert progress.beat_max_ms() == progress.DEFAULT_BEAT_MAX_MS
    monkeypatch.setenv("UPGRADE_PROGRESS_BEAT_MAX_MS", "60000")
    assert progress.beat_max_ms() == 60000


# --- silence heartbeat ------------------------------------------------------

def test_beat_fires_only_after_the_silence_window():
    clock = _Clock()
    lines = []
    rep = _reporter(clock, lines, first_frame_ms=1000)
    rep.begin()
    clock.advance(0.4)
    assert rep.beat_if_silent() is False
    assert len(lines) == 1
    clock.advance(0.9)
    assert rep.beat_if_silent() is True
    assert len(lines) == 2
    assert "still running" in lines[1]
    assert "1.3s" in lines[1], lines[1]


def test_beat_waits_longer_each_time_and_stops_at_the_cap():
    clock = _Clock()
    lines = []
    rep = _reporter(clock, lines, first_frame_ms=1000, beat_max_ms=2000)
    rep.begin()
    clock.advance(1.0)
    assert rep.beat_if_silent() is True
    clock.advance(1.0)
    assert rep.beat_if_silent() is False, "second beat waits the doubled window"
    clock.advance(1.1)
    assert rep.beat_if_silent() is True, "second beat after 2.1s"
    clock.advance(1.0)
    assert rep.beat_if_silent() is False
    clock.advance(1.1)
    assert rep.beat_if_silent() is True, "cap reached: beats every 2s from here"


def test_output_activity_postpones_the_beat():
    clock = _Clock()
    lines = []
    rep = _reporter(clock, lines, first_frame_ms=1000)
    rep.begin()
    for _ in range(5):
        clock.advance(0.6)
        rep.note()
        assert rep.beat_if_silent() is False
    assert lines == [lines[0]]


def test_finish_reports_step_and_total_elapsed_time():
    clock = _Clock()
    lines = []
    rep = _reporter(clock, lines)
    rep.begin()
    clock.advance(3.4)
    rep.finish(0)
    assert "done in 3.4s" in lines[-1], lines
    assert "FAILED" not in lines[-1]


def test_finish_names_a_failing_step_and_its_exit_code():
    clock = _Clock()
    lines = []
    rep = _reporter(clock, lines, step="rollout")
    rep.begin()
    clock.advance(12.0)
    rep.finish(1)
    assert "FAILED" in lines[-1]
    assert "12.0s" in lines[-1], lines[-1]
    assert "exit 1" in lines[-1], lines[-1]


# --- the wrapping the upgrade commands actually use -------------------------

def test_run_emits_banner_heartbeat_and_finish_for_a_silent_step(monkeypatch, capsys):
    monkeypatch.setenv("UPGRADE_PROGRESS_FIRST_FRAME_MS", "40")
    monkeypatch.setenv("UPGRADE_PROGRESS_BEAT_MAX_MS", "80")
    real_sleep = __import__("time").sleep

    def body():
        real_sleep(0.25)
        return 0

    rc = progress.run("probe", body)
    assert rc == 0
    out = capsys.readouterr().out
    assert "[STEP 7/7]" in out
    assert "still running" in out, "a silent step must show it is alive"
    assert "done in" in out


def test_run_keeps_a_chatty_step_quiet(monkeypatch, capsys):
    monkeypatch.setenv("UPGRADE_PROGRESS_FIRST_FRAME_MS", "200")
    real_time = __import__("time")

    def body():
        for _ in range(20):
            print("work: line")
            real_time.sleep(0.02)
        return 0

    rc = progress.run("migrate", body)
    out = capsys.readouterr().out
    assert rc == 0
    assert out.count("work: line") == 20
    assert "still running" not in out, "regular output already proves the step is alive"


def test_run_propagates_failure_and_closes_the_step_line(monkeypatch, capsys):
    monkeypatch.setenv("UPGRADE_PROGRESS_FIRST_FRAME_MS", "5000")

    def body():
        return 2

    assert progress.run("baseline", body) == 2
    out = capsys.readouterr().out
    assert "FAILED" in out and "exit 2" in out


def test_run_passes_the_returned_object_through_for_command_bodies(monkeypatch, capsys):
    monkeypatch.setenv("UPGRADE_PROGRESS_FIRST_FRAME_MS", "5000")
    marker = {"applied": 3}
    assert progress.run("migrate", lambda: marker) is marker
    assert progress.run("migrate", lambda: marker) is marker
    capsys.readouterr()


def test_upgrade_commands_are_wired_to_the_reporter():
    for step in progress.STEP_ORDER:
        fn = getattr(ur, "cmd_" + step, None)
        assert fn is not None, "upgrade command missing: " + step
        assert getattr(fn, "__wrapped__", None) is not None, (
            step + " is not tracked: it would run with no progress line")


def test_tracked_steps_keep_their_original_signature():
    assert ur.cmd_probe.__name__ == "cmd_probe"
    assert list(ur.cmd_fetch.__code__.co_varnames[:ur.cmd_fetch.__code__.co_argcount]) == ["args"]


# --- the same-version anchor (read-only) ------------------------------------

def _fake_git(mapping):
    def call(*args):
        key = " ".join(args)
        for pattern, value in mapping.items():
            if pattern in key:
                return value
        return ""
    return call


def _wire_clean_anchor(monkeypatch, head="a" * 40, target="a" * 40,
                       on_disk=("V900__new_table.sql",), applied=("V900__new_table.sql",)):
    monkeypatch.setattr(ur, "_git", _fake_git({
        "rev-parse --abbrev-ref HEAD": "main",
        "rev-parse HEAD": head,
        "rev-parse --short HEAD": head[:7],
        "rev-parse --verify": target,
        "describe": "v0.1.0-12-g" + head[:7],
    }))
    monkeypatch.setattr(progress, "list_migrations", lambda: [Path(n) for n in on_disk],
                        raising=False)
    monkeypatch.setattr(ur.migrate_apply, "list_migrations",
                        lambda d: [Path(p) for p in on_disk])
    monkeypatch.setattr(ur, "_resolve_db", lambda: "testpike_slot2")
    monkeypatch.setattr(ur.migrate_apply, "_applied_names", lambda db: set(applied))


def test_status_already_target_when_head_and_ledger_are_current(monkeypatch, capsys):
    _wire_clean_anchor(monkeypatch)
    rc = ur.cmd_status(_NS(state_dir="", target="", as_json=False))
    out = capsys.readouterr().out
    assert rc == 0
    assert progress.VERDICT_ALREADY_TARGET in out
    assert "nothing to apply" in out, out
    assert "no writes" in out, "must state that the check itself changed nothing"


def test_status_names_the_moved_code_when_the_remote_is_ahead(monkeypatch, capsys):
    _wire_clean_anchor(monkeypatch, target="b" * 40)
    rc = ur.cmd_status(_NS(state_dir="", target="", as_json=False))
    out = capsys.readouterr().out
    assert rc == 0
    assert progress.VERDICT_UPGRADE_AVAILABLE in out
    assert ("ahead" in out) or ("behind" in out), out


def test_status_names_the_database_when_the_ledger_is_behind(monkeypatch, capsys):
    _wire_clean_anchor(monkeypatch, applied=())
    rc = ur.cmd_status(_NS(state_dir="", target="", as_json=False))
    out = capsys.readouterr().out
    assert rc == 0
    assert progress.VERDICT_SCHEMA_PENDING in out
    assert "V900__new_table.sql" in out, "pending migration files are named one by one"


def test_status_cannot_prove_the_anchor_names_the_reason_and_the_fix(monkeypatch, capsys):
    _wire_clean_anchor(monkeypatch)

    def refuse(db):
        raise RuntimeError("connection to server on localhost failed")

    monkeypatch.setattr(ur.migrate_apply, "_applied_names", refuse)
    rc = ur.cmd_status(_NS(state_dir="", target="", as_json=False))
    err = capsys.readouterr().err
    assert rc == 1
    assert progress.VERDICT_UNKNOWN in err
    assert "connection to server" in err, "the real reason is quoted, not swallowed"
    assert "repair" in err, "a fix entry is named"
    assert "migrations on disk" in err, "the readable half of the anchor is still reported"


def test_status_reports_a_real_branch_name(monkeypatch, capsys):
    """git rev-parse echoes an unparsed argument instead of failing, so a
    split mistake would publish the argument text as the branch name."""
    _wire_clean_anchor(monkeypatch)
    ur.cmd_status(_NS(state_dir="", target="", as_json=True))
    payload = json.loads(capsys.readouterr().out)
    assert payload["branch"] == "main"
    assert " " not in payload["branch"]


def test_status_json_is_a_machine_contract(monkeypatch, capsys):
    _wire_clean_anchor(monkeypatch)
    ur.cmd_status(_NS(state_dir="", target="", as_json=True))
    payload = json.loads(capsys.readouterr().out)
    assert payload["verdict"] == progress.VERDICT_ALREADY_TARGET
    assert set(payload) >= {"head", "target", "branch", "build_version",
                            "database", "ledger_applied", "pending"}
    assert payload["database"] == "testpike_slot2"


def test_status_honours_an_explicit_target_ref(monkeypatch, capsys):
    _wire_clean_anchor(monkeypatch, target="c" * 40)
    ur.cmd_status(_NS(state_dir="", target="release/v2", as_json=True))
    payload = json.loads(capsys.readouterr().out)
    assert payload["verdict"] == progress.VERDICT_UPGRADE_AVAILABLE
    assert payload["target_ref"] == "release/v2"


def test_status_is_read_only(monkeypatch):
    """The anchor check is polled by the web console: it must never write."""
    _wire_clean_anchor(monkeypatch)

    def forbidden(*a, **kw):
        raise AssertionError("status triggered a mutating call")

    monkeypatch.setattr(ur.migrate_apply, "apply", forbidden)
    monkeypatch.setattr(ur.migrate_apply, "mark_baseline", forbidden)
    monkeypatch.setattr(ur.migrate_apply, "_run_file", forbidden)
    monkeypatch.setattr(ur, "_git_stream", forbidden)
    monkeypatch.setattr(ur, "_write_heads", forbidden)
    assert ur.cmd_status(_NS(state_dir="", target="", as_json=True)) == 0
