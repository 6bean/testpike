"""Session-level cooperative frame provider (third scrcpy shape: co-capture).

Bidirectional fixture per the acceptance surface: a frame hit on a live
session and an honest refusal when no session can serve the request. The
provider must reuse the existing watch_frame hook and the monitor frame sink
as its single sources, so every frame shape asserted here matches what
_emit_monitor_frame persists.
"""
from __future__ import annotations

import json
import pathlib
import sys
import time

HERE = pathlib.Path(__file__).resolve().parent
EXECUTOR_ROOT = HERE.parent
sys.path.insert(0, str(EXECUTOR_ROOT))

from driver.mobile import co_frame


class _FakeAdapter:
    def __init__(self, frames=None, raises=False):
        self._frames = list(frames or [])
        self._raises = raises
        self.calls = 0

    def watch_frame(self, artifact_dir, max_width=None):
        self.calls += 1
        if self._raises:
            raise RuntimeError("bridge unreachable")
        return self._frames.pop(0) if self._frames else None


class _NoWatchAdapter:
    pass


def _ctx(tmp_path, task_id=7, sink=True):
    payload = {"taskId": task_id}
    if sink:
        payload["_monitorFrameSink"] = str(tmp_path / "frames.jsonl")
    return payload


def _write_frames(sink_path, rows):
    with open(sink_path, "w", encoding="utf-8") as f:
        f.writelines(json.dumps(row, ensure_ascii=False) + "\n" for row in rows)


def _teardown(task_id):
    co_frame.release_run_session({"taskId": task_id})


def test_live_session_hit_via_watch_hook(tmp_path):
    adapter = _FakeAdapter(frames=[{"image": "aW1nLTE="}])
    key = co_frame.register_run_session(adapter, _ctx(tmp_path), str(tmp_path))
    assert key == 7
    try:
        res = co_frame.current_frame(7, step={"text": "tap ok"})
        assert res["ok"] is True
        assert res["source"] == "live-hook"
        assert res["frame"]["image"] == "aW1nLTE="
        assert res["frame"]["sensitive"] is False
        assert isinstance(res["frame"]["ts"], float)
    finally:
        _teardown(7)


def test_sensitive_flag_single_source_on_credential_step(tmp_path):
    adapter = _FakeAdapter(frames=[{"image": "aW1nLTI="}])
    co_frame.register_run_session(adapter, _ctx(tmp_path), str(tmp_path))
    try:
        res = co_frame.current_frame(7, step={"text": "type {{CRED:login-pw}}"})
        assert res["ok"] is True
        assert res["frame"]["sensitive"] is True
    finally:
        _teardown(7)


def test_hook_failure_falls_back_to_sink_tail(tmp_path):
    ctx = _ctx(tmp_path)
    recent = time.time() - 5.0
    _write_frames(ctx["_monitorFrameSink"], [
        {"image": "b2xk", "ts": recent - 20.0, "taskId": 7, "stepNo": 1},
        {"image": "dGFpbA==", "ts": recent, "taskId": 7, "stepNo": 2},
    ])
    adapter = _FakeAdapter(raises=True)
    co_frame.register_run_session(adapter, ctx, str(tmp_path))
    try:
        res = co_frame.current_frame(7)
        assert res["ok"] is True
        assert res["source"] == "sink-tail"
        assert res["frame"]["image"] == "dGFpbA=="
    finally:
        _teardown(7)


def test_stale_sink_tail_refuses_honestly(tmp_path, monkeypatch):
    monkeypatch.setenv("EXECUTOR_CO_FRAME_MAX_AGE_S", "30")
    ctx = _ctx(tmp_path)
    _write_frames(ctx["_monitorFrameSink"],
                  [{"image": "b2xk", "ts": 1000.0, "taskId": 7, "stepNo": 1}])
    co_frame.register_run_session(_NoWatchAdapter(), ctx, str(tmp_path))
    try:
        res = co_frame.current_frame(7, now=1000.0 + 31.0)
        assert res["ok"] is False
        assert res["reason"] == "coframe.frame-stale"
        assert "31" in res["detail"]
    finally:
        _teardown(7)


def test_missing_session_refuses_without_raising(tmp_path):
    res = co_frame.current_frame("no-such-task")
    assert res["ok"] is False
    assert res["reason"] == "coframe.no-session"
    assert res["detail"]


def test_register_is_noop_without_frame_source(tmp_path):
    ctx = _ctx(tmp_path, task_id=9, sink=False)
    assert co_frame.register_run_session(_NoWatchAdapter(), ctx, str(tmp_path)) is None
    res = co_frame.current_frame(9)
    assert res["ok"] is False
    assert res["reason"] == "coframe.no-session"


def test_release_closes_the_session(tmp_path):
    adapter = _FakeAdapter(frames=[{"image": "eA=="}, {"image": "eQ=="}])
    co_frame.register_run_session(adapter, _ctx(tmp_path), str(tmp_path))
    assert co_frame.current_frame(7)["ok"] is True
    co_frame.release_run_session({"taskId": 7})
    assert co_frame.current_frame(7)["ok"] is False


def test_registry_bounds_and_ttl_evict_sessions(tmp_path, monkeypatch):
    monkeypatch.setenv("EXECUTOR_CO_FRAME_MAX_SESSIONS", "2")
    adapter = _FakeAdapter(frames=[{"image": "aQ=="}])
    t0 = 1700000000.0
    co_frame.register_run_session(adapter, _ctx(tmp_path, task_id=1), str(tmp_path), now=t0)
    co_frame.register_run_session(adapter, _ctx(tmp_path, task_id=2), str(tmp_path), now=t0 + 1)
    assert sorted(co_frame.active_sessions(now=t0 + 2)) == [1, 2]
    co_frame.register_run_session(adapter, _ctx(tmp_path, task_id=3), str(tmp_path), now=t0 + 2)
    assert 1 not in co_frame.active_sessions(now=t0 + 2)
    co_frame.release_run_session({"taskId": 2})
    monkeypatch.setenv("EXECUTOR_CO_FRAME_SESSION_TTL_S", "10")
    assert co_frame.current_frame(3, now=t0 + 13)["reason"] == "coframe.no-session"
    co_frame.release_run_session({"taskId": 3})


def test_env_hot_update_widens_age_gate(tmp_path, monkeypatch):
    monkeypatch.setenv("EXECUTOR_CO_FRAME_MAX_AGE_S", "600")
    ctx = _ctx(tmp_path)
    _write_frames(ctx["_monitorFrameSink"],
                  [{"image": "b2xk", "ts": 1000.0, "taskId": 7, "stepNo": 1}])
    co_frame.register_run_session(_NoWatchAdapter(), ctx, str(tmp_path))
    try:
        res = co_frame.current_frame(7, now=1500.0)
        assert res["ok"] is True
        assert res["source"] == "sink-tail"
    finally:
        _teardown(7)
