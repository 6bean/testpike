"""Two-way proof that the e2e conftest caps xdist workers for real.

Each scenario boots a genuine pytest session against the tests/e2e conftest
and counts the DISTINCT worker ids that executed the recorded cases, so the
verdict reads what xdist actually froze rather than the clamp's log line
(the printed line stayed true while 4 workers still ran, starved whole
families and burned minutes).

Scenarios:
* declared ``-n 4`` with the shipped cap 2 -> exactly 2 workers ran;
* declared ``-n 4`` with TP_E2E_MAX_WORKERS=1 -> exactly 1 worker ran
  (the hot knob, the negative side: a cap that never bites is dead code);
* declared ``-n 2`` with the shipped cap -> exactly 2 workers ran and the
  session is green (the shape every current window recipe uses).

Lower bounds are asserted on purpose: an accidental in-process run would
show a single worker and must not pass the -n 4 scenario.
"""
import os
import subprocess
import sys
import tempfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
from e2e_wall_kill_selftest import FRONTEND, _pytest_python

FIXTURE = "tests/e2e/_clamp_fixture/test_worker_clamp_fixture.py"


def _run_session(declared: int, cap_env):
    """(returncode, distinct worker ids, combined output) of one session."""
    fd, ledger = tempfile.mkstemp(prefix="tp-clamp-ledger.", suffix=".log")
    os.close(fd)
    os.unlink(ledger)  # the fixture creates it on first write
    env = dict(os.environ)
    env["TP_E2E_CLAMP_LEDGER"] = ledger
    if cap_env is None:
        env.pop("TP_E2E_MAX_WORKERS", None)
    else:
        env["TP_E2E_MAX_WORKERS"] = str(cap_env)
    try:
        proc = subprocess.run(
            [_pytest_python(), "-m", "pytest", FIXTURE,
             "-o", f"addopts=-n {declared} -p no:cacheprovider",
             "--timeout=30", "--tb=short", "-q"],
            cwd=FRONTEND, capture_output=True, text=True, env=env,
            timeout=240, check=False)
    except subprocess.TimeoutExpired:
        return "TIMEOUT", set(), ""
    finally:
        workers = set()
        if os.path.exists(ledger):
            with open(ledger, encoding="utf-8") as fh:
                workers = {ln.strip() for ln in fh if ln.strip()}
            os.unlink(ledger)
    return proc.returncode, workers, proc.stdout + proc.stderr


def _verdict(name, ok, detail):
    print(f"[{name}] {'PASS' if ok else 'FAIL'} {detail}")
    return ok


def main() -> int:
    rc, workers, out = _run_session(4, None)
    ok1 = rc == 0 and len(workers) == 2 and "-> 2" in out
    if not _verdict("clamp-n4-to-2", ok1,
                    f"rc={rc} workers={sorted(workers)}") and out:
        print(out[-800:])

    rc, workers, out = _run_session(4, 1)
    ok2 = rc == 0 and len(workers) == 1 and "-> 1" in out
    if not _verdict("hot-knob-n4-to-1", ok2,
                    f"rc={rc} workers={sorted(workers)}") and out:
        print(out[-800:])

    rc, workers, out = _run_session(2, None)
    ok3 = rc == 0 and len(workers) == 2
    if not _verdict("recipe-shape-n2", ok3,
                    f"rc={rc} workers={sorted(workers)}") and out:
        print(out[-800:])

    ok4 = _run_shard_audit()
    verdict = "PASS" if (ok1 and ok2 and ok3 and ok4) else "FAIL"
    print(f"WORKER-CLAMP-SELFTEST={verdict}")
    return 0 if verdict == "PASS" else 1


def _run_shard_audit() -> bool:
    """The shared literal auditor ships its own embedded fixtures (R40: one
    rule source for the launcher warning and the contract test)."""
    out = subprocess.run(
        [sys.executable,
         str(Path(str(FRONTEND)).resolve().parent
             / "tools" / "ops" / "e2e_worker_literal_audit.py"),
         "--selftest"],
        capture_output=True, text=True, timeout=60, check=False)
    ok = out.returncode == 0 and "AUDIT-SELFTEST=PASS" in out.stdout
    _verdict("literal-audit-selftest", ok, out.stdout.strip().splitlines()
             [-1] if out.stdout else f"rc={out.returncode}")
    return ok


if __name__ == "__main__":
    sys.exit(main())
