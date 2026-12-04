"""Anchor locate probe: ordered anchor trials for one registered element.

The page element editor's "test locate" door submits one standalone explore
act that carries the element's anchor list; the executor opens the page once
and tries every anchor in the order the server handed over (confirmed first,
strength x confidence — re-ordering here would be a second ordering source).
These pins cover the pure decision layer plus the two transfer points
(envelope -> step document, step -> webdriver branch), so the browser run in
the closing verification keeps only the real-page surface to prove.
"""
from __future__ import annotations

import pytest

from driver.anchor_locate import (
    ANCHOR_TYPE_WHITELIST,
    locate_anchors,
    normalize_anchors,
)
from explore_worker import BUILTIN_ACTIONS, _parse_envelope, build_script_doc


def test_normalize_keeps_declared_order_and_optional_fields() -> None:
    anchors, dropped = normalize_anchors([
        {"type": "css", "value": "#login", "strength": "high", "note": "primary"},
        {"type": "text", "value": "Sign in"},
    ])
    assert dropped == 0
    assert [a["type"] for a in anchors] == ["css", "text"]
    assert anchors[0]["strength"] == "high"
    assert anchors[0]["note"] == "primary"
    assert anchors[1]["value"] == "Sign in"


def test_normalize_rejects_unknown_type_naming_the_whitelist() -> None:
    with pytest.raises(ValueError) as err:
        normalize_anchors([{"type": "regex", "value": "^Sign"}])
    message = str(err.value)
    assert "regex" in message
    assert "css" in message and "testid" in message


def test_normalize_rejects_blank_value_naming_the_position() -> None:
    with pytest.raises(ValueError) as err:
        normalize_anchors([{"type": "css", "value": "  "}])
    assert "1" in str(err.value)


def test_normalize_rejects_non_list_payload() -> None:
    with pytest.raises(ValueError):
        normalize_anchors("css=#login")


def test_normalize_caps_overflow_and_reports_dropped_count() -> None:
    raw = [{"type": "css", "value": f"#row-{i}"} for i in range(5)]
    anchors, dropped = normalize_anchors(raw, cap=3)
    assert len(anchors) == 3
    assert anchors[-1]["value"] == "#row-2"
    assert dropped == 2


def test_normalize_empty_list_is_a_legitimate_empty_group() -> None:
    anchors, dropped = normalize_anchors([])
    assert anchors == [] and dropped == 0


def test_locate_trials_every_anchor_in_order_and_names_first_hit() -> None:
    anchors = [
        {"type": "css", "value": "#gone"},
        {"type": "text", "value": "Sign in"},
        {"type": "testid", "value": "submit"},
    ]
    counts = {("#gone", "css"): 0, ("Sign in", "text"): 2, ("submit", "testid"): 1}

    rows, first_hit = locate_anchors(
        lambda anchor_type, value: counts[(value, anchor_type)], anchors)

    assert [row["hit"] for row in rows] == [False, True, True]
    assert [row["candidates"] for row in rows] == [0, 2, 1]
    assert first_hit == 1
    assert all("reason" not in row for row in rows if row["hit"])
    assert rows[0]["reason"]


def test_locate_all_miss_reports_no_first_hit() -> None:
    anchors = [{"type": "css", "value": "#a"}, {"type": "css", "value": "#b"}]
    rows, first_hit = locate_anchors(lambda _t, _v: 0, anchors)
    assert first_hit is None
    assert all(row["hit"] is False for row in rows)
    assert [row["reason"] for row in rows] == ["anchor_not_found",
                                               "anchor_not_found"]


def test_reason_codes_stay_stable_for_the_locale_mapping() -> None:
    rows, _ = locate_anchors(lambda _t, _v: 0,
                             [{"type": "rel", "value": "sibling_button"}])
    assert rows[0]["reason"] == "anchor_rel_not_tried"
    assert rows[0]["ms"] == 0

    def broken(_type: str, _value: str) -> int:
        raise RuntimeError("bad selector")

    rows, _ = locate_anchors(broken, [{"type": "css", "value": "??"}])
    assert rows[0]["reason"].startswith("anchor_selector_error")
    assert rows[0]["hit"] is False


def test_locate_measures_per_anchor_duration() -> None:
    rows, _ = locate_anchors(lambda _t, _v: 1,
                             [{"type": "css", "value": "#a"}])
    assert rows[0]["ms"] >= 0


def test_locate_skips_rows_without_usable_anchor() -> None:
    with pytest.raises(ValueError):
        locate_anchors(lambda _t, _v: 1, [{"type": "css", "value": ""}])


def test_envelope_transfers_anchors_and_cap_into_the_step_document() -> None:
    doc = build_script_doc({
        "kind": "explore-act",
        "action": "locate-anchors",
        "url": "http://localhost:5173/demo",
        "arguments": {"maxAnchors": 40},
        "anchors": [
            {"type": "css", "value": "#login"},
            {"type": "text", "value": "Sign in", "strength": "high"},
        ],
    })
    step = doc["steps"][0]
    assert step["action"] == "locate-anchors"
    assert [a["value"] for a in step["anchors"]] == ["#login", "Sign in"]
    assert step["maxAnchors"] == 40
    assert doc["setup"][0]["target"]["url"] == "http://localhost:5173/demo"


def test_envelope_without_anchors_keeps_step_minimal() -> None:
    doc = build_script_doc({
        "kind": "explore-act",
        "action": "locate-anchors",
        "url": "http://localhost:5173/demo",
    })
    assert doc["steps"][0] == {"action": "locate-anchors", "anchors": []}


def test_worker_whitelist_accepts_the_locate_verb() -> None:
    assert "locate-anchors" in BUILTIN_ACTIONS
    parsed = _parse_envelope(
        '{"kind": "explore-act", "action": "locate-anchors",'
        ' "url": "http://localhost:5173/demo", "anchors": []}')
    assert parsed["action"] == "locate-anchors"


def test_whitelist_covers_the_ledger_anchor_types() -> None:
    # tp_web_element.anchors[].type value domain (V544); `rel` stays listed
    # but is reported as not-tried by the browser layer.
    assert set(ANCHOR_TYPE_WHITELIST) == {
        "css", "xpath", "text", "placeholder", "alt", "testid", "rel",
        "role", "label"}
