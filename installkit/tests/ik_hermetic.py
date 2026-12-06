# -*- coding: utf-8 -*-
"""Self-provisioning helpers for installer subprocess tests.

The acceptance window runs install.sh on clean machines (fresh CI checkout:
no project .env; scheduled containers may even lack docker/node). Tests that
assert on installer wiring must therefore provide their own inputs instead
of inheriting host luck:

- PATH stubs for the prerequisites preflight probes (docker, node) so the
  real "present" branch runs identically on every machine;
- a test-shape ADMIN_INIT_PASSWORD injected into the subprocess env, because
  demo_seed resolves it from env first and the repo .env is not checked in;
- TP_PKG_SELF_REPAIR=0 so no acceptance body ever fires a real apt-get on
  the runner (the self-repair route itself is covered by the dedicated
  pkg_preflight contract tests);
- a hot-adjustable wall-clock budget for install.sh subprocesses via
  INSTALLKIT_TEST_TIMEOUT_S (default 90s, floor 30s).
"""
import os
import re
from pathlib import Path

# Test-shape value only -- never a real credential (red line: no secrets inline).
SEED_PASSWORD="***"
TIMEOUT_KEY = "INSTAL..._S"
DEFAULT_TIMEOUT_S = 90
MIN_TIMEOUT_S = 30

NODE_STUB = "#!/bin/sh\nif [ \"$1\" = \"--version\" ]; then echo v22.0.0; fi\nexit 0\n"
DOCKER_STUB = "#!/bin/sh\necho 'Docker version 0.0.0, build 0000000 (test stub)'\nexit 0\n"


def stub_bin_dir(tmp_path):
    """Create PATH-visible stub binaries for the preflight probe set."""
    bin_dir = Path(str(tmp_path)) / "bin"
    bin_dir.mkdir(parents=True, exist_ok=True)
    for name, body in (("node", NODE_STUB), ("docker", DOCKER_STUB)):
        f = bin_dir / name
        f.write_text(body, encoding="utf-8")
        f.chmod(0o755)
    return bin_dir


def budget_s():
    """Subprocess wall-clock budget, hot-adjustable via INSTALLKIT_TEST_TIMEOUT_S."""
    raw = os.environ.get(TIMEOUT_KEY, "") or ""
    m = re.search(r"\d+", str(raw))
    value = int(m.group(0)) if m else DEFAULT_TIMEOUT_S
    return max(value, MIN_TIMEOUT_S)


def apply_to(env, tmp_path):
    """Return env with stub PATH, seed credential and self-repair off."""
    env["PATH"] = str(stub_bin_dir(tmp_path)) + os.pathsep + env.get("PATH", "")
    env["ADMIN_INIT_PASSWORD"] = SEED_PASSWORD
    env["TP_PKG_SELF_REPAIR"] = "0"
    return env
