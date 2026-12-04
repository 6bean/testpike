"""Agent tool-call trajectory reading and assertions (single source).

Purpose: a test case can pin what an AI application actually did, not only
what it answered. The subject is reached over an OpenAI-compatible endpoint
(the transport used by the external evaluation target), and this module turns
whatever the transport returned into an ordered list of tool calls, then
judges the four trajectory assertion kinds of the case assertion surface:

- tool_called      a named tool must appear in the trajectory
- call_order       the tool sequence must match (ordered subsequence by
                   default, ``mode: "exact"`` for an equal sequence)
- call_count_max   the total number of tool calls must stay within a bound
- terminal_closed  the final state must carry no call without its result

Accepted payload shapes (both are produced by OpenAI-compatible servers):
- completed messages: ``[{"role": "assistant", "tool_calls": [...]},
  {"role": "tool", "tool_call_id": "..."}]`` or a response object with
  ``choices[].message.tool_calls``;
- streamed fragments: ``[{"choices": [{"delta": {"tool_calls":
  [{"index": 0, "id": "...", "function": {"name": ..., "arguments": ...}}]}}]}]``
  where ``id``/``name`` arrive once and ``arguments`` arrive in pieces.
  Fragments are merged per ``index`` by appending non-empty pieces, the same
  rule the platform-side stream reader uses, so both faces agree on what one
  call is.

Result evidence: when the payload carries tool results, a call is closed only
if its ``id`` has one. When no result channel is carried, a call counts as
closed only if the stream reached a terminal finish reason and its arguments
form complete JSON; a stream cut with ``finish_reason: "length"`` leaves the
call open instead of silently passing.

Nothing defaults to a pass: an unknown kind, a missing operand, an unreadable
payload or an empty trajectory under a positive assertion all raise
``TrajectoryAssertionError`` carrying a machine-readable ``code`` and the
observed values, so the failure row can explain itself on screen.

The verdict on whether the trajectory achieved the goal is NOT made here —
that synthesis belongs to the judge service (single decision source), this
module only reads and pins the observed calls.
"""
from __future__ import annotations

import json
from typing import Any, Dict, Iterable, List, Optional, Tuple

KINDS = ("tool_called", "call_order", "call_count_max", "terminal_closed")

_ORDER_MODES = ("subsequence", "exact")


class TrajectoryAssertionError(ValueError):
    """Assertion could not be satisfied (or the row/payload was invalid)."""

    def __init__(self, code: str, message: str):
        super().__init__(f"[{code}] {message}")
        self.code = code


class ToolCall:
    """One tool call emitted by the application under test."""

    __slots__ = ("id", "name", "arguments", "seq", "closed", "result_seq")

    def __init__(self, call_id: str, name: str, arguments: str, seq: int):
        self.id = call_id
        self.name = name
        self.arguments = arguments
        self.seq = seq
        self.closed = False
        self.result_seq: Optional[int] = None

    def arguments_complete(self) -> bool:
        if not self.arguments.strip():
            return True
        try:
            json.loads(self.arguments)
        except (ValueError, TypeError):
            return False
        return True

    def describe(self) -> str:
        return f"{self.name or '<unnamed>'}(id={self.id or '<none>'})"

    def __repr__(self) -> str:  # pragma: no cover - diagnostics only
        return f"ToolCall(seq={self.seq}, {self.describe()})"


class Trajectory:
    """Ordered tool calls plus how the payload evidenced their completion."""

    __slots__ = ("calls", "truncated", "evidence")

    def __init__(self, calls: List[ToolCall], truncated: bool, evidence: str):
        self.calls = calls
        self.truncated = truncated
        self.evidence = evidence

    @property
    def names(self) -> List[str]:
        return [call.name for call in self.calls]

    @property
    def unclosed(self) -> List[ToolCall]:
        return [call for call in self.calls if not call.closed]


class Outcome:
    """Result of one assertion row (detail feeds the failure/evidence note)."""

    __slots__ = ("kind", "passed", "detail")

    def __init__(self, kind: str, passed: bool, detail: Dict[str, Any]):
        self.kind = kind
        self.passed = passed
        self.detail = detail

    def __repr__(self) -> str:  # pragma: no cover - diagnostics only
        return f"Outcome(kind={self.kind}, passed={self.passed})"


# ------------------------------------------------------------------ parsing

def _units(payload: Any) -> List[Dict[str, Any]]:
    if isinstance(payload, dict):
        return [payload]
    if isinstance(payload, list):
        for item in payload:
            if not isinstance(item, dict):
                raise TrajectoryAssertionError(
                    "TRAJECTORY_PAYLOAD_UNREADABLE",
                    "the trajectory payload list carries a non-object entry "
                    f"({type(item).__name__}); expected message or stream-chunk objects")
        return [item for item in payload]
    raise TrajectoryAssertionError(
        "TRAJECTORY_PAYLOAD_UNREADABLE",
        "the trajectory payload must be a message list, a response object or a "
        f"stream-chunk list, got {type(payload).__name__}")


def _call_entries(container: Any) -> Iterable[Tuple[int, Dict[str, Any]]]:
    """Yield (index, fragment) for tool_calls entries, defaulting the index."""
    if not isinstance(container, list):
        raise TrajectoryAssertionError(
            "TRAJECTORY_PAYLOAD_UNREADABLE",
            f"tool_calls must be an array, got {type(container).__name__}")
    next_index = len(list(container))
    for position, entry in enumerate(container):
        if not isinstance(entry, dict):
            raise TrajectoryAssertionError(
                "TRAJECTORY_PAYLOAD_UNREADABLE",
                f"tool_calls entry #{position} is not an object "
                f"({type(entry).__name__})")
        raw_index = entry.get("index")
        index = position if raw_index is None else _as_index(raw_index, next_index)
        yield index, entry


def _as_index(raw: Any, fallback: int) -> int:
    try:
        return int(raw)
    except (TypeError, ValueError):
        return fallback


def _split_name_arguments(fragment: Dict[str, Any]) -> Tuple[str, str, str]:
    call_id = fragment.get("id")
    function = fragment.get("function")
    if function is None:
        function = {}
    if not isinstance(function, dict):
        raise TrajectoryAssertionError(
            "TRAJECTORY_PAYLOAD_UNREADABLE",
            f"tool_calls entry carries a non-object function field "
            f"({type(function).__name__})")
    name = function.get("name")
    arguments = function.get("arguments")
    return (str(call_id) if call_id is not None else "",
            str(name) if name is not None else "",
            str(arguments) if arguments is not None else "")


class _Assembler:
    """Keeps emission order, merged stream slots and result evidence."""

    def __init__(self) -> None:
        self.calls: List[ToolCall] = []
        self.slots: Dict[int, ToolCall] = {}
        self.results: Dict[str, int] = {}
        self.truncated = False
        self.result_seen = False

    def add_completed(self, entry: Dict[str, Any]) -> None:
        call_id, name, arguments = _split_name_arguments(entry)
        if not (call_id or name or arguments):
            return  # a bare keep-alive entry is not a call
        call = ToolCall(call_id, name, arguments, len(self.calls))
        self.calls.append(call)

    def add_fragment(self, index: int, entry: Dict[str, Any]) -> None:
        call_id, name, arguments = _split_name_arguments(entry)
        if not (call_id or name or arguments):
            return
        call = self.slots.get(index)
        if call is None:
            call = ToolCall(call_id, name, arguments, len(self.calls))
            self.calls.append(call)
            self.slots[index] = call
            return
        if call_id and call_id not in call.id:
            call.id += call_id
        if name and name not in call.name:
            call.name += name
        call.arguments += arguments

    def note_result(self, call_id: str) -> None:
        self.result_seen = True
        self.results[call_id] = len(self.calls)

    def close(self) -> Trajectory:
        for call in self.calls:
            if self.result_seen:
                if call.id and call.id in self.results:
                    call.closed = True
                    call.result_seq = self.results[call.id]
            else:
                call.closed = (not self.truncated) and call.arguments_complete()
        evidence = "results" if self.result_seen else "emission"
        return Trajectory(self.calls, self.truncated, evidence)


def parse_trajectory(payload: Any) -> Trajectory:
    """Read any accepted payload shape into an ordered trajectory."""
    builder = _Assembler()
    for unit in _units(payload):
        if unit.get("role") == "tool":
            call_id = unit.get("tool_call_id")
            if call_id is not None:
                builder.note_result(str(call_id))
            continue
        if unit.get("role") == "assistant" and "tool_calls" in unit:
            for _index, entry in _call_entries(unit.get("tool_calls")):
                builder.add_completed(entry)
            continue
        choices = unit.get("choices")
        if choices is None:
            continue  # usage/metadata objects carry no calls
        if not isinstance(choices, list):
            raise TrajectoryAssertionError(
                "TRAJECTORY_PAYLOAD_UNREADABLE",
                f"choices must be an array, got {type(choices).__name__}")
        for choice in choices:
            if not isinstance(choice, dict):
                raise TrajectoryAssertionError(
                    "TRAJECTORY_PAYLOAD_UNREADABLE",
                    f"choices entry is not an object ({type(choice).__name__})")
            reason = choice.get("finish_reason")
            if reason == "length":
                builder.truncated = True
            message = choice.get("message")
            if isinstance(message, dict) and "tool_calls" in message:
                for _index, entry in _call_entries(message.get("tool_calls")):
                    builder.add_completed(entry)
            delta = choice.get("delta")
            if isinstance(delta, dict) and "tool_calls" in delta:
                for index, entry in _call_entries(delta.get("tool_calls")):
                    builder.add_fragment(index, entry)
    return builder.close()


# ---------------------------------------------------------------- operators

def _operand_text(row: Dict[str, Any], *keys: str) -> str:
    for key in keys:
        value = row.get(key)
        if isinstance(value, str) and value.strip():
            return value.strip()
    raise TrajectoryAssertionError(
        "ASSERTION_OPERAND_MISSING",
        f"the {row.get('kind')} assertion needs one of these operands: "
        f"{', '.join(keys)}; the row carried none")


def _operand_list(row: Dict[str, Any]) -> List[str]:
    value = row.get("tools")
    if value is None:
        value = row.get("expect")
    if isinstance(value, str) and value.strip():
        return [part.strip() for part in value.split(",") if part.strip()]
    if isinstance(value, list) and value:
        items = [str(item).strip() for item in value if str(item).strip()]
        if items:
            return items
    raise TrajectoryAssertionError(
        "ASSERTION_OPERAND_MISSING",
        "the call_order assertion needs a non-empty tool sequence "
        '(example: {"kind":"call_order","tools":["search","quote"]})')


def _operand_bound(row: Dict[str, Any]) -> int:
    value = row.get("max")
    if value is None:
        value = row.get("expect")
    if value is None or isinstance(value, bool):
        raise TrajectoryAssertionError(
            "ASSERTION_OPERAND_MISSING",
            "the call_count_max assertion needs a numeric upper bound "
            '(example: {"kind":"call_count_max","max":5})')
    try:
        bound = int(value)
    except (TypeError, ValueError) as exc:
        raise TrajectoryAssertionError(
            "ASSERTION_OPERAND_INVALID",
            f"the call_count_max bound must be a whole number, got {value!r}") from exc
    if bound < 0:
        raise TrajectoryAssertionError(
            "ASSERTION_OPERAND_INVALID",
            f"the call_count_max bound must be >= 0, got {bound}")
    return bound


# ---------------------------------------------------------------- evaluators

def _judge_tool_called(row: Dict[str, Any], trajectory: Trajectory) -> Outcome:
    wanted = _operand_text(row, "tool", "name", "expect")
    hits = [call.id or f"#{call.seq}" for call in trajectory.calls
            if call.name == wanted]
    if not hits:
        raise TrajectoryAssertionError(
            "TOOL_NOT_CALLED",
            f"the application under test never called tool {wanted!r}; "
            f"observed calls: {_format_names(trajectory)}")
    return Outcome("tool_called", True, {"tool": wanted, "hits": hits})


def _judge_call_order(row: Dict[str, Any], trajectory: Trajectory) -> Outcome:
    expected = _operand_list(row)
    mode = str(row.get("mode") or "subsequence")
    if mode not in _ORDER_MODES:
        raise TrajectoryAssertionError(
            "ASSERTION_OPERAND_INVALID",
            f"call_order mode {mode!r} is unsupported (allowed: "
            f"{', '.join(_ORDER_MODES)})")
    observed = trajectory.names
    matched = _is_subsequence(expected, observed) if mode == "subsequence" \
        else observed == expected
    if not matched:
        raise TrajectoryAssertionError(
            "CALL_ORDER_MISMATCH",
            f"call order does not match (mode={mode}): expected "
            f"{expected}, observed {observed}")
    return Outcome("call_order", True,
                   {"mode": mode, "expected": expected, "observed": observed})


def _judge_call_count(row: Dict[str, Any], trajectory: Trajectory) -> Outcome:
    bound = _operand_bound(row)
    count = len(trajectory.calls)
    if count > bound:
        raise TrajectoryAssertionError(
            "CALL_COUNT_OVER_BOUND",
            f"the application made {count} tool calls, above the allowed {bound}; "
            f"observed calls: {_format_names(trajectory)}")
    return Outcome("call_count_max", True, {"count": count, "max": bound})


def _judge_terminal_closed(row: Dict[str, Any], trajectory: Trajectory) -> Outcome:
    dangling = trajectory.unclosed
    if dangling:
        detail = ", ".join(call.describe() for call in dangling)
        tail = (" (the response stream was cut before it finished)"
                if trajectory.truncated else "")
        raise TrajectoryAssertionError(
            "UNCLOSED_TOOL_CALL",
            f"the final state carries {len(dangling)} tool call(s) without a "
            f"result: {detail}{tail}")
    return Outcome("terminal_closed", True,
                   {"calls": len(trajectory.calls), "evidence": trajectory.evidence})


_JUDGES = {
    "tool_called": _judge_tool_called,
    "call_order": _judge_call_order,
    "call_count_max": _judge_call_count,
    "terminal_closed": _judge_terminal_closed,
}


def evaluate_trajectory_assertion(row: Dict[str, Any],
                                  trajectory: Trajectory) -> Outcome:
    """Judge one assertion row against a parsed trajectory."""
    if not isinstance(row, dict):
        raise TrajectoryAssertionError(
            "ASSERTION_ROW_UNREADABLE",
            f"a trajectory assertion row must be an object (kind plus its "
            f"operand), got {type(row).__name__}")
    kind = str(row.get("kind") or "")
    judge = _JUDGES.get(kind)
    if judge is None:
        raise TrajectoryAssertionError(
            "UNKNOWN_ASSERTION_KIND",
            f"trajectory assertion kind {kind!r} is not supported (allowed: "
            f"{', '.join(KINDS)})")
    return judge(row, trajectory)


def judge_trajectory_payload(row: Dict[str, Any],
                             payload: Any) -> Outcome:
    """Parse then judge — the one-call entry point used by the runner."""
    return evaluate_trajectory_assertion(row, parse_trajectory(payload))


def _is_subsequence(expected: List[str], observed: List[str]) -> bool:
    position = 0
    for name in observed:
        if position < len(expected) and name == expected[position]:
            position += 1
    return position == len(expected)


def _format_names(trajectory: Trajectory) -> str:
    if not trajectory.calls:
        return "none"
    return ", ".join(f"{index + 1}. {call.name or '<unnamed>'}"
                     for index, call in enumerate(trajectory.calls))
