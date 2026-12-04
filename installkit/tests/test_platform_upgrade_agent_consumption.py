# -*- coding: utf-8 -*-
"""service-agent consumption of the whole-platform upgrade command (R72).

Locked semantics:
- command type "platform-upgrade" carries a version pin only (no artifact,
  no sha256): a missing target_version is refused with the missing key named
  and the pipeline is never entered;
- the version anchor is checked FIRST through upgrade_recipe's read-only
  anchor (single source): ALREADY_TARGET = honest no-op receipt, zero
  pipeline invocations, so repeating the same upgrade has zero impact
  (repeated click / repeated command guard, R72-6);
- execution delegates to the unified pipeline owner: the agent spawns
  install.sh --scenario=upgrade (checkpoints and resume semantics live on
  the install.sh side, never re-implemented here, R40);
- every [STEP k/N] banner line (started / done / failed / heartbeat) is
  forwarded through the progress reporter, so the web console tail window
  sees per-step position without a manual refresh (R62);
- a failing pipeline lands a receipt that names the step, quotes its failure
  line and gives the literal resume command plus the repair entry (R63);
- an unreadable anchor is stated honestly in the receipt but still lets the
  pipeline run (the pipeline's own gates refuse unsafe states).

L2 injects anchor/pipeline/progress (git, bash and HTTP are environment
facilities); the real chain is proven at the package-level window per
layering.
"""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import progress
import service_agent as sa

UPGRADE_TYPE = "platform-upgrade"


class _Env:
    """Injectable environment: scripted anchor, scripted pipeline runner,
    recorded progress events."""

    def __init__(self, anchor=None, pipeline_rc=0, pipeline_lines=()):
        self.root = Path("/nonexistent-root")
        self.fetch_calls = []
        self.spawn_calls = []
        self.progress_events = []
        self.pipeline_calls = []
        self._anchor = anchor
        self._pipeline_rc = pipeline_rc
        self._pipeline_lines = list(pipeline_lines)
        self.probe = lambda url: True
        self.sleep = lambda seconds: None
        self.state_dir = None

    # shared key-presence gate reads these attributes through getattr
    def anchor(self, target_ref):
        return self._anchor

    def pipeline(self, argv, on_line):
        self.pipeline_calls.append(list(argv))
        for line in self._pipeline_lines:
            on_line(line)
        return self._pipeline_rc, list(self._pipeline_lines)

    def progress(self, cmd, step, message):
        self.progress_events.append((step, message))


def _cmd(target_version="abc123def456"):
    payload = {"target_version": target_version}
    return {"id": 77, "claimedBy": "claimer-1", "commandType": UPGRADE_TYPE,
            "payload": payload}


_FULL_BANNERS = [
    "[STEP 1/6] Fetch the published code: started",
    "[STEP 1/6] Fetch the published code: done in 2.1s",
    "[STEP 2/6] Migration ledger baseline: started",
    "[STEP 2/6] Migration ledger baseline: done in 0.4s",
    "[STEP 3/6] Apply new database migrations: started",
    "[STEP 3/6] Apply new database migrations: done in 12.6s",
    "[STEP 4/6] Rebuild application images: started",
    "[STEP 4/6] Rebuild application images: done in 88.0s",
    "[STEP 5/6] Rolling service re-create: started",
    "[STEP 5/6] Rolling service re-create: done in 41.2s",
    "[STEP 6/6] Post-upgrade health check: started",
    "[STEP 6/6] Post-upgrade health check: done in 6.5s",
]


def _anchor(verdict, **over):
    info = {"head": "a" * 40, "branch": "main", "target": "b" * 40,
            "target_ref": "origin/main", "build_version": "v0.2.0",
            "database": "testpike", "ledger_applied": 291,
            "migrations_total": 291, "pending": [], "note": "",
            "verdict": verdict, "reason": ""}
    info.update(over)
    return info


# ── fail-closed payload gate ─────────────────────────────────────────────────

def test_missing_target_version_is_refused_and_pipeline_never_runs():
    env = _Env(anchor=_anchor(progress.VERDICT_UPGRADE_AVAILABLE))
    cmd = {"id": 1, "commandType": UPGRADE_TYPE, "payload": {}}
    result = sa.execute_command(cmd, env)
    assert result.success is False
    assert "target_version" in result.detail
    assert env.pipeline_calls == []


def test_agent_domain_refusal_lists_the_platform_upgrade_type():
    env = _Env(anchor=_anchor(progress.VERDICT_ALREADY_TARGET))
    result = sa.execute_command({"id": 2, "commandType": "engine-install",
                                 "payload": {}}, env)
    assert result.success is False
    assert UPGRADE_TYPE in result.detail


# ── version anchor first (repeated upgrade = zero impact) ───────────────────

def test_already_target_anchor_gives_honest_noop_without_pipeline():
    env = _Env(anchor=_anchor(progress.VERDICT_ALREADY_TARGET))
    result = sa.execute_command(_cmd(), env)
    assert result.success is True
    assert "already" in result.detail.lower()
    assert progress.VERDICT_ALREADY_TARGET in result.detail
    assert env.pipeline_calls == []


# ── pipeline execution is delegated to the single-source owner ──────────────

def test_upgrade_available_runs_the_unified_pipeline_once():
    env = _Env(anchor=_anchor(progress.VERDICT_UPGRADE_AVAILABLE),
               pipeline_lines=_FULL_BANNERS)
    result = sa.execute_command(_cmd(), env)
    assert result.success is True
    assert len(env.pipeline_calls) == 1
    argv = env.pipeline_calls[0]
    assert any(a == "--scenario=upgrade" for a in argv)
    assert argv[0].endswith("install.sh") or "--scenario=upgrade" in argv[-1]


def test_every_step_banner_is_forwarded_as_progress_event():
    env = _Env(anchor=_anchor(progress.VERDICT_UPGRADE_AVAILABLE),
               pipeline_lines=_FULL_BANNERS)
    sa.execute_command(_cmd(), env)
    assert len(env.progress_events) == len(_FULL_BANNERS)
    first_step, first_msg = env.progress_events[0]
    assert "STEP 1/6" in first_msg
    positions = [msg for _, msg in env.progress_events]
    assert any("STEP 6/6" in msg for msg in positions)


def test_schema_pending_anchor_also_enters_the_pipeline():
    env = _Env(anchor=_anchor(progress.VERDICT_SCHEMA_PENDING,
                               pending=["V999__x.sql"]),
               pipeline_lines=_FULL_BANNERS)
    result = sa.execute_command(_cmd(), env)
    assert result.success is True
    assert len(env.pipeline_calls) == 1


# ── failure receipt: step named, cause quoted, resume entry literal (R63) ───

def test_failed_pipeline_names_the_step_and_gives_the_resume_entry():
    failing = _FULL_BANNERS[:5] + [
        "[STEP 3/6] Apply new database migrations: FAILED after 3.2s (exit 1)",
        "Step [Apply new database migrations] failed -- cause and fix entry "
        "are in the output above and this log; after fixing, rerun the same "
        "command to resume from the checkpoint",
    ]
    env = _Env(anchor=_anchor(progress.VERDICT_UPGRADE_AVAILABLE),
               pipeline_rc=1, pipeline_lines=failing)
    result = sa.execute_command(_cmd(), env)
    assert result.success is False
    assert "migrate" in result.detail
    assert "bash installkit/install.sh --scenario=upgrade" in result.detail
    assert "FAILED after" in result.detail
    steps = [step for step, _ in env.progress_events]
    assert "migrate" in steps
    assert any("FAILED" in msg for _, msg in env.progress_events)


# ── unreadable anchor: stated honestly, pipeline still authoritative ────────

def test_unknown_anchor_is_stated_in_receipt_and_pipeline_still_runs():
    env = _Env(anchor=_anchor(progress.VERDICT_UNKNOWN,
                              reason="database unreachable"),
               pipeline_lines=_FULL_BANNERS)
    result = sa.execute_command(_cmd(), env)
    assert result.success is True
    assert len(env.pipeline_calls) == 1
    assert progress.VERDICT_UNKNOWN in result.detail or "anchor" in result.detail.lower()


# ── progress transport shape (reuses the enroll-token channel) ──────────────

def test_post_progress_uses_the_commands_progress_endpoint(monkeypatch):
    calls = []

    class _FakeClient:
        @staticmethod
        def _post(base_url, path, token, fingerprint, extra=None):
            calls.append((base_url, path, token, fingerprint, extra))
            return {"code": "0", "data": {}}

        @staticmethod
        def machine_fingerprint():
            return "fp-1"

    monkeypatch.setattr(sa, "_client", lambda: _FakeClient)
    sa.post_progress("http://api:8082", 77, "claimer-1", "migrate",
                     "[STEP 3/6] apply new migrations: started", "tok-1")
    base_url, path, token, fingerprint, extra = calls[0]
    assert path == "/internal/cluster/commands/progress"
    assert extra["commandId"] == 77 and extra["claimerId"] == "claimer-1"
    assert extra["step"] == "migrate"
    assert extra["message"].startswith("[STEP 3/6]")
