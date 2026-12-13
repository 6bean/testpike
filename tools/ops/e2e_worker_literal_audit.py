"""Shared rule source for E2E window worker-count literals.

Two surfaces need the same judgement: the verification window launcher warns
when a recipe hand-writes a pytest worker count above the effective clamp,
and the memory-budget contract test fails the suite when any tracked recipe
does. Keeping one implementation (R40) stops the launcher from ever
disagreeing with the gate.

Detection rules:
* only lines that invoke pytest count, so ``flock -n 9``, ``tail -n 40`` or
  ``redis-cli -n 4`` are never read as a worker request;
* backslash-newline continuations are folded first, because real recipes
  split the pytest call across lines and the flag must stay attributed.

Run with --selftest for the embedded two-way fixtures (must catch an
over-budget call, must ignore other tools' flags, must fold continuations).
The launcher path always exits 0: the runtime clamp in the e2e conftest is
what actually bounds the machine, this audit only names misleading literals.
"""
import argparse
import re
import sys

N_FLAG = re.compile(r"(?:^|\s)-n\s+(\d+)(?=\s|$)")

DEFAULT_CAP = 2


def fold_continuations(text: str) -> str:
    """Join backslash-continued lines so flags land on the pytest line."""
    return text.replace("\\\n", " ")


def over_budget_counts(line: str, budget: int = DEFAULT_CAP) -> list:
    """Worker counts this line asks pytest for that exceed the budget."""
    if "pytest" not in line:
        return []
    counts = [int(m.group(1)) for m in N_FLAG.finditer(line)]
    return [c for c in counts if c > budget]


def audit_text(label: str, text: str, budget: int) -> list:
    """(label, snippet, value) rows for every over-budget pytest line."""
    rows = []
    for line in fold_continuations(text).splitlines():
        for value in over_budget_counts(line, budget):
            rows.append((label, line.strip()[:160], value))
    return rows


def _selftest() -> int:
    checks = [
        ("over-budget caught",
         over_budget_counts("python3 -m pytest tests/e2e -n 6 -q") == [6]),
        ("budget-exact passes",
         over_budget_counts("python3 -m pytest tests/e2e -n 2 -q") == []),
        ("serial run passes",
         over_budget_counts("python3 -m pytest tests/e2e -n 0 -q") == []),
        ("foreign flock ignored", over_budget_counts("flock -n 9") == []),
        ("foreign tail ignored", over_budget_counts("tail -n 40 log") == []),
        ("foreign redis ignored",
         over_budget_counts("redis-cli -n 40 ping") == []),
        ("continuation folds",
         audit_text("r.sh", "python3 -m pytest \\\n    $SPECS -n 4 -q\n", 2)
         != []),
        ("unrelated -n line without pytest stays silent",
         audit_text("r.sh", "tail -n 99 file\n", 2) == []),
    ]
    failed = [name for name, ok in checks if not ok]
    for name, ok in checks:
        print(f"[selftest] {name}: {'ok' if ok else 'FAIL'}")
    if failed:
        print("AUDIT-SELFTEST=FAIL " + ", ".join(failed))
        return 1
    print("AUDIT-SELFTEST=PASS")
    return 0


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(
        description="Audit E2E window recipes for pytest worker-count "
                    "literals above the effective clamp")
    parser.add_argument("--cap", type=int, default=DEFAULT_CAP,
                        help="effective worker ceiling (TP_E2E_MAX_WORKERS)")
    parser.add_argument("--cmd", default="",
                        help="window command text to audit inline")
    parser.add_argument("--file", action="append", default=[],
                        help="recipe file to audit (repeatable)")
    parser.add_argument("--selftest", action="store_true")
    args = parser.parse_args(argv)
    if args.selftest:
        return _selftest()

    rows = audit_text("<cmd>", args.cmd, args.cap)
    for path in args.file:
        try:
            with open(path, encoding="utf-8", errors="replace") as fh:
                rows.extend(audit_text(path, fh.read(), args.cap))
        except OSError as exc:
            print(f"[WARN] worker-literal audit cannot read {path}: {exc}",
                  file=sys.stderr)
    for label, snippet, value in rows:
        print(f"[WARN] {label}: pytest asks for -n {value} but the effective "
              f"ceiling is TP_E2E_MAX_WORKERS={args.cap}; the suite conftest "
              f"caps the run at {args.cap} before xdist freezes the workers, "
              f"so the literal only misleads. Derive -n from "
              f"min(declared, TP_E2E_MAX_WORKERS) or raise the variable "
              f"deliberately. Offending line: {snippet}", file=sys.stderr)
    return 0


if __name__ == "__main__":
    sys.exit(main())
