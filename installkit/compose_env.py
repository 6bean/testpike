# -*- coding: utf-8 -*-
"""Compose build-environment normalization.

Compose v2 routes image builds through Bake whenever the buildx plugin is
present; on a host without the plugin the CLI prints

    Docker Compose is configured to build using Bake, but buildx isn't installed

on every build and then silently falls back. The install/upgrade transcript is
user-facing, so the fallback is pinned explicitly instead of warned about:
buildx is probed once and COMPOSE_BAKE is set to false when the plugin is
missing. Hosts that carry buildx keep the faster default, and an operator's
explicit COMPOSE_BAKE always wins.

One module for both callers (the first-install composer and the upgrade
recipes): a second copy of this decision would drift, and the two channels are
required to behave identically.
"""
import os
import subprocess

_PROBE: dict[str, bool | None] = {"buildx": None}


def has_buildx(probe=None):
    """True when the docker CLI can load the buildx plugin (probed once)."""
    if probe is not None:
        try:
            return bool(probe())
        except Exception:
            return False
    if _PROBE["buildx"] is None:
        try:
            _PROBE["buildx"] = subprocess.run(
                ["docker", "buildx", "version"], capture_output=True, timeout=30
            ).returncode == 0
        except (OSError, subprocess.SubprocessError):
            _PROBE["buildx"] = False
    return _PROBE["buildx"]


def build_env(base_env=None, probe=None):
    """Environment for a compose invocation: bake disabled only when unsupported."""
    env = dict(os.environ if base_env is None else base_env)
    if env.get("COMPOSE_BAKE"):
        return env
    if not has_buildx(probe):
        env["COMPOSE_BAKE"] = "false"
    return env
