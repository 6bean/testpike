"""Offline re-judge entry contract.

The API testing workbench lets a user edit assertion rows and re-judge them
against the response snapshot of the previous run without sending the request
again. The verdict rules must stay in the executor (single source): the
judge-only entry rebuilds the response from the stored snapshot and calls the
same row judge the online run uses, so a snapshot judged online and re-judged
offline yields the same per-row verdicts.
"""
import json
import os
import sys
import tempfile

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

import httpx  # noqa: E402

import api_runner  # noqa: E402


SNAPSHOT_BODY = json.dumps({"code": "0", "data": {"items": [1, 2, 3]}})


def _spec(assertions):
    return {
        "status": 200,
        "headers": {"content-type": "application/json", "set-cookie": "sid=***masked***"},
        "body": SNAPSHOT_BODY,
        "durationMs": 128,
        "url": "https://dev.example.com/pr/api/v1/items",
        "assertions": assertions,
    }


def test_judge_only_matches_online_rows():
    rows = [
        {"type": "status", "op": "eq", "expect": 200},
        {"type": "body", "path": "$.code", "op": "exact", "expect": "0"},
        {"type": "body", "path": "$.data.items[1]", "op": "exact", "expect": 2},
        {"type": "duration", "op": "range", "expect": [0, 500]},
    ]
    online = api_runner._judge_rows(
        [dict(row) for row in rows], 200, 128,
        httpx.Response(200, headers={"content-type": "application/json"},
                       content=SNAPSHOT_BODY.encode("utf-8")),
        SNAPSHOT_BODY, api_runner.VarStore({}), "https://dev.example.com/x")
    offline = api_runner.judge_snapshot(_spec(rows))

    assert [r["passed"] for r in offline["rows"]] == [r["passed"] for r in online]
    assert [r.get("actual") for r in offline["rows"]] == [r.get("actual") for r in online]
    assert offline["passed"] is True


def test_judge_only_reports_failing_row():
    verdict = api_runner.judge_snapshot(_spec([
        {"type": "body", "path": "$.code", "op": "exact", "expect": "9"},
    ]))
    assert verdict["passed"] is False
    assert verdict["rows"][0]["passed"] is False
    assert verdict["rows"][0]["actual"] == "0"
    assert verdict["failMessage"]


def test_judge_only_rejects_missing_snapshot_body():
    spec = _spec([{"type": "status", "op": "eq", "expect": 200}])
    spec["body"] = ""
    try:
        verdict = api_runner.judge_snapshot(spec)
    except api_runner.HttpExecError:
        return
    assert verdict["rows"][0]["passed"] is True


def test_cli_writes_outcome_file():
    task = {"judgeOnly": _spec([{"type": "status", "op": "eq", "expect": 200}])}
    with tempfile.TemporaryDirectory() as work:
        task_f = os.path.join(work, "task.json")
        out_f = os.path.join(work, "outcome.json")
        with open(task_f, "w", encoding="utf-8") as f:
            json.dump(task, f)
        assert api_runner.main(["api_runner.py", task_f, out_f]) == 0
        with open(out_f, encoding="utf-8") as f:
            outcome = json.load(f)
    # The dispatcher reads the standard run-result keys: a judge-only hop must
    # land as an ordinary pass/fail with its rows in the step snapshot.
    assert outcome["result"] == "pass"
    rows = outcome["protocol_snapshots"][0]["assertions"]
    assert rows[0]["passed"] is True
    assert outcome["protocol_snapshots"][0]["kind"] == "api-judge-offline"


def test_cli_reads_judge_spec_from_envelope():
    spec = _spec([{"type": "status", "op": "eq", "expect": 500}])
    # Real snapshots store masked header values with the capitalised marker.
    spec["headers"]["set-cookie"] = "sid=***MASKED***"
    envelope = {"runId": 9001, "judgeOnly": spec}
    task = {"taskType": 4, "actionJson": json.dumps(envelope)}
    with tempfile.TemporaryDirectory() as work:
        task_f = os.path.join(work, "task.json")
        out_f = os.path.join(work, "outcome.json")
        with open(task_f, "w", encoding="utf-8") as f:
            json.dump(task, f)
        assert api_runner.main(["api_runner.py", task_f, out_f]) == 0
        with open(out_f, encoding="utf-8") as f:
            outcome = json.load(f)
    assert outcome["result"] == "fail"
    assert outcome["error_type"] == 1
    assert outcome["protocol_snapshots"][0]["assertions"][0]["actual"] == 200
    assert outcome["protocol_snapshots"][0]["maskedHeaders"] == ["set-cookie"]


def test_judge_only_tolerates_recorded_content_encoding():
    """A recorded wire encoding header must not break the rebuilt response.

    The snapshot keeps the already-decoded body text, so replaying a
    content-encoding header onto the synthesized response makes the HTTP client
    try to decompress plain text and the whole offline judge fails.
    """
    spec = _spec([{"type": "status", "op": "eq", "expect": 200}])
    spec["headers"] = {"content-type": "application/json", "content-encoding": "gzip"}
    verdict = api_runner.judge_snapshot(spec)
    assert verdict["passed"] is True, verdict


def test_judge_only_rows_keep_the_declared_path():
    """Verdict rows must carry the declared JSONPath so a re-judge round-trip works.

    The editor is prefilled from the recorded rows; dropping the path makes the
    next re-judge submit a body row with no path, which the restricted JsonPath
    guard then rejects.
    """
    verdict = api_runner.judge_snapshot(_spec([
        {"type": "body", "path": "$.code", "op": "exact", "expect": "0"},
    ]))
    assert verdict["rows"][0]["path"] == "$.code", verdict["rows"][0]
