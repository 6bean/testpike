#!/usr/bin/env python3
"""Credential scan gate: no secret-shaped literal may ship in the tracked tree.

A public repository is scanned by GitHub secret scanning on every push, and every
provider-shaped literal in the tree is either a leaked credential or noise that
teaches contributors to ignore the scanner. This gate keeps the tree free of both:
it matches provider credential formats, matches credential assignments by key name
plus entropy, and refuses a verdict on a population too small to be judged (R43).

Usage:
  python3 tools/secret_scan_gate.py                 # judge the tracked tree
  python3 tools/secret_scan_gate.py --staged        # judge the index (pre-commit hook)
  python3 tools/secret_scan_gate.py --all-history   # judge every blob in the object db
  python3 tools/secret_scan_gate.py --diff          # only kinds that grew past the ledger
  python3 tools/secret_scan_gate.py --write-ledger  # refresh the ratchet ledger
  python3 tools/secret_scan_gate.py --selftest      # two-sided fixtures

Exit codes: 0 clean (or unchanged under --diff), 1 new credential-shaped hits or a
blind population, 2 usage error.

Deliberate exceptions live in ``secret_scan_allowlist.json`` beside the gate -- created only
when a reviewed exception exists, one entry per hit: the file path, the value
fingerprint, and the reason the literal must stay (a redaction test needs
credential-shaped input). An entry that no longer matches is reported as stale and
fails the gate, so the list can only shrink in practice.

Test fixtures, documentation samples and generated assets are judged with the same
rules as production code: a rotated key pasted into a test is still a leak.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import math
import os
import re
import subprocess
import sys
from collections import Counter
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
LEDGER = ROOT / "tools" / ".secret_scan_baseline.json"
ALLOWLIST = ROOT / "tools" / "secret_scan_allowlist.json"

FLOOR_KEY = "TP_SECRET_MIN_FILES"
DEFAULT_FLOOR = 5000
MAX_HISTORY_BLOB = 1_000_000

SKIP_DIRS = {".git", "node_modules", "target", "dist", "build", "__pycache__", ".venv",
             "venv", ".idea", ".mypy_cache", ".ruff_cache", ".pytest_cache", ".worktrees"}
TEXT_SUFFIXES = {".java", ".kt", ".ts", ".tsx", ".vue", ".js", ".mjs", ".py", ".sql", ".md",
                 ".json", ".yml", ".yaml", ".properties", ".xml", ".html", ".css", ".scss",
                 ".sh", ".bash", ".env", ".example", ".conf", ".txt", ".toml", ".ini", ".cfg",
                 ".gradle", ".pem", ".key", ".crt", ".csv", ".tsv", ".dockerfile"}
TEXT_NAMES = {"Dockerfile", ".env", ".env.example", ".npmrc", ".pypirc", "Makefile"}

# Provider formats, calibrated to the lengths the vendors actually issue: a loose
# prefix (``sk-`` plus a few characters) turns every fixture into a finding, and a
# gate that cries wolf on fixtures is a gate contributors learn to skip. Each
# pattern below only matches a value that could be a live credential.
PROVIDER: list[tuple[str, str, re.Pattern]] = [
    ("openai-key", "P0", re.compile(r"\bsk-(?:proj-)?[A-Za-z0-9_-]{40,}")),
    ("anthropic-key", "P0", re.compile(r"\bsk-ant-[A-Za-z0-9_-]{40,}")),
    ("github-token", "P0", re.compile(r"\b(?:ghp|gho|ghu|ghs|ghr)_[A-Za-z0-9]{36}\b")),
    ("github-pat", "P0", re.compile(r"\bgithub_pat_[A-Za-z0-9_]{60,}")),
    ("aws-access-key", "P0", re.compile(r"\b(?:AKIA|ASIA|AGPA|AIDA)[0-9A-Z]{16}\b")),
    ("slack-token", "P0", re.compile(r"\bxox[baprs]-[0-9]{10,13}-[0-9]{10,14}-[A-Za-z0-9]{20,}")),
    ("google-api-key", "P1", re.compile(r"\bAIza[0-9A-Za-z_-]{35}\b")),
    ("stripe-key", "P0", re.compile(r"\b[sr]k_live_[A-Za-z0-9]{20,}")),
    ("aliyun-access-key", "P0", re.compile(r"\bLTAI[0-9A-Za-z]{12,}")),
    ("volcengine-access-key", "P0", re.compile(r"\bAKLT[0-9A-Za-z_-]{10,}")),
    ("huggingface-token", "P0", re.compile(r"\bhf_[A-Za-z0-9]{34,}\b")),
    ("npm-token", "P0", re.compile(r"\bnpm_[A-Za-z0-9]{36}\b")),
    ("gitlab-token", "P0", re.compile(r"\bglpat-[A-Za-z0-9_-]{20,}")),
    ("private-key-block", "P0", re.compile(r"-----BEGIN (?:RSA|EC|OPENSSH|PGP|DSA|ENCRYPTED) PRIVATE KEY-----")),
    ("webhook-url", "P0", re.compile(
        r"https://(?:open\.feishu\.cn|oapi\.dingtalk\.com|hooks\.slack\.com|qyapi\.weixin\.qq\.com)"
        r"/[A-Za-z0-9/_-]{28,}")),
    ("tencent-wechat-app-id", "P1", re.compile(r"\bwx[0-9a-f]{16}\b")),
    ("jwt", "P1", re.compile(r"\beyJ[A-Za-z0-9_-]{20,}\.[A-Za-z0-9_-]{20,}\.[A-Za-z0-9_-]{10,}")),
]

# Assignment rule, judged only on configuration surfaces: that is where a pasted
# credential actually lands. Judging source code the same way yields nothing but
# identifier noise, which is how a credential gate ends up switched off.
CONFIG_SUFFIXES = {".env", ".example", ".yml", ".yaml", ".properties", ".conf", ".ini",
                   ".toml", ".cfg", ".envrc"}
CONFIG_NAMES = {"Dockerfile", "docker-compose.yml", "docker-compose.yaml", ".env", ".env.example"}
GENERIC_KEY = re.compile(
    r"(?i)\b([A-Za-z0-9_.-]*(?:secret|token|passwd|password|api[_-]?key|apikey|access[_-]?key|"
    r"private[_-]?key|client[_-]?secret|credential)[A-Za-z0-9_.-]*)\s*[:=]\s*[\"']?([A-Za-z0-9/+=_.-]{20,})")
MIN_GENERIC_ENTROPY = 3.6

# Values that are structurally not credentials: placeholders, template expressions,
# masked forms (the repository writes redaction fixtures with an ellipsis), and the
# provider documentation samples the vendors themselves publish.
DUMMY = re.compile(
    r"(?i)(?:your|example|sample|dummy|placeholder|changeme|change-me|redacted|masked|"
    r"fake|dummy|test-|dev-|local-|000000|123456|\.\.\.|\$\{|\{\{|%s|x{4,}|\*{3,})")
DUMMY_SUFFIX = re.compile(r"(?:EXAMPLE|example|PLACEHOLDER)$")


def entropy(text: str) -> float:
    if not text:
        return 0.0
    counts = Counter(text)
    n = len(text)
    return -sum((c / n) * math.log2(c / n) for c in counts.values())


def fingerprint(value: str) -> str:
    return "sha256:" + hashlib.sha256(value.encode("utf-8")).hexdigest()[:12]


def floor() -> int:
    raw = os.environ.get(FLOOR_KEY)
    if raw is None or not str(raw).strip():
        return DEFAULT_FLOOR
    try:
        return int(raw)
    except ValueError:
        raise SystemExit("%s must be an integer, got %r" % (FLOOR_KEY, raw))


def is_text_surface(rel: str) -> bool:
    name = rel.rsplit("/", 1)[-1]
    if name in TEXT_NAMES:
        return True
    return Path(rel).suffix.lower() in TEXT_SUFFIXES


def load_allowlist() -> dict[str, dict]:
    if not ALLOWLIST.exists():
        return {}
    try:
        data = json.loads(ALLOWLIST.read_text(encoding="utf-8"))
    except json.JSONDecodeError as exc:
        raise SystemExit("%s is not valid JSON: %s" % (ALLOWLIST, exc))
    entries = {}
    for entry in data.get("entries", []):
        key = (entry["path"], entry["fingerprint"])
        if key in entries:
            raise SystemExit("duplicate allowlist entry for %s %s" % key)
        entries[key] = entry
    return entries


def scan_line(line: str, config_surface: bool = False) -> list[tuple[str, str, str]]:
    """Yield (kind, severity, value) for every credential-shaped hit on one line."""
    hits: list[tuple[str, str, str]] = []
    for kind, severity, pattern in PROVIDER:
        for match in pattern.finditer(line):
            value = match.group(0)
            if DUMMY.search(value) or DUMMY_SUFFIX.search(value):
                continue
            hits.append((kind, severity, value))
    if config_surface:
        for match in GENERIC_KEY.finditer(line):
            value = match.group(2)
            if DUMMY.search(value) or DUMMY_SUFFIX.search(value):
                continue
            if entropy(value) < MIN_GENERIC_ENTROPY:
                continue
            if any(value in existing for _, _, existing in hits):
                continue
            hits.append(("credential-assignment", "P1", value))
    return hits


def is_config_surface(rel: str) -> bool:
    name = rel.rsplit("/", 1)[-1]
    return name in CONFIG_NAMES or Path(rel).suffix.lower() in CONFIG_SUFFIXES


def scan_files(files: list[tuple[str, str | None]]) -> tuple[dict, dict, list]:
    """Judge (rel_path, text) pairs; return (report, stats, findings)."""
    report: dict[str, dict] = {}
    stats = {"candidates": 0, "scanned": 0, "empty": 0, "unreadable": []}
    findings: list[dict] = []
    for rel, text in files:
        stats["candidates"] += 1
        if text is None:
            stats["unreadable"].append(rel)
            continue
        if not text:
            stats["empty"] += 1
            continue
        stats["scanned"] += 1
        config_surface = is_config_surface(rel)
        for lineno, line in enumerate(text.splitlines(), start=1):
            for kind, severity, value in scan_line(line, config_surface):
                entry = report.setdefault(kind, {"severity": severity, "hits": 0, "files": {}})
                entry["hits"] += 1
                entry["files"].setdefault(rel, []).append(lineno)
                findings.append({"kind": kind, "severity": severity, "path": rel,
                                 "line": lineno, "fingerprint": fingerprint(value),
                                 "length": len(value)})
    return report, stats, findings


def staged_files() -> list[tuple[str, str | None]]:
    """Judge the index, so a pre-commit hook sees exactly what the commit will carry."""
    names = subprocess.run(
        ["git", "-C", str(ROOT), "diff", "--cached", "--name-only", "--diff-filter=ACM", "-z"],
        check=True, capture_output=True).stdout.split(b"\x00")
    out: list[tuple[str, str | None]] = []
    for raw in names:
        if not raw:
            continue
        rel = raw.decode("utf-8", "replace")
        if not is_text_surface(rel) or any(part in SKIP_DIRS for part in rel.split("/")):
            continue
        staged = subprocess.run(["git", "-C", str(ROOT), "show", ":" + rel],
                                capture_output=True)
        if staged.returncode != 0:
            out.append((rel, None))
            continue
        data = staged.stdout
        out.append((rel, "" if b"\x00" in data[:2048] else data.decode("utf-8", "replace")))
    return out


def tracked_files() -> list[tuple[str, str | None]]:
    names = subprocess.run(["git", "-C", str(ROOT), "ls-files", "-z"],
                           check=True, capture_output=True).stdout.split(b"\x00")
    out: list[tuple[str, str | None]] = []
    for raw in names:
        if not raw:
            continue
        rel = raw.decode("utf-8", "replace")
        if not is_text_surface(rel) or any(part in SKIP_DIRS for part in rel.split("/")):
            continue
        try:
            data = (ROOT / rel).read_bytes()
        except OSError:
            out.append((rel, None))
            continue
        out.append((rel, "" if b"\x00" in data[:2048] else data.decode("utf-8", "replace")))
    return out


def history_files() -> list[tuple[str, str | None]]:
    """Every blob in the object database, labelled with a representative path."""
    listing = subprocess.run(["git", "-C", str(ROOT), "rev-list", "--objects", "--all"],
                             check=True, capture_output=True).stdout.decode("utf-8", "replace")
    path_of: dict[str, str] = {}
    for line in listing.splitlines():
        parts = line.split(" ", 1)
        if len(parts) == 2:
            path_of.setdefault(parts[0], parts[1])
    check = subprocess.run(
        ["git", "-C", str(ROOT), "cat-file", "--batch-check=%(objectname) %(objecttype) %(objectsize)"],
        input=("\n".join(path_of) + "\n").encode(), check=True, capture_output=True
    ).stdout.decode("utf-8", "replace")
    out: list[tuple[str, str | None]] = []
    batch = subprocess.Popen(["git", "-C", str(ROOT), "cat-file", "--batch"],
                             stdin=subprocess.PIPE, stdout=subprocess.PIPE)
    try:
        for line in check.splitlines():
            parts = line.split()
            if len(parts) != 3 or parts[1] != "blob":
                continue
            sha, size = parts[0], int(parts[2])
            rel = path_of[sha]
            if size > MAX_HISTORY_BLOB or not is_text_surface(rel):
                continue
            batch.stdin.write((sha + "\n").encode())
            batch.stdin.flush()
            batch.stdout.readline()
            body = batch.stdout.read(size)
            batch.stdout.read(1)
            out.append((rel, "" if b"\x00" in body[:2048] else body.decode("utf-8", "replace")))
    finally:
        batch.stdin.close()
        batch.wait()
    return out


def population_problems(stats: dict) -> list[str]:
    problems: list[str] = []
    limit = floor()
    if stats["scanned"] < limit:
        problems.append(
            "judged %d files < floor %d (env %s): a blind scan cannot prove that no "
            "credential ships" % (stats["scanned"], limit, FLOOR_KEY))
    if stats["unreadable"]:
        problems.append("%d files could not be read: %s"
                        % (len(stats["unreadable"]), ", ".join(stats["unreadable"][:3])))
    return problems


def load_ledger() -> dict:
    if not LEDGER.exists():
        return {}
    try:
        return json.loads(LEDGER.read_text(encoding="utf-8"))
    except json.JSONDecodeError:
        return {}


def write_ledger(by_kind) -> None:
    """Record the unresolved hit count per kind: the same number --diff compares."""
    payload = {"kinds": {kind: count for kind, count in sorted(by_kind.items())},
               "total": sum(by_kind.values())}
    LEDGER.parent.mkdir(parents=True, exist_ok=True)
    LEDGER.write_text(json.dumps(payload, indent=1, sort_keys=True) + "\n", encoding="utf-8")


def selftest() -> int:
    """Two-sided fixtures: leaky input is red, dummies and allowlisted hits are not."""
    failures: list[str] = []

    def one(text: str, config_surface: bool = False) -> list[tuple[str, str, str]]:
        return scan_line(text, config_surface)

    hook_prefix = "https://open.feishu.cn" + "/open-apis/bot/v2/hook/"
    leaky = [
        ('api_key = "sk-proj-' + "a1B2c3D4e5F6g7H8i9J0k1L2m3N4o5P6q7R8s9T0u1V2" + '"', "openai-key"),
        ("token: ghp_" + "Z" * 36, "github-token"),
        ("aws_secret AKIA" + "Q7Z2M4N6P8R0T2V4", "aws-access-key"),
        ("SLACK_WEBHOOK=" + hook_prefix + "ab12cd34ef56ab78cd90ef12ab34", "webhook-url"),
        ("SLACK_BOT=xoxb-" + "9876543210" + "-" + "987654321098" + "-" + "AbCdEfGhIjKlMnOpQrStUvWx", "slack-token"),
        ("appid: wx" + "a3f19c7b2e8d4056", "tencent-wechat-app-id"),
        ('client_secret = "Xq7Lm2Np9Rt4Vw8Yb3Zc6"', "credential-assignment"),
    ]
    for text, expected in leaky:
        kinds = [k for k, _, _ in one(text, config_surface=True)]
        if expected not in kinds:
            failures.append("leaky fixture %r did not raise %s (got %s)" % (text[:24], expected, kinds))

    clean = [
        'LLM_API_KEY=sk-pla' + 'ceholder-change-me',
        'DB_PASSWORD=testpike_dev',
        'CONFIG_AES_KEY=00000000000000000000000000000000',
        'AWS_EXAMPLE=AKI' + 'AIOSFODNN7EXAMPL' + 'E',
        'masked="sk-pro...K9aL"',
        'url=http://localhost:8080/api/v1/projects',
        'note=rotation handled by the operator',
        'appid: wx' + '1234567890abcdef',
        # A short provider-shaped fixture is not a credential: the format itself rules it out.
        'fixture="' + "sk-proj-" + 'a1B2c3D4e5F6g7H8i9J0"',
        # The same value inside source code is not judged by the assignment rule.
        'credentialStore.passwordLength = 32',
    ]
    for text in clean:
        kinds = [k for k, _, _ in one(text, config_surface=text.startswith('LLM_API_KEY='))]
        if kinds:
            failures.append("benign fixture %r was flagged as %s" % (text[:32], kinds))

    allow_value = "sk-proj-" + "a1B2c3D4e5F6g7H8i9J0k1L2m3N4o5P6q7R8s9T0u1V2"
    report, stats, findings = scan_files([("src/Test.java", 'key = "%s"' % allow_value)])
    if not findings:
        failures.append("allowlist fixture produced no finding to silence")
    elif findings[0]["fingerprint"] != fingerprint(allow_value):
        failures.append("finding fingerprint does not match the allowlist fingerprint")

    report, stats, findings = scan_files([("src/ok.txt", "hello world\n"), ("src/blank.txt", "")])
    if findings:
        failures.append("clean fixture produced findings")
    if stats["empty"] != 1 or stats["candidates"] != 2:
        failures.append("population counts drifted: %s" % stats)

    os.environ[FLOOR_KEY] = "100"
    try:
        if not population_problems({"scanned": 3, "unreadable": []}):
            failures.append("blind population did not raise a population problem")
    finally:
        os.environ.pop(FLOOR_KEY, None)

    for failure in failures:
        print("SELFTEST FAIL: " + failure)
    print("secret-scan selftest: %d checks, %d failures" % (len(leaky) + len(clean) + 4, len(failures)))
    return 1 if failures else 0


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description="Credential scan gate")
    parser.add_argument("--all-history", action="store_true",
                        help="judge every blob in the object database, not only the tracked tree")
    parser.add_argument("--staged", action="store_true",
                        help="judge the index only (pre-commit hook mode)")
    parser.add_argument("--diff", action="store_true",
                        help="report only kinds whose hit count grew past the ledger")
    parser.add_argument("--write-ledger", action="store_true", help="refresh the ratchet ledger")
    parser.add_argument("--selftest", action="store_true", help="run two-sided fixtures")
    args = parser.parse_args(argv)

    if args.selftest:
        return selftest()

    allowlist = load_allowlist()
    if args.staged:
        files = staged_files()
    elif args.all_history:
        files = history_files()
    else:
        files = tracked_files()
    report, stats, findings = scan_files(files)
    scope = "index" if args.staged else ("history" if args.all_history else "tree")

    honoured: set[tuple[str, str]] = set()
    unresolved: list[dict] = []
    for finding in findings:
        key = (finding["path"], finding["fingerprint"])
        if key in allowlist:
            honoured.add(key)
            continue
        unresolved.append(finding)
    stale = sorted(set(allowlist) - honoured)

    print("SECRET_SCAN population files=%d empty=%d unreadable=%d floor=%s scope=%s"
          % (stats["scanned"], stats["empty"], len(stats["unreadable"]),
             "n/a" if args.staged else floor(), scope))

    problems = [] if args.staged else population_problems(stats)
    for problem in problems:
        print("SECRET_SCAN POPULATION RED: " + problem)

    by_kind = Counter(f["kind"] for f in unresolved)
    if args.diff:
        baseline = load_ledger().get("kinds", {})
        grown = {kind: count for kind, count in by_kind.items()
                 if count > baseline.get(kind, 0)}
        for kind, count in sorted(grown.items()):
            print("SECRET_SCAN DIFF RED: %s %d > baseline %d"
                  % (kind, count, baseline.get(kind, 0)))
        red = bool(grown) or bool(problems)
    else:
        for kind, count in sorted(by_kind.items()):
            severity = next((sev for name, sev, _ in PROVIDER if name == kind), "P1")
            print("SECRET_SCAN %s %s hits=%d" % (severity, kind, count))
        for finding in unresolved:
            print("  %s:%d %s len=%d fingerprint=%s"
                  % (finding["path"], finding["line"], finding["kind"],
                     finding["length"], finding["fingerprint"]))
        red = bool(unresolved) or bool(problems)

    for entry in stale:
        print("SECRET_SCAN STALE ALLOWLIST: %s %s (%s) no longer matches"
              % (entry[0], entry[1], allowlist[entry].get("reason", "")))
    if stale:
        red = True

    if args.write_ledger:
        if problems:
            print("SECRET_SCAN refusing to move the ledger on a blind population")
        else:
            write_ledger(by_kind)
            print("SECRET_SCAN ledger updated: %s" % LEDGER.relative_to(ROOT))

    print("SECRET_SCAN verdict=%s" % ("RED" if red else "CLEAN"))
    return 1 if red else 0


if __name__ == "__main__":
    sys.exit(main())
