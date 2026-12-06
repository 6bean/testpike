"""Lazy-route warm preamble contract.

The chat route is lazily compiled by vite and its deps get re-optimized
whenever a parallel chain edits the frontend. A storm round showed four
specs failing the very first chat-panel mount expect while a standalone
warm probe mounted in 0.6-0.7s, i.e. the cold-compile window crossed the
in-test mount budget (P16). The shared preamble helper must absorb that
window before the measured assertion round.

This contract pins the tooling shape: conftest exposes the helper with a
hot-configurable budget key, and the two specs proven red in that round
call the preamble before their first mount assertion. Rolling the
preamble out to the remaining chat-family specs is tracked on disk.
"""
import pathlib

E2E_DIR = pathlib.Path(__file__).parent
RED_SPECS = (
    "test_chat_undo_one_key_spectrum.py",
    "test_chat_context_waterline.py",
)


def test_conftest_exposes_warm_helper_with_hot_budget_key():
    src = (E2E_DIR / "conftest.py").read_text(encoding="utf-8")
    assert "def warm_chat_route(" in src, (
        "conftest must own the single chat-family warm preamble helper"
    )
    assert "TP_E2E_CHAT_WARM_BUDGET_MS" in src, (
        "the warm budget must come from the hot-configurable env key, "
        "not a restated literal"
    )


def test_red_specs_call_warm_preamble_before_first_mount_assert():
    for name in RED_SPECS:
        src = (E2E_DIR / name).read_text(encoding="utf-8")
        call_at = src.find("warm_chat_route(")
        assert call_at != -1, f"{name} does not use the shared warm preamble"
        mount_at = src.find('data-test="chat-panel"')
        assert mount_at != -1, f"{name} lost its first mount assertion"
        assert call_at < mount_at, (
            f"{name}: warm preamble must run before the measured "
            "chat-panel mount assertion"
        )
