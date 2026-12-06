"""Tricky widget fixture pages (issue #21): pages served, hooks stable, and
every sample action-JSON script passes the real Playwright driver end to end.

The suite reuses the local fixture server on :8899 when it is up and boots a
private instance on a free port otherwise, so the loop is copy-paste runnable
without any platform background.
"""
from __future__ import annotations

import json
import os
import socket
import subprocess
import sys
import time
import urllib.request

import pytest

from driver.webdriver import run_action_json

_HERE = os.path.dirname(os.path.abspath(__file__))
_EXECUTOR_DIR = os.path.dirname(_HERE)
_SAMPLES_DIR = os.path.join(_HERE, "fixtures")

# page file -> a hook string that must be present in the served HTML
TRICKY_PAGES = {
    "tricky-datepicker.html": 'data-testid="date-day"',
    "tricky-nested-frame.html": 'data-testid="frame-host"',
    "tricky-frame-child.html": 'data-testid="child-submit"',
    "tricky-shadow-upload.html": 'data-testid="upload-file"',
}

SAMPLE_SCRIPTS = [
    "sample_tricky_datepicker.json",
    "sample_tricky_nested_frame.json",
    "sample_tricky_shadow_upload.json",
]


def _reachable(base: str) -> bool:
    try:
        with urllib.request.urlopen(base + "tricky-datepicker.html", timeout=3) as resp:
            return resp.status == 200
    except Exception:  # noqa: BLE001 - any failure means "not up yet"
        return False


@pytest.fixture(scope="module")
def fixture_base():
    """Base URL of the fixture server (external one wins, else self-booted)."""
    base = os.environ.get("EXECUTOR_FIXTURES_BASE", "http://127.0.0.1:8899")
    base = base.rstrip("/") + "/"
    if _reachable(base):
        yield base
        return
    with socket.socket() as s:
        s.bind(("127.0.0.1", 0))
        port = s.getsockname()[1]
    proc = subprocess.Popen(
        [sys.executable, os.path.join(_EXECUTOR_DIR, "serve_fixtures.py"),
         "--port", str(port)],
        cwd=_EXECUTOR_DIR, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    base = f"http://127.0.0.1:{port}/"
    deadline = time.time() + 15
    while time.time() < deadline and not _reachable(base):
        time.sleep(0.3)
    try:
        assert _reachable(base), "fixture server did not come up on the private port"
        yield base
    finally:
        # R57 pairing: the self-booted server dies with this module, always.
        proc.terminate()
        try:
            proc.wait(timeout=5)
        except Exception:  # noqa: BLE001
            proc.kill()
            proc.wait(timeout=5)


@pytest.mark.parametrize("page", sorted(TRICKY_PAGES))
def test_tricky_pages_served_with_stable_hooks(fixture_base, page):
    with urllib.request.urlopen(fixture_base + page, timeout=5) as resp:
        assert resp.status == 200, f"{page} should be served by the fixture server"
        html = resp.read().decode("utf-8")
    assert TRICKY_PAGES[page] in html, f"{page} must expose the hook {TRICKY_PAGES[page]!r}"


@pytest.mark.parametrize("sample", SAMPLE_SCRIPTS)
def test_sample_action_json_runs_green(fixture_base, sample):
    path = os.path.join(_SAMPLES_DIR, sample)
    with open(path, "r", encoding="utf-8") as f:
        action_json = f.read()
    json.loads(action_json)  # the shipped file itself must be valid JSON
    outcome = run_action_json(action_json, env_base_url=fixture_base, headless=True)
    failed = [s for s in outcome.steps_timeline if s.get("status") != "ok"]
    assert outcome.result == "pass", (
        f"sample {sample} failed: error_type={outcome.error_type} "
        f"detail={outcome.error_detail} failed_steps={failed}")
