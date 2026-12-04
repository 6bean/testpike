"""Agent tool-call trajectory assertions (subject under test = an AI application).

Contract under test (single source for the four trajectory assertion kinds of
the case assertion surface):
- Parsing accepts both OpenAI-compatible shapes the executor can receive:
  a completed message list / response object carrying ``tool_calls`` plus
  ``role="tool"`` results, and a streamed chunk list whose
  ``choices[].delta.tool_calls[]`` fragments are merged per ``index`` with
  concatenated argument pieces (same merge rule as the platform-side stream
  reader, so both faces agree on what one call is).
- Four assertion kinds, each verified in both directions (a matching
  trajectory must pass, a non-matching one must fail with a machine-readable
  reason code and an honest message naming the observed values):
  tool_called / call_order / call_count_max / terminal_closed.
- Nothing is silently skipped: an unknown kind, an unparsable payload or an
  empty trajectory against a positive assertion raises instead of passing.

Verification plane: pure unit face (the trajectory is data, no transport is
mocked here); the live transport and the platform case wiring are covered by
the L3 fixture stub and the E2E journey of later slices.
"""
from __future__ import annotations

import pytest

from driver.agent_trajectory import (
    KINDS,
    TrajectoryAssertionError,
    evaluate_trajectory_assertion,
    parse_trajectory,
)


# ---------------------------------------------------------------- payloads

def _completed_messages():
    """Form A: assistant tool_calls plus matching tool results."""
    return [
        {"role": "user", "content": "Hangzhou weather then book a meeting"},
        {"role": "assistant", "content": None, "tool_calls": [
            {"id": "call_1", "type": "function", "function": {
                "name": "get_weather", "arguments": '{"city":"Hangzhou"}'}},
        ]},
        {"role": "tool", "tool_call_id": "call_1",
         "content": '{"temp":18}'},
        {"role": "assistant", "content": None, "tool_calls": [
            {"id": "call_2", "type": "function", "function": {
                "name": "book_room", "arguments": '{"room":"A1"}'}},
            {"id": "call_3", "type": "function", "function": {
                "name": "send_mail", "arguments": '{"to":"bob"}'}},
        ]},
        {"role": "tool", "tool_call_id": "call_2", "content": "ok"},
        {"role": "tool", "tool_call_id": "call_3", "content": "ok"},
    ]


def _streamed_chunks():
    """Form B: delta fragments; arguments arrive in pieces across chunks."""
    return [
        {"choices": [{"delta": {"role": "assistant", "content": ""}}]},
        {"choices": [{"delta": {"tool_calls": [
            {"index": 0, "id": "call_a",
             "function": {"name": "search_docs", "arguments": ""}}]}}]},
        {"choices": [{"delta": {"tool_calls": [
            {"index": 0, "function": {"arguments": '{"query":"' }}]}}]},
        {"choices": [{"delta": {"tool_calls": [
            {"index": 0, "function": {"arguments": 'top sku"}'}}]}}]},
        {"choices": [{"delta": {"tool_calls": [
            {"index": 1, "id": "call_b",
             "function": {"name": "quote_price", "arguments": '{}'}}]}}]},
        {"choices": [{"delta": {}, "finish_reason": "tool_calls"}]},
    ]


def _result_object():
    """Form A variant: one response object instead of a message list."""
    return {"choices": [{"message": {"role": "assistant", "tool_calls": [
        {"id": "call_x", "function": {
            "name": "get_weather", "arguments": '{"city":"Shanghai"}'}}
    ]}}]}


# ---------------------------------------------------------------- parsing

def test_parse_completed_messages_keeps_call_order_and_results():
    trajectory = parse_trajectory(_completed_messages())
    assert [call.name for call in trajectory.calls] == [
        "get_weather", "book_room", "send_mail"]
    assert trajectory.calls[0].arguments == '{"city":"Hangzhou"}'
    assert trajectory.calls[0].id == "call_1"
    assert all(call.closed for call in trajectory.calls)
    assert trajectory.unclosed == []


def test_parse_streamed_fragments_merges_split_arguments_by_index():
    trajectory = parse_trajectory(_streamed_chunks())
    assert [call.name for call in trajectory.calls] == [
        "search_docs", "quote_price"]
    assert trajectory.calls[0].arguments == '{"query":"top sku"}'
    assert trajectory.calls[1].arguments == "{}"


def test_parse_response_object_with_message_tool_calls():
    trajectory = parse_trajectory(_result_object())
    assert len(trajectory.calls) == 1
    assert trajectory.calls[0].name == "get_weather"


def test_parse_truncated_stream_marks_last_call_incomplete():
    chunks = _streamed_chunks()[:4]  # cut before the second call, no result
    chunks[-1]["choices"][0]["finish_reason"] = "length"
    trajectory = parse_trajectory(chunks)
    assert trajectory.truncated is True
    assert [call.id for call in trajectory.unclosed] == ["call_a"]


def test_parse_rejects_payload_shape_it_cannot_read():
    with pytest.raises(TrajectoryAssertionError) as caught:
        parse_trajectory("not a payload")
    assert caught.value.code == "TRAJECTORY_PAYLOAD_UNREADABLE"


# ---------------------------------------------------------------- assertions

def test_tool_called_passes_when_the_tool_appears():
    trajectory = parse_trajectory(_completed_messages())
    outcome = evaluate_trajectory_assertion(
        {"kind": "tool_called", "tool": "book_room"}, trajectory)
    assert outcome.passed is True
    assert outcome.detail["hits"] == ["call_2"]


def test_tool_called_fails_and_names_expected_and_observed():
    trajectory = parse_trajectory(_completed_messages())
    with pytest.raises(TrajectoryAssertionError) as caught:
        evaluate_trajectory_assertion(
            {"kind": "tool_called", "tool": "refund_order"}, trajectory)
    assert caught.value.code == "TOOL_NOT_CALLED"
    assert "refund_order" in str(caught.value)
    assert "get_weather" in str(caught.value)


def test_call_order_matches_an_ordered_subsequence():
    trajectory = parse_trajectory(_completed_messages())
    outcome = evaluate_trajectory_assertion(
        {"kind": "call_order", "tools": ["get_weather", "send_mail"]},
        trajectory)
    assert outcome.passed is True


def test_call_order_fails_on_reordered_tools():
    trajectory = parse_trajectory(_completed_messages())
    with pytest.raises(TrajectoryAssertionError) as caught:
        evaluate_trajectory_assertion(
            {"kind": "call_order", "tools": ["send_mail", "get_weather"]},
            trajectory)
    assert caught.value.code == "CALL_ORDER_MISMATCH"


def test_call_order_exact_mode_rejects_extra_calls():
    trajectory = parse_trajectory(_completed_messages())
    with pytest.raises(TrajectoryAssertionError) as caught:
        evaluate_trajectory_assertion(
            {"kind": "call_order", "mode": "exact",
             "tools": ["get_weather", "book_room"]}, trajectory)
    assert caught.value.code == "CALL_ORDER_MISMATCH"
    loose = evaluate_trajectory_assertion(
        {"kind": "call_order", "mode": "exact",
         "tools": ["get_weather", "book_room", "send_mail"]}, trajectory)
    assert loose.passed is True


def test_call_count_max_passes_inside_bound():
    trajectory = parse_trajectory(_completed_messages())
    outcome = evaluate_trajectory_assertion(
        {"kind": "call_count_max", "max": 3}, trajectory)
    assert outcome.passed is True
    assert outcome.detail["count"] == 3


def test_call_count_max_fails_above_bound():
    trajectory = parse_trajectory(_completed_messages())
    with pytest.raises(TrajectoryAssertionError) as caught:
        evaluate_trajectory_assertion(
            {"kind": "call_count_max", "max": 2}, trajectory)
    assert caught.value.code == "CALL_COUNT_OVER_BOUND"
    assert "3" in str(caught.value)


def test_terminal_closed_passes_when_every_call_has_a_result():
    trajectory = parse_trajectory(_completed_messages())
    outcome = evaluate_trajectory_assertion(
        {"kind": "terminal_closed"}, trajectory)
    assert outcome.passed is True


def test_terminal_closed_fails_on_a_dangling_call():
    messages = _completed_messages()
    messages.pop()  # drop the result of the last call
    trajectory = parse_trajectory(messages)
    with pytest.raises(TrajectoryAssertionError) as caught:
        evaluate_trajectory_assertion({"kind": "terminal_closed"}, trajectory)
    assert caught.value.code == "UNCLOSED_TOOL_CALL"
    assert "send_mail" in str(caught.value)


def test_empty_trajectory_is_not_a_pass_for_positive_assertions():
    trajectory = parse_trajectory([{"role": "user", "content": "hi"}])
    assert trajectory.calls == []
    with pytest.raises(TrajectoryAssertionError) as caught:
        evaluate_trajectory_assertion(
            {"kind": "tool_called", "tool": "anything"}, trajectory)
    assert caught.value.code == "TOOL_NOT_CALLED"


def test_unknown_assertion_kind_is_rejected_with_the_allowed_set():
    trajectory = parse_trajectory(_completed_messages())
    with pytest.raises(TrajectoryAssertionError) as caught:
        evaluate_trajectory_assertion({"kind": "thought_chain"}, trajectory)
    assert caught.value.code == "UNKNOWN_ASSERTION_KIND"
    for kind in KINDS:
        assert kind in str(caught.value)


def test_missing_operand_is_rejected_instead_of_defaulting():
    trajectory = parse_trajectory(_completed_messages())
    with pytest.raises(TrajectoryAssertionError) as caught:
        evaluate_trajectory_assertion({"kind": "tool_called"}, trajectory)
    assert caught.value.code == "ASSERTION_OPERAND_MISSING"
    with pytest.raises(TrajectoryAssertionError) as second:
        evaluate_trajectory_assertion({"kind": "call_count_max"}, trajectory)
    assert second.value.code == "ASSERTION_OPERAND_MISSING"


def test_kind_registry_is_the_single_vocabulary():
    assert set(KINDS) == {"tool_called", "call_order", "call_count_max",
                          "terminal_closed"}
