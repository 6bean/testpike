"""Bidirectional fixture for the per-test wall-clock watchdog.

This directory sits in pytest.ini ``norecursedirs``, so the normal suite never
collects it. Only scripts/e2e_wall_kill_selftest.py runs it on purpose:

* the first case proves an ordinary test passes untouched while the watchdog
  is armed (no false kill);
* the second case reproduces the measured milestone-window stall shape: the
  alarm channel is neutralised and the main thread busy-spins, so the
  pytest-timeout signal method is physically bypassed and the worker keeps a
  full core for minutes with no result lines.

Expected behaviour with the watchdog armed: the spin case is process-killed
(``os._exit``) after its own timeout budget plus the declared grace, and the
nodeid lands in the stall ledger before the worker dies. Expected behaviour
with the watchdog off (the red side of this package): the session hangs until
an external window timeout kills it.
"""

import signal
import time


def test_normal_case_passes_while_watchdog_armed():
    assert 2 + 2 == 4


def test_planted_spin_bypasses_alarm_timeout():
    # Neutralising SIGALRM models a driver/loop that swallows or replaces the
    # timeout signal, which is why signal-based interruption alone cannot
    # guarantee the window terminates.
    try:
        signal.signal(signal.SIGALRM, signal.SIG_IGN)
    except (ValueError, OSError, AttributeError):
        pass
    deadline = time.monotonic() + 600
    while time.monotonic() < deadline:
        pass
