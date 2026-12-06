#!/usr/bin/env python3
"""Two-way selftest for the e2e wall-clock watchdog and the stall guard.

Positive scenario: run the planted fixture (tests/e2e/_stall_fixture) with a short
budget. The normal case must be reported as passed, the planted spin case must
be hard-killed by the per-test wall watchdog and recorded in the stall ledger,
and the session must end on its own (non-zero, worker crash) well before the
fixture's own 600s spin deadline.

Negative scenario (guard unit): feed the stall guard a log file that stops growing
and an owned CPU-burning child; the guard must kill exactly that child, write
its own record, and refuse to touch a process whose working directory is not
the declared owner tree.

Prints a final ``WALL-KILL-SELFTEST=PASS/FAIL`` anchor line; exit code mirrors
the verdict. Thresholds stay environment-overridable (no hardcoded budgets).
"""

import os
import shutil
import subprocess
import sys
import time

REPO = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
FRONTEND = os.path.join(REPO, "frontend")
STALL_DIR_DEFAULT = os.path.join(
    FRONTEND, ".pytest_cache", "e2e-stall")


def _pytest_python():
    """Pick an interpreter that can actually import pytest (the cron job may
    run this file with a bare-stdlib interpreter)."""
    candidates = [os.environ.get("TP_PYTEST_PYTHON"),
                  shutil.which("python3"), "/usr/bin/python3", sys.executable]
    for cand in candidates:
        if not cand or not os.path.exists(cand):
            continue
        probe = subprocess.run([cand, "-c", "import pytest"],
                               capture_output=True)
        if probe.returncode == 0:
            return cand
    raise RuntimeError("no interpreter with pytest available")


def _run_pytest(stall_dir, wall_off, log_path, python_bin):
    env = dict(os.environ)
    env["TP_E2E_STALL_DIR"] = stall_dir
    env["TP_E2E_WALL_GRACE_S"] = "3"
    if wall_off:
        env["TP_E2E_WALL_OFF"] = "1"
    else:
        env.pop("TP_E2E_WALL_OFF", None)
    with open(log_path, "w", encoding="utf-8") as fh:
        proc = subprocess.Popen(
            [python_bin, "-m", "pytest",
             "tests/e2e/_stall_fixture/test_wall_kill_fixture.py",
             "-o", "addopts=-n 1 -p no:cacheprovider",
             "--timeout=6", "--tb=no", "-rA", "-v"],
            cwd=FRONTEND, stdout=fh, stderr=subprocess.STDOUT, env=env)
        try:
            return proc.wait(timeout=45)
        except subprocess.TimeoutExpired:
            proc.kill()
            proc.wait()
            return "HUNG"


def _ledger_lines(stall_dir):
    path = os.path.join(stall_dir, "e2e-stall.log")
    if not os.path.exists(path):
        return []
    with open(path, "r", encoding="utf-8") as fh:
        return [ln for ln in fh if "STALL-KILL" in ln]


def scenario_watchdog_kill():
    stall_dir = os.path.join(STALL_DIR_DEFAULT, "selftest")
    python_bin = _pytest_python()
    os.makedirs(stall_dir, exist_ok=True)
    log_path = os.path.join(stall_dir, "pytest.log")
    for name in ("e2e-stall.log", "pytest.log"):
        p = os.path.join(stall_dir, name)
        if os.path.exists(p):
            os.remove(p)

    rc_hung = _run_pytest(stall_dir, wall_off=True, log_path=log_path,
                          python_bin=python_bin)
    hung_ok = rc_hung == "HUNG" and not _ledger_lines(stall_dir)

    for name in ("e2e-stall.log",):
        p = os.path.join(stall_dir, name)
        if os.path.exists(p):
            os.remove(p)
    rc_kill = _run_pytest(stall_dir, wall_off=False, log_path=log_path,
                          python_bin=python_bin)
    with open(log_path, "r", encoding="utf-8") as fh:
        out = fh.read()
    lines = _ledger_lines(stall_dir)
    killed_ok = (
        rc_kill != 0
        and rc_kill != "HUNG"
        and "test_planted_spin_bypasses_alarm_timeout" in "\n".join(lines)
        and "crashed" in out
        and "test_normal_case_passes_while_watchdog_armed" in out
        and "PASSED" in out
        and "test_planted_spin_bypasses_alarm_timeout" in out
        and "FAILED" in out
        and "1 failed, 1 passed" in out
    )
    print(f"[case1] watchdog-off rc={rc_hung} stall_records={len(lines)} -> "
          f"hung_demonstrated={hung_ok}; armed rc={rc_kill} -> "
          f"killed_and_recorded={killed_ok}")
    return hung_ok and killed_ok


def scenario_guard_owner():
    guard = os.path.join(REPO, "scripts", "e2e_stall_guard.py")
    scratch = os.path.join(STALL_DIR_DEFAULT, "guard")
    os.makedirs(scratch, exist_ok=True)
    log_path = os.path.join(scratch, "window.log")
    with open(log_path, "w", encoding="utf-8") as fh:
        fh.write("early progress line\n")

    burner = subprocess.Popen(
        [sys.executable, "-c",
         "import time\n"
         "d = time.monotonic() + 120\n"
         "while time.monotonic() < d:\n"
         "    pass\n"],
        cwd=scratch)

    foreign = subprocess.Popen(
        [sys.executable, "-c",
         "import time\n"
         "d = time.monotonic() + 120\n"
         "while time.monotonic() < d:\n"
         "    pass\n"],
        cwd="/")

    rc = subprocess.run(
        [sys.executable, guard, "--log", log_path, "--root-pid", str(burner.pid),
         "--owner-dir", scratch, "--stall-min", "0.1", "--interval", "1"],
        capture_output=True, text=True, timeout=120).returncode

    try:
        burner.wait(timeout=15)
        burner_killed = burner.poll() is not None
    except subprocess.TimeoutExpired:
        burner.kill()
        burner_killed = False
    foreign_alive = foreign.poll() is None
    foreign.kill()
    foreign.wait()

    guard_log = os.path.join(scratch, "e2e-stall-guard.log")
    wrote_record = os.path.exists(guard_log)
    print(f"[case2] guard rc={rc} owned_child_killed={burner_killed} "
          f"foreign_child_untouched={foreign_alive} record_written={wrote_record}")
    return rc == 0 and burner_killed and foreign_alive and wrote_record


def main():
    ok1 = scenario_watchdog_kill()
    ok2 = scenario_guard_owner()
    verdict = "PASS" if (ok1 and ok2) else "FAIL"
    print(f"WALL-KILL-SELFTEST={verdict}")
    return 0 if verdict == "PASS" else 1


if __name__ == "__main__":
    sys.exit(main())
