"""Driver-death triage and task-scoped driver cleanup spectra.

RED first: before this package a dead Playwright driver surfaced as the raw
English pipeline error ("Connection closed while reading from the driver"),
and a timed-out task cleaned drivers with a machine-wide ``pkill`` that could
kill the drivers of concurrently running tasks or a second executor instance
on the same host. Both contracts are asserted here:

* every fingerprint family maps to a plain message carrying the three
  guidance elements (naming executor + raw text, retry entry with the exact
  on-screen path, where-to-look path), and unrelated errors keep their
  existing wording (zero drift);
* cleanup only ever signals processes whose pgid equals this task's worker
  pid and whose cmdline is a Playwright driver — never a sibling task's.
"""
from __future__ import annotations

import os
import pathlib
import shutil
import signal
import subprocess
import sys
import tempfile
import time

import pytest

import runner
from driver.driver_death import classify_driver_death, plain_driver_death_detail

PIPE_RAW = "Connection closed while reading from the driver"
TARGET_RAW = "Target page, context or browser has been closed"
KILLED_RAW = "Exception: Process exited abnormally with code -9 (signal: killed)"
UNRELATED_RAW = "net::ERR_CONNECTION_REFUSED at http://192.0.2.8:8080/login"


def test_classify_fingerprints_each_death_family():
    assert classify_driver_death(PIPE_RAW) == "driver_pipe_death"
    assert classify_driver_death(TARGET_RAW) == "browser_target_gone"
    assert classify_driver_death(KILLED_RAW) == "process_killed"


def test_classify_leaves_unrelated_errors_unmatched():
    assert classify_driver_death(UNRELATED_RAW) is None
    assert classify_driver_death("Element not found: #submit-button") is None


def test_plain_detail_carries_three_guidance_elements():
    for kind, raw in (("driver_pipe_death", PIPE_RAW),
                      ("browser_target_gone", TARGET_RAW),
                      ("process_killed", KILLED_RAW)):
        msg = plain_driver_death_detail(kind, "exec-10-0-43-96", raw)
        # element 1: names the executor machine and the offending raw text
        assert "exec-10-0-43-96" in msg and raw in msg
        # element 2: retry entry with the exact on-screen path + button label
        assert "执行与试运行" in msg and "重跑" in msg
        # element 3: where to look (component ledger page path literal)
        assert "升级中心" in msg and "部件版本全景" in msg
        # candidate causes are part of the message (no bare passthrough)
        assert "可能原因" in msg


def test_global_pkill_sweep_is_gone():
    src = pathlib.Path(runner.__file__).read_text(encoding="utf-8")
    assert "pkill" not in src, "machine-wide pkill must stay removed"


def _fake_proc(root: pathlib.Path, pid: int, pgid: int, cmdline: str) -> None:
    d = root / str(pid)
    d.mkdir()
    # stat tail after the parenthesised comm: state ppid pgrp session ...
    (d / "stat").write_text(f"{pid} (python3) S 1 {pgid} {pgid} 0 -1",
                            encoding="utf-8")
    (d / "cmdline").write_bytes(cmdline.encode("utf-8"))


def test_cleanup_targets_only_this_tasks_drivers(tmp_path, monkeypatch):
    _fake_proc(tmp_path, 1001, 1001, "python3 task_worker.py")
    _fake_proc(tmp_path, 1002, 1001, "/opt/py/playwright/driver/node cli.js run-driver")
    _fake_proc(tmp_path, 1003, 1001, "/usr/bin/chromium --headless")
    # sibling task's driver and another executor instance's driver must stay
    _fake_proc(tmp_path, 2002, 2001, "/opt/py/playwright/driver/node cli.js run-driver")
    _fake_proc(tmp_path, 3002, 1, "/opt/py/playwright/driver/node cli.js run-driver")
    killed: list[tuple[int, int]] = []
    monkeypatch.setattr(os, "kill", lambda pid, sig: killed.append((pid, sig)))
    out = runner._cleanup_task_drivers(1001, proc_root=str(tmp_path))
    assert out == [1002]
    assert killed == [(1002, signal.SIGKILL)]


def _alive(pid: int) -> bool:
    try:
        os.kill(pid, 0)
        return True
    except ProcessLookupError:
        return False


@pytest.mark.skipif(not sys.platform.startswith("linux"),
                    reason="pgid cleanup proof needs /proc")
def test_two_real_task_trees_one_timeout_spares_the_other():
    """Concurrent double-task fixture: terminating task A kills A's derived
    driver process but never B's, with no machine-wide sweep involved."""
    root = pathlib.Path(tempfile.mkdtemp(prefix="tp-driver-death-"))
    try:
        driver_dir = root / "playwright" / "driver"
        driver_dir.mkdir(parents=True)
        node = driver_dir / "node"
        node.write_text("#!/usr/bin/env python3\nimport time\ntime.sleep(120)\n")
        node.chmod(0o755)
        sprout = (
            "import subprocess, sys\n"
            f"c = subprocess.Popen([{str(node)!r}])\n"
            "print(c.pid, flush=True)\n"
            "c.wait()\n"
        )
        a = subprocess.Popen([sys.executable, "-c", sprout],
                             stdout=subprocess.PIPE, text=True,
                             start_new_session=True)
        b = subprocess.Popen([sys.executable, "-c", sprout],
                             stdout=subprocess.PIPE, text=True,
                             start_new_session=True)
        try:
            pa = int(a.stdout.readline().strip())
            pb = int(b.stdout.readline().strip())
            deadline = time.time() + 5
            while (not _alive(pa) or not _alive(pb)) and time.time() < deadline:
                time.sleep(0.1)
            assert _alive(pa) and _alive(pb)
            runner._kill_task_group(a)
            runner._cleanup_task_drivers(a.pid)
            a.communicate(timeout=10)
            deadline = time.time() + 5
            while _alive(pa) and time.time() < deadline:
                time.sleep(0.1)
            assert not _alive(pa), "task A driver must be reclaimed"
            assert _alive(pb), "task B driver must survive A's cleanup"
        finally:
            for proc in (a, b):
                try:
                    proc.kill()
                except OSError:
                    pass
            for proc in (a, b):
                try:
                    proc.wait(timeout=10)
                except Exception:  # noqa: BLE001 — best-effort teardown
                    pass
    finally:
        shutil.rmtree(root, ignore_errors=True)
