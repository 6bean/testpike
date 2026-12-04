"""Data-pool interpolation for API runs ({{DATA:key}}) across both transports.

The dispatch point ships decrypted pool values under the dataVars key; the
executor must substitute them before sending, for the HTTP leg and the
WebSocket leg alike (one resolution point ahead of the protocol branch). A
reference whose key is absent fails closed by name instead of leaking the
literal to the target.
"""
from __future__ import annotations

import json
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import pytest

from api_runner import run_api_task

_SEEN: list = []


class _EchoHandler(BaseHTTPRequestHandler):
    def do_POST(self):  # noqa: N802 - stdlib protocol name
        length = int(self.headers.get("content-length") or 0)
        raw = self.rfile.read(length).decode("utf-8") if length else ""
        _SEEN.append({"path": self.path, "body": raw})
        payload = json.dumps({"echo": json.loads(raw) if raw else {}}).encode()
        self.send_response(200)
        self.send_header("content-type", "application/json")
        self.send_header("content-length", str(len(payload)))
        self.end_headers()
        self.wfile.write(payload)

    def log_message(self, format, *args):  # noqa: A002 - stdlib protocol signature
        return


@pytest.fixture()
def echo_server():
    _SEEN.clear()
    server = ThreadingHTTPServer(("127.0.0.1", 0), _EchoHandler)
    thread = threading.Thread(target=server.serve_forever, daemon=True)
    thread.start()
    try:
        yield f"http://127.0.0.1:{server.server_port}"
    finally:
        server.shutdown()
        server.server_close()


def _envelope(base: str, body: dict, data_vars: dict | None = None) -> str:
    envelope = {
        "kind": "api-test-run", "runId": 9101, "method": "POST",
        "urlPath": "/echo", "headers": {}, "envBaseUrl": base,
        "execPolicy": {"allowHosts": "127.0.0.1", "denyHosts": ""},
        "assertions": [{"type": "status", "expect": 200}],
        "body": body, "timeoutMs": 10000,
    }
    if data_vars is not None:
        envelope["dataVars"] = data_vars
    return json.dumps(envelope, ensure_ascii=False)


def test_data_placeholder_is_substituted_before_sending(echo_server):
    outcome = run_api_task(_envelope(echo_server,
                                     {"acct": "{{DATA:ACCOUNT}}"},
                                     {"ACCOUNT": "qa_pool_42"}))
    assert outcome.result == "pass", outcome.error_detail
    assert len(_SEEN) == 1
    assert json.loads(_SEEN[0]["body"]) == {"acct": "qa_pool_42"}


def test_env_and_data_placeholders_compose(echo_server):
    envelope = json.loads(_envelope(echo_server,
                                    {"acct": "{{DATA:ACCOUNT}}",
                                     "env": "{{ENV:HOST}}"},
                                    {"ACCOUNT": "qa_01"}))
    envelope["envVars"] = {"HOST": "platform-dev"}
    outcome = run_api_task(json.dumps(envelope, ensure_ascii=False))
    assert outcome.result == "pass", outcome.error_detail
    assert json.loads(_SEEN[0]["body"]) == {"acct": "qa_01",
                                            "env": "platform-dev"}


def test_missing_data_key_fails_closed_without_sending(echo_server):
    outcome = run_api_task(_envelope(echo_server,
                                     {"acct": "{{DATA:NO_SUCH_KEY}}"},
                                     {"ACCOUNT": "qa_01"}))
    assert outcome.result == "fail"
    assert outcome.error_type == 3
    assert "NO_SUCH_KEY" in outcome.error_detail
    assert _SEEN == []


def test_legacy_envelope_without_data_vars_is_unchanged(echo_server):
    outcome = run_api_task(_envelope(echo_server, {"acct": "plain"}))
    assert outcome.result == "pass", outcome.error_detail
    assert json.loads(_SEEN[0]["body"]) == {"acct": "plain"}


def test_data_placeholder_is_substituted_on_the_websocket_leg():
    from websockets.sync.server import serve

    received: list = []

    def handler(ws):
        try:
            message = ws.recv()
            received.append(message)
            ws.send(message)
        finally:
            ws.close()

    server = serve(handler, "127.0.0.1", 0)
    port = server.socket.getsockname()[1]
    thread = threading.Thread(target=server.serve_forever, daemon=True)
    thread.start()
    try:
        envelope = {
            "kind": "api-test-run", "runId": 9102, "method": "GET",
            "protocol": "ws", "urlPath": "/stream",
            "envBaseUrl": f"http://127.0.0.1:{port}",
            "execPolicy": {"allowHosts": "127.0.0.1", "denyHosts": ""},
            "assertions": [], "body": "{\"acct\":\"{{DATA:ACCOUNT}}\"}",
            "dataVars": {"ACCOUNT": "qa_ws_7"}, "timeoutMs": 10000,
        }
        outcome = run_api_task(json.dumps(envelope, ensure_ascii=False))
        assert outcome.result == "pass", outcome.error_detail
        assert received == ["{\"acct\":\"qa_ws_7\"}"]
    finally:
        server.shutdown()
        server.socket.close()
