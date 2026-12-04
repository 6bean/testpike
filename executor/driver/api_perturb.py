"""Response-perturbation assembly — single source for the mutation channel.

Purpose: replay an api-test case against a deliberately disturbed response so
each assertion must prove it actually pins the served data. An assertion that
still passes under a perturbation its row targets is recorded (server side,
later slices) in the invalid-assertion ledger; this module only rewrites the
response and reports one audit note per requested perturbation.

Families (fixed vocabulary, keep in sync with the platform config page):
- field_null      blank the value at a target path (auto: first non-null scalar)
- boundary_flip   negate a number (0 becomes 1) / invert a boolean
- precision_trunc drop the fractional part of a float with a real fraction
- status_tamper   2xx becomes 503, any other code becomes 200
- array_clear     empty the target list (auto: first non-empty list)

Guarantees:
- exactly one note per spec, in spec order (joined back to assertion rows);
- honest no-ops: every unapplied row carries a machine-readable reason;
- hot-updatable environment knobs read at call time:
  EXECUTOR_PERTURB_ENABLED (default on), EXECUTOR_PERTURB_FAMILIES
  (comma allow-list, empty = all), EXECUTOR_PERTURB_MAX_PER_RUN (default 8);
- without any applied row the payload bytes are returned unchanged.
"""
from __future__ import annotations

import json
import os
import re
from typing import Any

FAMILIES = ("field_null", "boundary_flip", "precision_trunc",
            "status_tamper", "array_clear")

_BODY_FAMILIES = frozenset(FAMILIES) - {"status_tamper"}
_DEFAULT_MAX_PER_RUN = 8


def _env(name: str, default: str) -> str:
    return os.environ.get(name, default)


def _parse_path(path: str) -> list | None:
    """Parse the restricted JsonPath dialect $.a.b[0].c into token steps.

    Returns None for any shape outside the dialect (the caller reports it as
    path-not-found; the assembler never guesses an address)."""
    if path is None or path == "$":
        return []
    if not isinstance(path, str) or not path.startswith("$"):
        return None
    tokens: list = []
    rest = path[1:]
    i = 0
    while i < len(rest):
        ch = rest[i]
        if ch == ".":
            m = re.match(r"[^.\[\]]+", rest[i + 1:])
            if not m:
                return None
            tokens.append(m.group(0))
            i += 1 + m.end()
        elif ch == "[":
            j = rest.find("]", i)
            if j < 0:
                return None
            inner = rest[i + 1:j]
            if inner.isdigit():
                tokens.append(int(inner))
            elif len(inner) >= 2 and inner[0] == inner[-1] == '"':
                tokens.append(inner[1:-1])
            else:
                return None
            i = j + 1
        else:
            return None
    return tokens


def _locate(root, tokens: list) -> tuple[Any, Any, bool]:
    """Return (container, key, found) for the target address."""
    cur = root
    for tok in tokens[:-1]:
        try:
            cur = cur[tok]
        except (IndexError, KeyError, TypeError):
            return None, None, False
    if not tokens:
        return None, None, True
    last = tokens[-1]
    if isinstance(cur, dict) and isinstance(last, str) and last in cur:
        return cur, last, True
    if isinstance(cur, list) and isinstance(last, int) and 0 <= last < len(cur):
        return cur, last, True
    return None, None, False


def _is_scalar(value) -> bool:
    return isinstance(value, (str, int, float, bool)) and value is not None


def _walk(node, prefix: str):
    """Document-order walk over every addressable value (pre-order)."""
    yield prefix, node
    if isinstance(node, dict):
        for key, value in node.items():
            yield from _walk(value, f"{prefix}.{key}")
    elif isinstance(node, list):
        for idx, value in enumerate(node):
            yield from _walk(value, f"{prefix}[{idx}]")


def _matches(family: str, value) -> bool:
    if family == "field_null":
        return _is_scalar(value)
    if family == "boundary_flip":
        return isinstance(value, bool) or isinstance(value, (int, float))
    if family == "precision_trunc":
        return (isinstance(value, float) and not isinstance(value, bool)
                and value != int(value))
    if family == "array_clear":
        return isinstance(value, list) and bool(value)
    return False


def _auto_target(family: str, payload) -> str | None:
    for path, value in _walk(payload, "$"):
        if path != "$" and _matches(family, value):
            return path
    return None


def _apply_body_family(family: str, payload, path: str):
    """Mutate the payload in place at the resolved path.

    Returns (ok, note_fields). note_fields carries before/after on success or
    a reason on refusal; the caller assembles the final note dict."""
    tokens = _parse_path(path)
    if tokens is None:
        return False, {"reason": "path-not-found"}
    container, key, found = _locate(payload, tokens)
    if not found:
        return False, {"reason": "path-not-found"}
    if not tokens:
        # root itself cannot be blanked/emptied without losing the document
        return False, {"reason": "type-mismatch"}
    before = container[key]
    if not _matches(family, before):
        if family == "precision_trunc" and isinstance(before, (int, float)) \
                and not isinstance(before, bool):
            return False, {"reason": "no-fraction"}
        return False, {"reason": "type-mismatch"}
    if family == "field_null":
        container[key] = None
        after = None
    elif family == "boundary_flip":
        if isinstance(before, bool):
            after = not before
        else:
            after = -before if before != 0 else 1
        container[key] = after
    elif family == "precision_trunc":
        after = int(before)
        container[key] = after
    else:  # array_clear
        after = []
        container[key] = after
    return True, {"before": before, "after": after}


def apply_perturbations(status: int, body_text: str,
                        specs) -> tuple[int, str, list[dict]]:
    """Rewrite the served response for the requested perturbation specs.

    specs: one dict or a list of {"family", "path"(optional)}. Returns the
    (possibly new) status, the (possibly new) body text and one note per
    spec. The payload is parsed lazily and only re-serialized when at least
    one body-family row applied, so refusals never churn the bytes."""
    if isinstance(specs, dict):
        specs = [specs]
    specs = [s for s in (specs or []) if isinstance(s, dict)]
    notes: list[dict] = []
    if not specs:
        return status, body_text, notes

    enabled = _env("EXECUTOR_PERTURB_ENABLED", "1") != "0"
    allow_raw = _env("EXECUTOR_PERTURB_FAMILIES", "").strip()
    allow = {f.strip() for f in allow_raw.split(",") if f.strip()} if allow_raw else set(FAMILIES)
    try:
        max_applied = int(_env("EXECUTOR_PERTURB_MAX_PER_RUN",
                               str(_DEFAULT_MAX_PER_RUN)))
    except ValueError:
        max_applied = _DEFAULT_MAX_PER_RUN

    payload = None
    payload_valid = False
    new_status = status
    applied = 0
    mutated = False

    for spec in specs:
        family = str(spec.get("family") or "")
        path = spec.get("path")
        note = {"family": family, "path": path, "applied": False}
        # Echo the orchestrator's join key (assertion row under test) onto
        # every note, applied or no-op, so core settles per-probe verdicts.
        if "target" in spec:
            note["target"] = spec["target"]
        if not enabled:
            note["reason"] = "disabled"
            notes.append(note)
            continue
        if family not in FAMILIES:
            note["reason"] = "unknown-family"
            notes.append(note)
            continue
        if family not in allow:
            note["reason"] = "family-off"
            notes.append(note)
            continue
        if applied >= max_applied:
            note["reason"] = "over-cap"
            notes.append(note)
            continue
        if family == "status_tamper":
            note["before"] = new_status
            new_status = 503 if 200 <= new_status < 300 else 200
            note["after"] = new_status
            note["applied"] = True
            note["path"] = "$.status"
            applied += 1
            notes.append(note)
            continue
        if payload is None and not payload_valid:
            try:
                payload = json.loads(body_text or "")
                payload_valid = True
            except ValueError:
                payload = None
        if not payload_valid:
            note["reason"] = "body-not-json"
            notes.append(note)
            continue
        if path is None or path == "":
            path = _auto_target(family, payload)
            if path is None:
                note["reason"] = ("no-fraction" if family == "precision_trunc"
                                  else "no-target")
                note["path"] = None
                notes.append(note)
                continue
            note["path"] = path
        ok, fields = _apply_body_family(family, payload, str(path))
        note.update(fields)
        if ok:
            note["applied"] = True
            applied += 1
            mutated = True
        notes.append(note)

    out_body = json.dumps(payload, ensure_ascii=False) if mutated else body_text
    return new_status, out_body, notes
