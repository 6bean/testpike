"""Machine-memory budget contract for the E2E suite.

Measured on this host: one Chromium tree = 11 processes / 801 MiB, and every
xdist worker owns its own tree. The window that ran ``-n 4`` filled the WSL
balloon, starved Windows and got LiteLLM on :4000 killed mid-run
(2026-12-09), so the suite pins a small budget and the conftest enforces it
twice: a worker clamp plus machine-wide flock browser slots. This contract
keeps that budget from drifting back up by accident:

1. ``frontend/pytest.ini`` never asks for more workers than the clamp
   default.
2. ``conftest.py`` keeps the clamp wired into ``pytest_configure`` and keeps
   the slot pair (acquire on the session fixture, release in ``finally``).
3. No window recipe asks pytest for more workers than the clamp.

Raising the budget stays possible and is a deliberate act: export
``TP_E2E_MAX_WORKERS`` (and ``TP_E2E_MAX_BROWSERS``) for the window. Nothing
here forbids a larger budget, only a silent one.
"""
import importlib.util
import os
import subprocess
from pathlib import Path

import pytest

E2E_DIR = Path(__file__).resolve().parent
FRONTEND = E2E_DIR.parents[1]
REPO = FRONTEND.parent

# One rule source for the launcher warning and this gate (R40): load the
# shared auditor instead of re-implementing the pytest-line recognition.
_AUDIT_SRC = REPO / "tools" / "ops" / "e2e_worker_literal_audit.py"
_audit_spec = importlib.util.spec_from_file_location(
    "e2e_worker_literal_audit", _AUDIT_SRC)
assert _audit_spec and _audit_spec.loader, f"auditor missing at {_AUDIT_SRC}"
_audit = importlib.util.module_from_spec(_audit_spec)
_audit_spec.loader.exec_module(_audit)

# Mirrors conftest MAX_WORKERS default; each worker is ~0.8-1.2 GiB of guest RAM.
DEFAULT_MAX_WORKERS = 2


def _joined(path):
    """Text with backslash-newline continuations folded, so a flag sitting on
    a recipe's continuation line is still attributed to its pytest call."""
    return _audit.fold_continuations(
        path.read_text(encoding="utf-8", errors="replace"))


def _pytest_overruns(line, budget=DEFAULT_MAX_WORKERS):
    """Worker counts this line asks pytest for that exceed the budget.

    Only lines that invoke pytest count: ``flock -n 9`` or ``tail -n 40`` are
    other tools' flags and must never be read as a worker request.
    """
    return _audit.over_budget_counts(line, budget)


def _ini_workers():
    for line in _joined(FRONTEND / "pytest.ini").splitlines():
        if not line.strip().startswith("addopts"):
            continue
        m = _audit.N_FLAG.search(line)
        assert m, "frontend/pytest.ini addopts must pin an explicit -n count"
        return int(m.group(1))
    raise AssertionError("frontend/pytest.ini must declare an addopts line")


def _recipe_offenders():
    offenders = []
    paths = sorted(list((REPO / "scripts").glob("*.sh"))
                   + list((REPO / "tools" / "ops").glob("*.sh"))
                   + list((REPO / "tools" / "verification").glob("*.sh")))
    for path in paths:
        for line in _joined(path).splitlines():
            if _pytest_overruns(line):
                offenders.append(f"{path.relative_to(REPO)}: {line.strip()[:160]}")
    return offenders


def test_scanner_catches_over_budget_and_ignores_other_n_flags():
    """Two-way fixture: the scanner must see a real over-budget invocation and
    must not mistake other tools' -n flags for a pytest worker request."""
    assert _pytest_overruns("python3 -m pytest tests/e2e -n 6 -q") == [6]
    assert _pytest_overruns("python3 -m pytest tests/e2e -n 2 -q") == []
    assert _pytest_overruns("python3 -m pytest tests/e2e -n 0 -q") == []
    assert _pytest_overruns("flock -n 9") == []
    assert _pytest_overruns("tail -n 40 log") == []
    assert _pytest_overruns("redis-cli -n 40 ping") == []


def test_continuation_fold_attributes_flag_to_pytest(tmp_path):
    """Real recipes split the call across lines; without the fold the flag line
    names no pytest and an over-budget recipe would slip through."""
    recipe = tmp_path / "window.sh"
    recipe.write_text("python3 -m pytest \\\n    $SPECS -n 4 -q\n", encoding="utf-8")
    folded = _joined(recipe).splitlines()
    assert len(folded) == 1 and _pytest_overruns(folded[0]) == [4]
    unfolded = recipe.read_text(encoding="utf-8").splitlines()
    assert _pytest_overruns(unfolded[1]) == []


def test_ini_worker_count_within_budget():
    workers = _ini_workers()
    assert workers <= DEFAULT_MAX_WORKERS, (
        f"pytest.ini asks for {workers} xdist workers but the documented budget "
        f"is {DEFAULT_MAX_WORKERS}: each worker owns a whole Chromium tree "
        f"(~0.8-1.2 GiB) and overshooting it kills the host-side LiteLLM. Raise "
        f"TP_E2E_MAX_WORKERS for a single window instead of editing the ini.")


def test_conftest_keeps_clamp_and_machine_wide_slots():
    src = (E2E_DIR / "conftest.py").read_text(encoding="utf-8")
    assert "TP_E2E_MAX_WORKERS" in src, "worker clamp knob disappeared from conftest"
    call_sites = src.count("\n    _clamp_workers(config)")
    assert call_sites == 1, (
        f"the clamp must finalize in exactly one hook, found {call_sites}: "
        "clamping from pytest_configure is a lie because xdist freezes the "
        "worker count in its own tryfirst pytest_cmdline_main")
    assert "def pytest_cmdline_main" in src, (
        "the clamp lost its hook: it must land in pytest_cmdline_main, the "
        "last point before xdist turns the declared count into transports")
    cmdline_hook = src.split("def pytest_cmdline_main", 1)[0].rsplit(
        "@pytest.hookimpl", 1)
    assert len(cmdline_hook) == 2 and "tryfirst=True" in cmdline_hook[1], (
        "the clamp hook must be tryfirst so it runs before xdist's own "
        "tryfirst freeze")
    assert "fcntl.flock" in src, "machine-wide browser slots lost their flock guard"
    assert "_acquire_browser_slot()" in src, "browser fixture no longer takes a slot"
    assert "_release_browser_slot(slot_fd)" in src, "browser slot is never released"


def test_shared_literal_audit_ships_green_selftest():
    """The auditor the window launcher warns through must prove its own
    detection and exclusion faces (empty-running scanner = silent gate)."""
    out = subprocess.run(
        ["/usr/bin/python3", str(_AUDIT_SRC), "--selftest"],
        capture_output=True, text=True, check=True)
    assert out.returncode == 0 and "AUDIT-SELFTEST=PASS" in out.stdout


def test_window_recipes_stay_within_budget():
    offenders = _recipe_offenders()
    assert not offenders, (
        "window recipes ask pytest for more workers than the budget "
        f"({DEFAULT_MAX_WORKERS}); the clamp would cap them but the recipe "
        "literal still misleads:\n" + "\n".join(offenders))


def test_slot_wait_never_overshoots_the_budget():
    src = (E2E_DIR / "conftest.py").read_text(encoding="utf-8")
    assert "pytest.exit" in src, "a full slot set must abort loudly, not open a tree"
    assert "running this worker uncapped" not in src, (
        "the slot wait must never fall back to an unslotted tree: that overshoot "
        "is what starved Windows and killed LiteLLM on :4000")
    assert "SLOT_HEARTBEAT_S" in src, "a waiting window must show progress"


def test_slot_contention_waits_then_aborts(tmp_path, monkeypatch):
    """Second consumer of a one-slot machine must wait, then abort; releasing
    the first hands the slot over. No Chromium is launched here."""
    import conftest
    from _pytest.outcomes import Exit

    monkeypatch.setattr(conftest, "SLOT_DIR", str(tmp_path))
    monkeypatch.setattr(conftest, "MAX_BROWSERS", 1)
    monkeypatch.setattr(conftest, "SLOT_WAIT_S", 1)
    monkeypatch.setattr(conftest, "SLOT_HEARTBEAT_S", 1)

    fd, index = conftest._acquire_browser_slot()
    try:
        assert fd is not None and index == 0
        with pytest.raises(Exit) as abort:
            conftest._acquire_browser_slot()
        assert "browser slot" in str(abort.value)
    finally:
        conftest._release_browser_slot(fd)

    fd2, index2 = conftest._acquire_browser_slot()
    try:
        assert fd2 is not None and index2 == 0
    finally:
        conftest._release_browser_slot(fd2)


def _scrubbed_env(extra_env=None):
    # Drop both JVM-flag families so a developer's install .env (sourced by
    # the pytest run) never leaks into resolver assertions.
    env = {k: v for k, v in os.environ.items()
           if not k.startswith(("TP_JAVA", "TP_JVM_XMX"))}
    env.update(extra_env or {})
    return env


def _module_opts(module, extra_env=None):
    """Resolve a module's JVM flags through the real launcher, not a text grep."""
    env = _scrubbed_env(extra_env)
    out = subprocess.run(
        ["bash", "-c", f". tools/ops/service_launcher.sh; tp_java_opts_for {module}"],
        cwd=REPO, capture_output=True, text=True, env=env, check=True)
    return out.stdout.strip()


def test_java_heap_ceiling_is_per_module_not_blanket():
    """A JVM without -Xmx takes 1/4 of the guest (3.6 GiB of the old 14 GB
    balloon; one stack = 18 GiB of ceiling). Each module gets a ceiling sized
    to what it holds, measured live: api 36, mock 67, admin 105, core 175,
    ai-service 245 MiB."""
    expected = {
        "admin": "-Xmx512m",       # request/response bridge, no big buffers
        "api": "-Xmx384m",         # thin open-API surface
        "core": "-Xmx1g",          # business services, schedulers, report assembly
        "ai-service": "-Xmx1g",    # LLM orchestration, document parsing
        "mock-server": "-Xmx384m", # stub responses
    }
    for module, ceiling in expected.items():
        opts = _module_opts(module)
        assert ceiling in opts, f"{module} lost its {ceiling} ceiling: {opts!r}"
    assert _module_opts("admin") != _module_opts("core"), (
        "one blanket ceiling for every module is the defect this test exists to "
        "catch: admin holds an order of magnitude less than core")


def test_java_heap_ceiling_overrides_precedence():
    """TP_JAVA_OPTS_<MODULE> beats the blanket TP_JAVA_OPTS; the blanket still
    covers modules without their own override; without either, the per-module
    default stands."""
    assert _module_opts("admin", {"TP_JAVA_OPTS_ADMIN": "-Xmx256m"}) == "-Xmx256m"
    assert "-Xmx768m" in _module_opts("api", {"TP_JAVA_OPTS": "-Xmx768m"})
    # A module-specific override beats the blanket one when both are set.
    assert _module_opts("admin", {"TP_JAVA_OPTS": "-Xmx768m",
                                  "TP_JAVA_OPTS_ADMIN": "-Xmx256m"}) == "-Xmx256m"


def test_java_boot_channels_share_the_launcher():
    slot_stack = (REPO / "tools" / "ops" / "e2e_slot_stack.sh").read_text(encoding="utf-8")
    assert "tp_java_opts_for" in slot_stack, (
        "the transient systemd channel must resolve flags through the shared "
        "launcher instead of re-implementing the java line")
    assert "service_launcher.sh" in slot_stack
    launcher = (REPO / "tools" / "ops" / "service_launcher.sh").read_text(encoding="utf-8")
    assert "exec java $TP_JAVA_OPTS" not in launcher, (
        "a boot channel still uses the blanket variable instead of the module "
        "resolver")


# --- JVM heap-budget key face ------------------------------------------------
# The launcher resolves -Xmx with this precedence (one source, install .env):
#   TP_JAVA_OPTS_<MODULE>  > TP_JAVA_OPTS  > TP_JVM_XMX_MB_<MODULE>
#   > TP_JVM_XMX_MB        > the per-module table above
# Budget-key values must be integers within 256..4096; an out-of-range value
# refuses the launch BEFORE any java process starts, with a message naming
# the key literal, the offending value, the .env path and the action that
# makes it take effect.


def _opts_probe(module, extra_env=None):
    """(rc, stdout, stderr) of the resolver; refusals must not raise."""
    out = subprocess.run(
        ["bash", "-c", f". tools/ops/service_launcher.sh; tp_java_opts_for {module}"],
        cwd=REPO, capture_output=True, text=True, env=_scrubbed_env(extra_env))
    return out.returncode, out.stdout, out.stderr


def test_budget_key_absent_keeps_per_module_table():
    """No budget keys -> the tuned per-module ceilings stand (bounds kept,
    never a blank -Xmx)."""
    for module, ceiling in (("admin", "-Xmx512m"), ("api", "-Xmx384m"),
                            ("core", "-Xmx1g"), ("ai-service", "-Xmx1g")):
        rc, out, err = _opts_probe(module)
        assert rc == 0, f"{module} resolver failed: {err!r}"
        assert ceiling in out, f"{module}: {out!r}"


def test_shared_budget_key_caps_every_module():
    for module in ("admin", "api", "core", "ai-service"):
        rc, out, _ = _opts_probe(module, {"TP_JVM_XMX_MB": "1024"})
        assert rc == 0 and "-Xmx1024m" in out, f"{module}: rc={rc} {out!r}"


def test_per_service_budget_key_overrides_shared():
    env = {"TP_JVM_XMX_MB": "1024", "TP_JVM_XMX_MB_CORE": "2048"}
    rc_core, out_core, _ = _opts_probe("core", env)
    rc_admin, out_admin, _ = _opts_probe("admin", env)
    assert rc_core == 0 and "-Xmx2048m" in out_core, out_core
    assert rc_admin == 0 and "-Xmx1024m" in out_admin, out_admin


def test_raw_opts_still_beat_budget_keys():
    """The raw flag escape hatch keeps its old precedence; the budget keys
    only take over where the raw overrides are silent."""
    _, out, _ = _opts_probe("admin", {"TP_JVM_XMX_MB": "1024",
                                      "TP_JAVA_OPTS_ADMIN": "-Xmx256m"})
    assert out.strip() == "-Xmx256m"


def test_budget_key_boundaries_are_inclusive():
    for ok in ("256", "4096"):
        rc, out, _ = _opts_probe("core", {"TP_JVM_XMX_MB": ok})
        assert rc == 0 and f"-Xmx{ok}m" in out, f"{ok}: rc={rc} {out!r}"


def test_out_of_range_budget_key_refuses_with_three_elements():
    """R63: refusal names the value AND the key literal, points at the .env
    path, and states the action that applies it. Bidirectional (bad -> rc!=0,
    good -> rc==0) so the fixture cannot spin empty."""
    for bad in ("128", "8192", "not-a-number"):
        rc, out, err = _opts_probe("core", {"TP_JVM_XMX_MB": bad})
        assert rc != 0, f"value {bad!r} was accepted: {out!r}"
        assert not out.strip(), f"value {bad!r} printed flags anyway: {out!r}"
        msg = err.lower()
        assert bad.lower() in msg, f"value not named: {err!r}"
        assert "tp_jvm_xmx_mb" in msg, f"key literal not named: {err!r}"
        assert ".env" in msg, f"fix path missing: {err!r}"
        assert "restart" in msg or "relaunch" in msg, f"apply action missing: {err!r}"


def test_boot_channels_gate_on_the_resolver_rc():
    """Command substitution alone hides a refusal rc: an ungated
    `java $(tp_java_opts_for ...)` would boot with NO cap (fail-open). Every
    boot channel must capture the rc before exec'ing java."""
    launcher = (REPO / "tools" / "ops" / "service_launcher.sh").read_text(encoding="utf-8")
    slot_stack = (REPO / "tools" / "ops" / "e2e_slot_stack.sh").read_text(encoding="utf-8")
    for channel, text in (("service_launcher", launcher), ("e2e_slot_stack", slot_stack)):
        assert "exec java \\$(tp_java_opts_for" not in text, (
            f"{channel}: exec java still substitutes resolver output without an rc gate")
        assert "tp_java_opts_for" in text, f"{channel}: lost the shared resolver"


def test_budget_ledger_rows_resolve_through_the_launcher():
    """The install-side budget ledger must read the same resolver (R40),
    never a second copy of the numbers."""
    out = subprocess.run(
        ["bash", "-c", ". tools/ops/service_launcher.sh; tp_jvm_budget_ledger"],
        cwd=REPO, capture_output=True, text=True,
        env=_scrubbed_env({"TP_JVM_XMX_MB": "1024"}), check=True)
    rows = dict(line.split() for line in out.stdout.splitlines() if line)
    assert rows == {"admin": "1024", "api": "1024", "core": "1024",
                    "ai-service": "1024", "mock-server": "1024"}, rows
