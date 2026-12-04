# -*- coding: utf-8 -*-
""" contract: browser-kernel recipe descriptor + three-timepoint
self-test/repair loop must exist and behave honestly (bidirectional per R43:
healthy green, broken red, never silent).
"""
import json
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

import browser_kernel_selftest as bk  # noqa: E402
import recipe as recipe_mod  # noqa: E402  (single-source recipe consumption, R40)

RECIPE_FILE = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
                           "recipes", "recipe-browser-kernel.json")


def _load():
    with open(RECIPE_FILE, encoding="utf-8") as fh:
        return json.load(fh)


def test_recipe_descriptor_ships_and_probe_consumes_single_source():
    data = _load()
    assert data.get("hosts", {}).get("linux"), "browser-kernel recipe must cover linux"
    cmds = recipe_mod.commands_for(data, "probe", host="linux")
    assert cmds, "probe must be non-empty: empty probe = silent no-op gate (R43)"
    joined = " ".join(cmds)
    assert "about:blank" in joined and "BROWSER-KERNEL-OK" in joined, \
        "probe must really launch the kernel and open a page"


def test_repair_install_commands_cover_kernel_and_distro_deps():
    data = _load()
    cmds = recipe_mod.commands_for(data, "install", host="linux")
    joined = " ".join(cmds)
    assert "playwright install chromium" in joined, "kernel download repair missing"
    assert "install-deps" in joined, "distro-profile system deps repair missing"


def test_missing_recipe_probe_is_honest_red_not_silent():
    broken = {"engine": "BROWSER-KERNEL", "hosts": {"linux": {"install": []}}}
    got = recipe_mod.commands_for(broken, "probe", host="linux")
    verdict = bk.verdict_from_probe_output([], got, runner_rc=None, stderr="")
    assert verdict["state"] == "RECIPE_GAP", \
        "a recipe without a probe command must surface as RECIPE_GAP, never OK"


def test_classify_failure_fingerprints():
    assert bk.classify_failure("Executable doesn't exist ... run `playwright install`") \
        == "MISSING_KERNEL"
    assert bk.classify_failure("Connection closed while reading from the driver") == "DRIVER_DEAD"
    assert bk.classify_failure("ModuleNotFoundError: No module named 'playwright'") == "PIP_ABSENT"
    assert bk.classify_failure("some other noise") == "UNKNOWN"


def test_missing_shared_library_is_named_not_lumped_into_driver_death():
    """A node binary that cannot load libatomic reads as 'driver closed' by the
    client, but the loader line names the real cause; chasing instance kills or
    OOM instead wastes the operator's time (field finding 2026-12-02)."""
    raw = ("/usr/local/lib/python3.11/site-packages/playwright/driver/node: "
           "error while loading shared libraries: libatomic.so.1: "
           "cannot open shared object file: No such file or directory")
    assert bk.classify_failure(raw) == "MISSING_SYSTEM_LIBRARY"
    verdict = bk.verdict_from_probe_output(["python3 -c smoke"], [], runner_rc=1, stderr=raw)
    assert verdict["state"] == "MISSING_SYSTEM_LIBRARY"
    text = verdict["guidance"]
    assert "libatomic.so.1" in text, "the missing library name must appear in the guidance"
    assert "libatomic1" in text, "guidance must name the installable package to fix it"
    assert "image" in text.lower(), "container path must point at the image rebuild entry"
    assert "installkit/browser_kernel_selftest.py ensure" in text


def test_three_element_guidance_on_failure():
    verdict = bk.verdict_from_probe_output(
        ["python3 -c smoke"], [], runner_rc=1,
        stderr="Connection closed while reading from the driver")
    assert verdict["state"] == "DRIVER_DEAD"
    text = verdict["guidance"]
    # R63 three elements: named cause+machine, where to fix, re-runnable entry
    assert "kernel self-test" in text and "installkit/browser_kernel_selftest.py ensure" in text
    assert "fleet" in text.lower(), "guidance must point at the fleet page entry"


def test_healthy_probe_reports_ok_without_repair():
    verdict = bk.verdict_from_probe_output(
        ["python3 -c smoke"], ["python3 -m playwright install chromium"],
        runner_rc=0, stderr="", stdout="BROWSER-KERNEL-OK")
    assert verdict["state"] == "OK"
    assert verdict["guidance"] == ""


def test_zero_rc_without_token_is_not_pretended_ok():
    verdict = bk.verdict_from_probe_output(
        ["python3 -c smoke"], [], runner_rc=0, stderr="", stdout="")
    assert verdict["state"] != "OK", \
        "a probe that exits 0 without printing the token never launched a kernel"


def test_container_image_boundary_named_not_silent(monkeypatch):
    monkeypatch.setenv("INSTALLKIT_KERNEL_CONTAINER", "testpike-executor")
    monkeypatch.setattr(bk, "_run", lambda cmd, timeout_s: (1, "", "Executable doesn't exist"))
    verdict = bk.run_selftest(auto_repair=False)
    assert verdict["state"] in ("MISSING_KERNEL", "IMAGE_BOUNDARY")
    assert "overlay" in verdict["guidance"] or "browser" in verdict["guidance"].lower()


def test_run_selftest_probe_invokes_commands(monkeypatch):
    monkeypatch.delenv("INSTALLKIT_KERNEL_CONTAINER", raising=False)
    calls = []

    def fake_run(cmd, timeout_s):
        calls.append(cmd)
        return 0, "BROWSER-KERNEL-OK", ""
    monkeypatch.setattr(bk, "_run", fake_run)
    verdict = bk.run_selftest(auto_repair=True)
    assert verdict["state"] == "OK"
    assert calls, "selftest must really execute the probe command"
