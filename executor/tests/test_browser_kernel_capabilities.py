""" segment A: executor-side browser-kernel live report contract.

The cluster component ledger vocabulary already carried a browser-kernel family
with no producer (fleet page forever grey). These tests pin the executor side
of the closed loop: a cached live kernel probe (launch -> open about:blank ->
teardown, bounded budget), an honest-absence component row (green = row with
the playwright version; red or unknown = row absent, never a lie), and the
live state on the capability face used by the dispatch gate.
"""
import sys
import os

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

from capabilities import (  # noqa: E402
    browser_kernel_probe,
    classify_kernel_failure,
    collect_components,
    probe_capabilities,
)


def _fake_probe(state, version=None):
    def probe(*args, **kwargs):
        out = {"state": state}
        if version:
            out["version"] = version
        return out
    return probe


def test_collect_components_reports_kernel_row_when_live_probe_green():
    comps = collect_components(
        which=lambda name: "/usr/bin/" + name,
        run_version=lambda exe, flag="--version": "1.0.0",
        pkg_version=lambda name: "9.9",
        kernel_probe=_fake_probe("OK", version="1.49.1"),
    )
    rows = {r["family"]: r["currentVersion"] for r in comps}
    assert rows.get("browser-kernel") == "1.49.1"


def test_collect_components_omits_kernel_row_honestly_on_failure():
    for state in ("MISSING_KERNEL", "DRIVER_DEAD", "PIP_ABSENT", "UNKNOWN"):
        comps = collect_components(
            which=lambda name: None,
            run_version=lambda exe, flag="--version": "",
            pkg_version=lambda name: "",
            kernel_probe=_fake_probe(state),
        )
        assert all(r["family"] != "browser-kernel" for r in comps), state


def test_kernel_probe_face_state_reaches_capability_face():
    caps = probe_capabilities(
        which=lambda name: None,
        run_version=lambda exe, flag="--version": "",
        kernel_probe=_fake_probe("DRIVER_DEAD"),
    )
    assert caps["browserKernel"] == "DRIVER_DEAD"
    ok = probe_capabilities(
        which=lambda name: None,
        run_version=lambda exe, flag="--version": "",
        kernel_probe=_fake_probe("OK", version="1.49.1"),
    )
    assert ok["browserKernel"] == "OK"


def test_kernel_probe_face_unknown_never_lies_green():
    # An injected probe raising (probe channel itself broken) must yield the
    # honest UNKNOWN, not OK and not a red dispatch refusal.
    def boom(*args, **kwargs):
        raise RuntimeError("probe channel dead")
    caps = probe_capabilities(
        which=lambda name: None,
        run_version=lambda exe, flag="--version": "",
        kernel_probe=boom,
    )
    assert caps["browserKernel"] == "UNKNOWN"


def test_classify_kernel_failure_fingerprints():
    assert classify_kernel_failure(
        "ModuleNotFoundError: No module named 'playwright'") == "PIP_ABSENT"
    assert classify_kernel_failure(
        "Executable doesn't exist ... run `playwright install`") == "MISSING_KERNEL"
    assert classify_kernel_failure(
        "Connection closed while reading from the driver") == "DRIVER_DEAD"
    assert classify_kernel_failure("Target page, context or browser has closed"
                                   ) == "DRIVER_DEAD"
    assert classify_kernel_failure("something exotic") == "UNKNOWN"


def test_browser_kernel_probe_cache_respects_ttl_window():
    calls = {"n": 0}

    def runner(timeout_s):
        calls["n"] += 1
        return {"state": "OK", "version": "1.50.0"}

    clock = {"now": 1000.0}

    def now():
        return clock["now"]

    first = browser_kernel_probe(runner=runner, now=now, ttl_s=600.0)
    second = browser_kernel_probe(runner=runner, now=now, ttl_s=600.0)
    assert first["state"] == "OK" and second["state"] == "OK"
    assert calls["n"] == 1  # cached inside the TTL window

    clock["now"] += 601.0
    browser_kernel_probe(runner=runner, now=now, ttl_s=600.0)
    assert calls["n"] == 2  # TTL expiry re-probes (period hot-update key)


def test_kernel_probe_disabled_env_reports_unknown_without_subprocess(monkeypatch):
    monkeypatch.setenv("TP_BROWSER_KERNEL_PROBE_DISABLED", "1")

    def runner(timeout_s):
        raise AssertionError("disabled probe must not spawn anything")

    out = browser_kernel_probe(runner=runner, now=lambda: 0.0, ttl_s=600.0)
    assert out["state"] == "UNKNOWN"


def test_probe_budget_hot_update_key(monkeypatch):
    seen = {}

    def runner(timeout_s):
        seen["timeout"] = timeout_s
        return {"state": "OK", "version": "1.0"}

    monkeypatch.delenv("TP_BROWSER_KERNEL_PROBE_DISABLED", raising=False)
    monkeypatch.setenv("TP_BROWSER_KERNEL_PROBE_TIMEOUT_SECONDS", "7")
    browser_kernel_probe(runner=runner, now=lambda: 5.0, ttl_s=1e9,
                         force=True, budget_s=None)
    assert seen["timeout"] == 7.0
