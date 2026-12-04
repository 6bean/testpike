"""Wiring tests: trajectory assertion rows routed to the trajectory kernel.

The wiring stage of the agent trajectory assertion family: the HTTP runner judges
tool_called / call_order / call_count_max / terminal_closed rows through
``driver.agent_trajectory`` (the single parsing/judging source) instead of
refusing the row as an unsupported type. Two failure families are kept
apart on purpose:

- a violated assertion fails the row honestly (passed=False, the kernel
  message becomes the evidence note) so the run detail explains itself;
- an unusable row shape or operand (missing tool name, negative bound,
  unsupported mode) raises, because that is a case-authoring defect and
  must never be recorded as a failed assertion.
"""
from __future__ import annotations

import httpx
import pytest

from api_runner import _judge_rows
from driver.env_resolver import VarStore
from driver.http_gate import HttpExecError


def _detail(rows: list, body) -> list:
    resp = httpx.Response(200, json=body,
                          request=httpx.Request("POST", "http://tp.test/v1/chat"))
    return _judge_rows(rows, resp.status_code, 12, resp, resp.text, VarStore(),
                       str(resp.request.url))


COMPLETED_BODY = {
    "choices": [{
        "message": {
            "role": "assistant",
            "tool_calls": [
                {"id": "c1", "function": {"name": "search_orders", "arguments": "{}"}},
                {"id": "c2", "function": {"name": "quote_price", "arguments": "{}"}},
            ],
        },
        "finish_reason": "tool_calls",
    }],
}

CLOSED_BODY = {
    "messages": [
        {"role": "assistant", "tool_calls": [
            {"id": "c1", "function": {"name": "search_orders", "arguments": "{}"}}]},
        {"role": "tool", "tool_call_id": "c1", "content": "ok"},
    ],
}

TRUNCATED_BODY = {
    "choices": [{
        "message": {"role": "assistant", "tool_calls": [
            {"id": "t1", "function": {"name": "write_file",
                                      "arguments": "{\"path\": \"a.py\""}}]},
        "finish_reason": "length",
    }],
}


def _stream_chunk(deltas: list, finish=None):
    """One SSE-style chunk: {"choices": [{"delta": {...}, "finish_reason": ...}]}."""
    delta = {"tool_calls": deltas}
    choice = {"delta": delta}
    if finish is not None:
        choice["finish_reason"] = finish
    return {"choices": [choice]}


STREAM_CHUNKS = [
    _stream_chunk([{"index": 0, "id": "s1",
                    "function": {"name": "lookup", "arguments": '{"q'}}]),
    _stream_chunk([{"index": 0,
                    "function": {"arguments": '"x"}'}}], finish="tool_calls"),
]


def test_tool_called_row_passes_and_keeps_evidence():
    rows = _detail([{"type": "tool_called", "expect": "search_orders"}], COMPLETED_BODY)
    assert rows[0]["passed"] is True
    assert rows[0]["type"] == "tool_called"
    assert "search_orders" in str(rows[0]["actual"])


def test_tool_called_row_fails_honestly_with_code():
    rows = _detail([{"type": "tool_called", "expect": "send_email"}], COMPLETED_BODY)
    assert rows[0]["passed"] is False
    assert "TOOL_NOT_CALLED" in str(rows[0]["actual"])
    # observed tools are named so the failure row explains itself
    assert "search_orders" in str(rows[0]["actual"])


def test_call_order_subsequence_and_exact_modes():
    ok = _detail([{"type": "call_order",
                   "expect": ["search_orders", "quote_price"]}], COMPLETED_BODY)
    assert ok[0]["passed"] is True
    bad = _detail([{"type": "call_order", "mode": "exact",
                    "expect": ["quote_price", "search_orders"]}], COMPLETED_BODY)
    assert bad[0]["passed"] is False
    assert "CALL_ORDER_MISMATCH" in str(bad[0]["actual"])


def test_call_count_max_boundary():
    inside = _detail([{"type": "call_count_max", "expect": 2}], COMPLETED_BODY)
    assert inside[0]["passed"] is True
    over = _detail([{"type": "call_count_max", "expect": 1}], COMPLETED_BODY)
    assert over[0]["passed"] is False
    assert "CALL_COUNT_OVER_BOUND" in str(over[0]["actual"])


def test_terminal_closed_judges_result_evidence():
    closed = _detail([{"type": "terminal_closed"}], CLOSED_BODY)
    assert closed[0]["passed"] is True
    dangling = _detail([{"type": "terminal_closed"}], TRUNCATED_BODY)
    assert dangling[0]["passed"] is False
    assert "UNCLOSED_TOOL_CALL" in str(dangling[0]["actual"])


def test_streamed_fragment_payload_is_merged_before_judging():
    rows = _detail([{"type": "tool_called", "expect": "lookup"},
                    {"type": "call_count_max", "expect": 1}], STREAM_CHUNKS)
    assert rows[0]["passed"] is True
    assert rows[1]["passed"] is True


def test_operand_defect_raises_instead_of_failing_the_row():
    with pytest.raises(HttpExecError):
        _detail([{"type": "tool_called"}], COMPLETED_BODY)
    with pytest.raises(HttpExecError):
        _detail([{"type": "call_count_max", "expect": -3}], COMPLETED_BODY)
    with pytest.raises(HttpExecError):
        _detail([{"type": "call_order", "mode": "loose",
                  "expect": ["a"]}], COMPLETED_BODY)


def test_legacy_unknown_type_still_refused():
    with pytest.raises(HttpExecError):
        _detail([{"type": "sql", "expect": "1=1"}], COMPLETED_BODY)
