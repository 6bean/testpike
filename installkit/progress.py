# -*- coding: utf-8 -*-
"""Upgrade step progress reporter and the shared upgrade vocabulary.

Why this exists: a database migration or an image rebuild can stay quiet for
minutes. Silence on a long-running upgrade is indistinguishable from a hang,
so the operator either waits blind or kills a step that is still working.
This module gives every upgrade step the same three visible facts —
its position in the pipeline, that it is still alive while it produces no
output, and what it cost — and it owns the verdict words the command line and
the web console both report, so the two faces can never drift apart.

Ownership split (deliberate, do not widen): checkpoint/resume stays in
install.sh `run_step`. Nothing here records or reads checkpoints; this module
only renders progress. Two resume implementations would disagree after the
first crash and that is worse than no progress lines at all.

Every threshold is an environment key so an operator can retune without a
rebuild (hot-updatable, no hard-coded values at the call sites):

  UPGRADE_PROGRESS_FIRST_FRAME_MS  silence that triggers the first heartbeat
  UPGRADE_PROGRESS_BEAT_MAX_MS     longest gap between two heartbeats
  UPGRADE_PROGRESS_POLL_MS         how often the watcher looks at the clock
"""
from __future__ import annotations

import functools
import os
import sys
import threading
import time

DEFAULT_FIRST_FRAME_MS = 2000
DEFAULT_BEAT_MAX_MS = 30000
DEFAULT_POLL_MS = 100

# Pipeline order, single source for the "STEP k/N" numbering. install.sh
# invokes one subcommand per step; the names match those subcommands.
STEP_ORDER = ("fetch", "baseline", "migrate", "envsync", "images", "rollout", "probe")
STEP_LABELS = {
    "fetch": "Fetch the published code",
    "baseline": "Migration ledger baseline",
    "migrate": "Apply new database migrations",
    "envsync": "Sync new configuration keys into .env",
    "images": "Rebuild application images",
    "rollout": "Rolling service re-create",
    "probe": "Post-upgrade health check",
}

# Anchor verdicts (R72: repeating an upgrade on the version you already run
# must be reported as such instead of re-initialising anything).
VERDICT_ALREADY_TARGET = "ALREADY_TARGET"
VERDICT_UPGRADE_AVAILABLE = "UPGRADE_AVAILABLE"
VERDICT_SCHEMA_PENDING = "SCHEMA_PENDING"
VERDICT_UNKNOWN = "ANCHOR_UNKNOWN"


def _env_ms(key: str, default: int) -> int:
    """Positive integer from the environment, falling back to the shipped
    default when unset or unparsable (a typo must not disable progress)."""
    raw = os.environ.get(key, "")
    try:
        value = int(float(raw.strip()))
    except (TypeError, ValueError, AttributeError):
        return default
    return value if value > 0 else default


def _as_seconds(explicit, default_ms: int, env_key: str) -> float:
    """Caller override wins; otherwise the environment key, then the default."""
    if explicit is not None:
        return max(float(explicit), 1.0) / 1000.0
    return _env_ms(env_key, default_ms) / 1000.0


def first_frame_ms() -> int:
    return _env_ms("UPGRADE_PROGRESS_FIRST_FRAME_MS", DEFAULT_FIRST_FRAME_MS)


def beat_max_ms() -> int:
    return _env_ms("UPGRADE_PROGRESS_BEAT_MAX_MS", DEFAULT_BEAT_MAX_MS)


def poll_interval_s() -> float:
    return max(_env_ms("UPGRADE_PROGRESS_POLL_MS", DEFAULT_POLL_MS) / 1000.0, 0.01)


def position(step: str) -> tuple[int, int]:
    """1-based position of a step and the pipeline total."""
    total = len(STEP_ORDER)
    if step not in STEP_ORDER:
        return total, total
    return STEP_ORDER.index(step) + 1, total


def banner(step: str) -> str:
    index, total = position(step)
    label = STEP_LABELS.get(step, step)
    return "[STEP %d/%d] %s" % (index, total, label)


def _seconds(value: float) -> str:
    return "%.1fs" % max(value, 0.0)


class StepProgress:
    """Progress lines for one pipeline step (clock and printer injectable)."""

    def __init__(self, step, clock=time.monotonic, printer=print,
                 first_frame_ms=None, beat_max_ms=None):
        self.step = step
        self._clock = clock
        self._emit = printer
        self._started = None
        self._last_activity = None
        self._window_s = _as_seconds(first_frame_ms, DEFAULT_FIRST_FRAME_MS,
                                     "UPGRADE_PROGRESS_FIRST_FRAME_MS")
        self._cap_s = _as_seconds(beat_max_ms, DEFAULT_BEAT_MAX_MS,
                                  "UPGRADE_PROGRESS_BEAT_MAX_MS")

    def begin(self):
        self._started = self._clock()
        self._last_activity = self._started
        self._emit("%s: started" % banner(self.step))

    def note(self):
        """Record that the step produced output, so no heartbeat is needed."""
        if self._last_activity is not None:
            self._last_activity = self._clock()

    def beat_if_silent(self) -> bool:
        """Print a heartbeat once the step has been silent past the window.

        Each beat doubles the wait (capped), so a long step stays visibly
        alive without flooding the log.
        """
        now = self._clock()
        idle = now - (self._last_activity or now)
        if idle < self._window_s:
            return False
        total = now - (self._started or now)
        self._emit("%s: still running (%s without output, %s total)"
                   % (banner(self.step), _seconds(idle), _seconds(total)))
        self._last_activity = now
        self._window_s = min(self._window_s * 2, self._cap_s)
        return True

    def finish(self, outcome):
        if self._started is None:
            self.begin()
        elapsed = self._clock() - self._started
        if isinstance(outcome, BaseException):
            self._emit("%s: FAILED after %s (%s: %s)"
                       % (banner(self.step), _seconds(elapsed),
                          type(outcome).__name__, outcome))
        elif isinstance(outcome, int) and outcome != 0:
            self._emit("%s: FAILED after %s (exit %s)"
                       % (banner(self.step), _seconds(elapsed), outcome))
        else:
            self._emit("%s: done in %s" % (banner(self.step), _seconds(elapsed)))

    def observe_stdout(self):
        """Route stdout writes through note(); returns the restore callback.

        Output is the liveness signal, so a step that keeps printing never
        needs a heartbeat.
        """
        original = sys.stdout
        note = self.note

        class _Observer:
            def write(self, data):
                if data:
                    note()
                return original.write(data)

            def flush(self):
                return original.flush()

            def __getattr__(self, name):
                return getattr(original, name)

        sys.stdout = _Observer()

        def restore():
            sys.stdout = original
        return restore


def _watch(reporter: StepProgress, stop: threading.Event) -> None:
    while not stop.wait(poll_interval_s()):
        reporter.beat_if_silent()


def run(step: str, action):
    """Run one upgrade step while reporting position, liveness and cost.

    The action's return value passes through untouched: command bodies keep
    their exit-code contract, and 0 (or any non-integer) reads as success.
    Exceptions are reported and re-raised — progress must never swallow a
    failure the caller has to react to.
    """
    reporter = StepProgress(step)
    reporter.begin()
    stop = threading.Event()
    watcher = threading.Thread(target=_watch, args=(reporter, stop), daemon=True)
    restore = reporter.observe_stdout()
    watcher.start()
    outcome, error = None, None
    try:
        outcome = action()
    except BaseException as exc:  # noqa: BLE001 - reported, then re-raised
        error = exc
    finally:
        stop.set()
        watcher.join(timeout=2.0)
        restore()
    reporter.finish(error if error is not None else outcome)
    if error is not None:
        raise error
    return outcome


def tracked(step: str):
    """Decorator: run a command body through the shared progress reporter.

    Keeps the wrapped signature intact, so tests and install.sh call the
    command exactly as before.
    """
    def decorate(fn):
        @functools.wraps(fn)
        def wrapper(args):
            return run(step, lambda: fn(args))
        return wrapper
    return decorate
