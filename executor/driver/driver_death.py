"""Plain-word triage for Playwright driver-death failures (single source).

When the driver process on an executor dies mid-run, the Playwright client
raises raw pipeline errors ("Connection closed while reading from the
driver" and friends). The platform shows ``error_detail`` verbatim, so a raw
English line violates the error-guidance contract (no named input, no fix
entry, no where-to-look). This module recognises the driver-death fingerprint
family and rebuilds it into a message with the three guidance elements.

Consumers (R40, do not copy the wording elsewhere):
* ``driver/webdriver.py`` — per-run catch and first-failed-step branch;
* ``task_worker.py`` — worker-level catch for start/construct deaths.

Non-matching errors return ``None`` so every other failure keeps its current
wording (zero drift). The Chinese lines are user-facing failure copy pending
the platform locale channel, hence the per-line keep annotations below.
"""
from __future__ import annotations

import socket
from typing import Optional

# Fingerprint families of "the driver/browser process on the executor died".
# Lower-c substring matching; ordered first-hit-wins.
_PIPE_DEATH = "driver_pipe_death"
_TARGET_GONE = "browser_target_gone"
_KILLED = "process_killed"

_FINGERPRINTS: tuple[tuple[str, tuple[str, ...]], ...] = (
    (_KILLED, ("signal: killed", "sigkill", "sigterm", "core dumped",
               "signal 9", "signal 15")),
    (_TARGET_GONE, ("target closed", "target page, context or browser",
                    "browser has been closed", "browser closed",
                    "page crashed")),
    (_PIPE_DEATH, ("connection closed while reading from the driver",
                   "connection closed", "pipe is being closed",
                   "pipe has been ended")),
)

# kind -> (what happened, candidate causes)  — user-facing copy, see module
# docstring; each literal line carries the registered keep annotation.
_KIND_TEXT: dict[str, tuple[str, str]] = {
    _PIPE_DEATH: (
        "的浏览器驱动进程在任务执行途中退出，与它的通信通道被切断",  # no-cjk-keep: user-facing failure copy pending locale channel
        "同机其他任务触发了驱动清理、内存紧张时系统回收了驱动进程、或驱动进程启动后自行崩溃",  # no-cjk-keep: user-facing failure copy pending locale channel
    ),
    _TARGET_GONE: (
        "上的浏览器页面或浏览器进程在任务执行途中被关闭",  # no-cjk-keep: user-facing failure copy pending locale channel
        "浏览器进程崩溃、内存水位触发系统回收、或执行机会话被外部清理",  # no-cjk-keep: user-facing failure copy pending locale channel
    ),
    _KILLED: (
        "的浏览器相关进程被系统强制终止",  # no-cjk-keep: user-facing failure copy pending locale channel
        "内存水位触发系统回收（OOM）、或安全组件拦截了进程",  # no-cjk-keep: user-facing failure copy pending locale channel
    ),
}


def default_executor_name() -> str:
    """Fallback executor identity when the caller has no registered name."""
    return socket.gethostname() or "unknown-executor"


def classify_driver_death(raw: object) -> Optional[str]:
    """Return the death kind for a raw error text, or None when unrelated."""
    text = str(raw or "").lower()
    if not text:
        return None
    for kind, needles in _FINGERPRINTS:
        if any(needle in text for needle in needles):
            return kind
    return None


def plain_driver_death_detail(kind: str, executor_name: Optional[str],
                              raw: object) -> str:
    """Build the three-element message for a recognised death kind.

    Element 1 names the executor machine and the raw error; element 2 gives
    the retry entry with the on-screen path and button label; element 3 says
    where to inspect the component ledger and the executor log.
    """
    what, causes = _KIND_TEXT[kind]
    name = (executor_name or "").strip() or default_executor_name()
    return (
        f"执行机「{name}」{what}（原始错误：{raw}）。"  # no-cjk-keep: user-facing failure copy pending locale channel
        f"可能原因：{causes}。"  # no-cjk-keep: user-facing failure copy pending locale channel
        "处理：可在「执行与试运行」页任务列表对该条目点「重跑」；"  # no-cjk-keep: user-facing failure copy pending locale channel
        "若反复出现，请到「升级中心」部件版本全景查看该执行机的浏览器内核状态，"  # no-cjk-keep: user-facing failure copy pending locale channel
        "并结合执行机运行日志确认是否为内存回收或进程被终止。"  # no-cjk-keep: user-facing failure copy pending locale channel
    )
