""": the service-agent heartbeat carries a live browser-kernel row
consumed from the single-source executor probe (R40: no second smoke), and
every non-green outcome keeps the family honestly absent from the ledger."""
from __future__ import annotations

import sys
from pathlib import Path

import pytest

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
import service_agent as sa  # noqa: E402


@pytest.fixture(autouse=True)
def reset_probe_holder():
    sa._kernel_probe_holder.update(resolved=False, probe=None, note=None)
    yield
    sa._kernel_probe_holder.update(resolved=False, probe=None, note=None)


def _stub_executor_dir(tmp_path: Path, body: str) -> Path:
    pkg = tmp_path / "exec"
    pkg.mkdir()
    (pkg / "capabilities.py").write_text(body, encoding="utf-8")
    return pkg


GREEN_MODULE = (
    "def browser_kernel_probe(**kw):\n"
    "    return {'state': 'OK', 'version': '1.48.0'}\n")


def test_green_probe_yields_kernel_row(tmp_path):
    pkg = _stub_executor_dir(tmp_path, GREEN_MODULE)
    sa._kernel_probe_holder.update(resolved=False, probe=None)
    row = sa.kernel_components_row(executor_dir=pkg)
    assert row == {"family": "browser-kernel", "currentVersion": "1.48.0"}


def test_dead_driver_yields_no_row(tmp_path):
    pkg = _stub_executor_dir(tmp_path,
                            "def browser_kernel_probe(**kw):\n"
                            "    return {'state': 'DRIVER_DEAD', "
                            "'detail': 'Connection closed'}\n")
    assert sa.kernel_components_row(executor_dir=pkg) is None


def test_unknown_yields_no_row(tmp_path):
    pkg = _stub_executor_dir(tmp_path,
                             "def browser_kernel_probe(**kw):\n"
                             "    return {'state': 'UNKNOWN'}\n")
    assert sa.kernel_components_row(executor_dir=pkg) is None


def test_broken_channel_yields_no_row(tmp_path):
    pkg = _stub_executor_dir(tmp_path,
                             "def browser_kernel_probe(**kw):\n"
                             "    raise RuntimeError('channel broken')\n")
    assert sa.kernel_components_row(executor_dir=pkg) is None


def test_missing_probe_symbol_yields_no_row(tmp_path):
    pkg = _stub_executor_dir(tmp_path, "VALUE = 1\n")
    assert sa.kernel_components_row(executor_dir=pkg) is None


def test_probe_is_resolved_once_per_process(tmp_path, monkeypatch):
    pkg = _stub_executor_dir(tmp_path,
                             "CALLS = []\n"
                             "def browser_kernel_probe(**kw):\n"
                             "    CALLS.append(1)\n"
                             "    return {'state': 'OK', 'version': 'live'}\n")
    sa.kernel_components_row(executor_dir=pkg)
    sa.kernel_components_row(executor_dir=pkg)
    assert sa._kernel_probe_holder["resolved"] is True


def test_env_dir_takes_precedence(tmp_path, monkeypatch):
    pkg = _stub_executor_dir(tmp_path, GREEN_MODULE)
    monkeypatch.setenv("TP_EXECUTOR_DIR", str(pkg))
    row = sa.kernel_components_row()
    assert row and row["family"] == "browser-kernel"


def test_build_report_appends_kernel_row_only_when_green(tmp_path):
    root = tmp_path / "srv"
    sa._kernel_probe_holder.update(resolved=True,
                                   probe=lambda **kw: {"state": "OK",
                                                       "version": "9.9"})
    rows = sa.build_report(root, agent_version="1.0.0")
    families = [r["family"] for r in rows]
    assert "browser-kernel" in families
    sa._kernel_probe_holder.update(resolved=True,
                                   probe=lambda **kw: {"state": "PIP_ABSENT"})
    families = [r["family"] for r in sa.build_report(root, agent_version="1.0.0")]
    assert "browser-kernel" not in families
