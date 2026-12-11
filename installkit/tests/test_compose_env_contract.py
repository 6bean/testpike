# -*- coding: utf-8 -*-
"""Compose build-environment contracts.

The upgrade transcript showed, on a host without the buildx plugin:

    Docker Compose is configured to build using Bake, but buildx isn't installed

on every build. Nothing was broken (compose falls back silently), but a
user-facing installer must not narrate a scary line that it can resolve itself.
These contracts pin the resolution: bake is pinned off only when the plugin is
absent, an operator's explicit COMPOSE_BAKE always wins, and both delivery
channels (first install, upgrade) ride the same helper.
"""
import sys
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(REPO / "installkit"))

import compose_env  # noqa: E402


def test_bake_disabled_only_when_buildx_is_missing():
    env = compose_env.build_env({"PATH": "/usr/bin"}, probe=lambda: False)
    assert env["COMPOSE_BAKE"] == "false"
    keep = compose_env.build_env({"PATH": "/usr/bin"}, probe=lambda: True)
    assert "COMPOSE_BAKE" not in keep, "hosts with buildx must keep the faster default"


def test_operator_choice_is_never_overridden():
    env = compose_env.build_env({"COMPOSE_BAKE": "true"}, probe=lambda: False)
    assert env["COMPOSE_BAKE"] == "true"
    env_off = compose_env.build_env({"COMPOSE_BAKE": "false"}, probe=lambda: True)
    assert env_off["COMPOSE_BAKE"] == "false"


def test_probe_failure_is_treated_as_missing_plugin():
    def boom():
        raise OSError("docker not on PATH")

    assert compose_env.has_buildx(probe=boom) is False


def test_both_delivery_channels_use_the_helper():
    upgrade = (REPO / "installkit" / "upgrade_recipe.py").read_text(encoding="utf-8")
    build_calls = [line for line in upgrade.splitlines() if '"build"]' in line or '"up", "-d"]' in line]
    assert build_calls, "compose invocations moved - update this contract with them"
    joined = upgrade[upgrade.index("def cmd_images"):upgrade.index("def cmd_rollout")]
    assert "env=compose_env.build_env()" in joined, \
        "the image build must pass the normalized environment"
    boot = (REPO / "installkit" / "s1_bootstrap.py").read_text(encoding="utf-8")
    execute = boot[boot.index("def _execute("):boot.index("def ", boot.index("def _execute(") + 10)]
    assert "env=compose_env.build_env()" in execute, \
        "the first-install composer must pass the normalized environment"
