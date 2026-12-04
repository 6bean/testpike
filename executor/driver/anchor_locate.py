"""Ordered anchor trials for one registered page element.

The element editor's "test locate" door hands the executor the element's
anchor list exactly as the ledger orders it (confirmed rows first, then
strength x confidence). The executor opens the page once and tries every
anchor on that page, reporting per-anchor hit / candidate count / elapsed
milliseconds; ordering stays server-side (re-scoring here would be a second
ordering source).

Kept separate from the driver so the decision layer runs without a browser:
the browser layer only supplies ``count_of(anchor_type, value)``.

Failure text policy: this module emits stable reason codes (see REASON_*),
never prose. Core maps a code to the user-language sentence, so the executor
carries no user copy and the locale track stays single-source.
"""
from __future__ import annotations

import time
from typing import Callable, Iterable, Optional, Tuple

# Value domain of tp_web_element.anchors[].type (V544), mirrored from
# WebDriverExecutor.ANCHOR_TYPES by the locate probe tests.
ANCHOR_TYPE_WHITELIST = ("css", "xpath", "text", "placeholder", "alt",
                         "testid", "rel", "role", "label")

# Default per-request cap; the install key element.locate.max-anchors is read
# by core and rides the envelope, so this literal is only the executor-side
# fallback for envelopes without the field.
MAX_ANCHORS_DEFAULT = 50

# Per-anchor outcome codes. Core renders each code as a locale sentence; the
# codes are the contract, keep them stable.
REASON_NOT_FOUND = "anchor_not_found"
REASON_SELECTOR_ERROR = "anchor_selector_error"
REASON_REL_NOT_TRIED = "anchor_rel_not_tried"


def normalize_anchors(raw: object,
                      cap: int = MAX_ANCHORS_DEFAULT) -> Tuple[list[dict], int]:
    """Validate anchor rows and clip them to ``cap``.

    Returns the kept rows (declared order preserved, optional ``strength`` /
    ``note`` carried through) plus how many rows the cap dropped.
    """
    if not isinstance(raw, list):
        raise ValueError(
            "anchor payload must be an array of {type, value} rows, got "
            f"{type(raw).__name__}")
    rows: list[dict] = []
    for position, row in enumerate(raw, start=1):
        if not isinstance(row, dict):
            raise ValueError(
                f"anchor row {position} is not an object: each row needs "
                "a type and a value")
        anchor_type = str(row.get("type") or "").strip()
        value = str(row.get("value") or "").strip()
        if anchor_type not in ANCHOR_TYPE_WHITELIST:
            raise ValueError(
                f"anchor row {position} type {anchor_type!r} is not supported "
                "(allowed: css/xpath/text/placeholder/alt/testid/role/label/rel)")
        if not value:
            raise ValueError(
                f"anchor row {position} has an empty value: fill in the value "
                "for this anchor type in the page element library and retry")
        kept = {"type": anchor_type, "value": value}
        for optional in ("strength", "note"):
            if row.get(optional):
                kept[optional] = row[optional]
        rows.append(kept)
    limit = cap if isinstance(cap, int) and cap > 0 else MAX_ANCHORS_DEFAULT
    dropped = max(0, len(rows) - limit)
    return rows[:limit], dropped


def locate_anchors(count_of: Callable[[str, str], int],
                   anchors: Iterable[dict]) -> Tuple[list[dict], Optional[int]]:
    """Try every anchor in order; report rows and the first hit position."""
    ordered, _ = normalize_anchors(list(anchors))
    if not ordered:
        raise ValueError("no anchors to try: the element has an empty anchor set")

    rows: list[dict] = []
    first_hit: Optional[int] = None
    for index, anchor in enumerate(ordered):
        anchor_type = anchor["type"]
        value = anchor["value"]
        if anchor_type == "rel":
            # Relative anchors need a confirmed neighbour locator; the
            # resolver lands with the self-heal batch, so report honestly
            # instead of scoring a false miss.
            rows.append({"index": index, "type": anchor_type, "value": value,
                         "hit": False, "candidates": 0, "ms": 0,
                         "reason": REASON_REL_NOT_TRIED})
            continue
        started = time.perf_counter()
        failure: Optional[str] = None
        candidates = 0
        try:
            candidates = int(count_of(anchor_type, value))
        except Exception as exc:  # a broken selector must not abort siblings
            failure = f"{REASON_SELECTOR_ERROR}: {type(exc).__name__}"
        elapsed_ms = int((time.perf_counter() - started) * 1000)
        hit = failure is None and candidates > 0
        row = {"index": index, "type": anchor_type, "value": value,
               "hit": hit, "candidates": candidates, "ms": elapsed_ms}
        if not hit:
            row["reason"] = failure or REASON_NOT_FOUND
        rows.append(row)
        if hit and first_hit is None:
            first_hit = index
    return rows, first_hit
