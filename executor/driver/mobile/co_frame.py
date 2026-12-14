"""Session-level cooperative frame provider (scrcpy third shape: co-capture).

Beyond the read-only monitor and the takeover audit trail
(takeover_input_contract), a bypass collaborator (e.g. an assistant working on
the live screen of a running app-automation task) needs the CURRENT frame on
demand instead of waiting for the next heartbeat batch. This module keeps a
bounded per-session registry: app_worker opens one entry when a monitor run
starts and closes it in the run's finally path; collaborators call
current_frame(session_key).

Single-source rule (no second capture path): frames are served through the
exact same channels the monitor already owns —
* the adapter watch_frame hook (bridge_watch_frame -> monitor_frame_from_artifacts
  -> downsample_to_frame is the only encoder on the face), and
* the monitor frame sink JSONL parsed by the shared sink loader (load_frames).
A refusal is always an honest dict (reason code + detail), never an exception:
the caller may be a poll loop that must keep serving other sessions.
"""
from __future__ import annotations

import os
import threading
import time

from driver.mobile.contracts import step_references_credential
from driver.mobile.monitor_slice import load_frames

REASON_NO_SESSION = "coframe.no-session"
REASON_FRAME_STALE = "coframe.frame-stale"
REASON_NO_FRAME = "coframe.no-frame"

_DEFAULT_MAX_AGE_S = 90.0
_DEFAULT_SESSION_TTL_S = 3600.0
_DEFAULT_MAX_SESSIONS = 32

_LOCK = threading.Lock()
_SESSIONS: dict = {}


def _env_float(name: str, default: float) -> float:
    raw = os.environ.get(name, "")
    try:
        val = float(raw)
    except ValueError:
        return default
    return val if val > 0 else default


def _env_int(name: str, default: int) -> int:
    raw = os.environ.get(name, "")
    try:
        val = int(raw)
    except ValueError:
        return default
    return val if val > 0 else default


def _refuse(reason: str, detail: str) -> dict:
    return {"ok": False, "reason": reason, "detail": detail}


def _prune_locked(now: float) -> None:
    ttl = _env_float("EXECUTOR_CO_FRAME_SESSION_TTL_S", _DEFAULT_SESSION_TTL_S)
    for key in [k for k, entry in _SESSIONS.items()
                if now - entry["last_used"] > ttl]:
        _SESSIONS.pop(key, None)
    cap = _env_int("EXECUTOR_CO_FRAME_MAX_SESSIONS", _DEFAULT_MAX_SESSIONS)
    while len(_SESSIONS) > cap:
        oldest = min(_SESSIONS, key=lambda k: _SESSIONS[k]["last_used"])
        _SESSIONS.pop(oldest, None)


def register_run_session(adapter, ctx: dict, art_dir: str,
                         now: float | None = None) -> object:
    """Bind one running task to its existing frame sources; returns the key.

    No-op (returns None) when the task has neither a watch_frame hook nor a
    monitor sink — a run without a frame source must not advertise a session.
    """
    key = (ctx or {}).get("taskId")
    if key is None:
        return None
    sink = (ctx or {}).get("_monitorFrameSink")
    hook = getattr(adapter, "watch_frame", None)
    if not sink and not callable(hook):
        return None
    stamp = now if now is not None else time.time()
    with _LOCK:
        _SESSIONS[key] = {"adapter": adapter, "sink": sink, "art_dir": art_dir,
                          "registered": stamp, "last_used": stamp}
        _prune_locked(stamp)
    return key


def release_run_session(ctx: dict) -> None:
    """Drop the session bound to this run ctx (idempotent)."""
    key = (ctx or {}).get("taskId")
    if key is None:
        return
    with _LOCK:
        _SESSIONS.pop(key, None)


def active_sessions(now: float | None = None) -> list:
    """Keys currently able to serve frames (observability for the runner log)."""
    stamp = now if now is not None else time.time()
    with _LOCK:
        _prune_locked(stamp)
        return list(_SESSIONS)


def _serve_label(frame: dict, step, key, source: str, now: float) -> dict:
    out = dict(frame, taskId=key, source=source, ts=now)
    if step is not None:
        out["sensitive"] = step_references_credential(step)
    else:
        # No step context to reconcile against: keep the persisted flag when
        # the source carries one, otherwise stay conservative on the bypass.
        out.setdefault("sensitive", True)
    return out


def current_frame(session_key, step: dict | None = None,
                  art_dir: str | None = None,
                  now: float | None = None) -> dict:
    """Serve the current frame of one live session to a bypass collaborator.

    Live hook first (freshest pixels), sink tail as the honest fallback; the
    tail must pass the staleness gate so "current" never silently degrades
    into an old screen.
    """
    stamp = now if now is not None else time.time()
    with _LOCK:
        _prune_locked(stamp)
        entry = _SESSIONS.get(session_key)
        if entry is not None:
            entry["last_used"] = stamp
            entry_snapshot = dict(entry)
    if entry is None:
        return _refuse(REASON_NO_SESSION,
                       f"no live cooperative-capture session for {session_key!r} "
                       "(the run is not on this executor, has no monitor sink, "
                       "or already finished)")
    hook = getattr(entry_snapshot["adapter"], "watch_frame", None)
    if callable(hook):
        try:
            frame = hook(art_dir or entry_snapshot["art_dir"])
        except Exception:
            frame = None
        if isinstance(frame, dict) and frame.get("image"):
            return {"ok": True, "source": "live-hook",
                    "frame": _serve_label(frame, step, session_key,
                                          "live-hook", stamp)}
    sink = entry_snapshot.get("sink")
    frames = load_frames(sink) if sink else []
    if not frames:
        return _refuse(REASON_NO_FRAME,
                       f"session {session_key!r} is live but no frame has been "
                       "captured yet (watch hook unavailable and the sink is empty)")
    tail = frames[-1]
    ts = tail.get("ts")
    age = stamp - float(ts) if isinstance(ts, (int, float)) else None
    max_age = _env_float("EXECUTOR_CO_FRAME_MAX_AGE_S", _DEFAULT_MAX_AGE_S)
    if age is not None and age > max_age:
        return _refuse(REASON_FRAME_STALE,
                       f"latest sink frame of session {session_key!r} is "
                       f"{int(age)}s old (gate {int(max_age)}s) — serving it "
                       "as current would mislead the collaborator")
    return {"ok": True, "source": "sink-tail",
            "frame": _serve_label(tail, step, session_key, "sink-tail", stamp)}
