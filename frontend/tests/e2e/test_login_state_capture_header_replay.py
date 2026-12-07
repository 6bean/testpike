from __future__ import annotations

import json
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

from conftest import (
    MOUNT_BUDGET_MS,
    assert_no_errors,
    open_journey_leaf,
    pick_enum_option,
    pick_project_in_header,
    purge_project,
    seed_project,
    sql_query,
)
from playwright.sync_api import expect, Page

from test_immediate_test_tails import (
    _ledger_row,
    _open_exchange_detail,
    _wait_tail_settled,
    expect_success_toast,
)

CRED_KEY_LABEL = "引用键"
SECRET_LABEL = "凭据值"


class _EchoState:
    """Records every header set that reaches the local echo target."""

    def __init__(self) -> None:
        self.seen: list[dict[str, str]] = []
        self.lock = threading.Lock()

    def record(self, headers) -> None:
        lowered = {name.lower(): value for name, value in headers.items()}
        with self.lock:
            self.seen.append(lowered)

    def last(self) -> dict[str, str] | None:
        with self.lock:
            return self.seen[-1] if self.seen else None


def _start_echo(state: _EchoState):
    class Handler(BaseHTTPRequestHandler):
        protocol_version = "HTTP/1.1"

        def do_GET(self):  # noqa: N802 - http.server contract
            state.record(dict(self.headers.items()))
            body = json.dumps({"code": "0", "ok": True}).encode()
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)

        def log_message(self, format, *args):  # keep pytest output clean
            pass

    server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    return server, server.server_address[1]


def _dialog_value_field(page: Page, label_text: str):
    return (page.locator('[data-test="login-state-create-dialog"] .el-form-item')
            .filter(has_text=label_text)
            .locator("input, textarea")
            .first)


def test_capture_entry_replays_its_header_set_verbatim(logged_in, api_client, collectors, uniq):
    """One capture entry (cookie pairs + one credential header) replays as the
    same header set: the echo target must receive exactly Cookie + Authorization,
    the trail must show the same two names with masked values, and no plaintext
    may reach the process-event stream."""
    page: Page = logged_in
    project_name = f"采集头回放谱{uniq}"
    pid = seed_project(api_client, uniq, "LSCH", display_name=project_name)

    echo = _EchoState()
    server, port = _start_echo(echo)
    target = f"http://127.0.0.1:{port}"
    state_name = f"capture-headers-{uniq}"
    cred_key = f"capture_headers_{uniq}"
    # Distinctive tails sit past the eight-character mask prefix, so a masked
    # head form can never satisfy (or falsely trip) the plaintext-absence claim.
    sid_value = f"sid-{uniq}-COOKIEPLAIN-4d"
    csrf_value = f"csrf-{uniq}-CSRFPLAIN-6b"
    bearer_value = f"Bearer atok-{uniq}-AUTHPLAIN-8e"
    entries = [
        {"kind": "cookie", "name": "SESSIONID", "value": sid_value},
        {"kind": "cookie", "name": "csrftoken", "value": csrf_value},
        {"kind": "header", "name": "Authorization", "value": bearer_value},
    ]

    try:
        open_journey_leaf(page, "menu-login-states", "dataAssets")
        pick_project_in_header(page, project_name)

        # Register the captured entry array exactly as the capture commit would
        # store it: kind cookie_set, vault value = entry array.
        page.locator('[data-test="login-state-create-btn"]').click()
        expect(page.locator('[data-test="login-state-create-dialog"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
        page.fill('[data-test="login-state-create-name"]', state_name)
        pick_enum_option(page, "login-state-create-kind", "cookie_set")
        _dialog_value_field(page, CRED_KEY_LABEL).fill(cred_key)
        _dialog_value_field(page, SECRET_LABEL).fill(json.dumps(entries, ensure_ascii=False))
        page.locator('[data-test="login-state-create-submit"]').click()
        expect_success_toast(page, "已登记")

        # The probe derives its fallback target from the recorded origin scope.
        sql_query("UPDATE tp_login_state SET scope_origins = CAST('[\"" + target + "\"]' AS jsonb)"
                  " WHERE state_name = '" + state_name + "'")

        row = _ledger_row(page, state_name)
        row.locator('[data-test="login-state-probe-btn"]').click()
        expect(page.locator('[data-test="login-state-probe-dialog"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
        page.locator('[data-test="login-state-probe-run"]').click()

        tail = _wait_tail_settled(page)
        trail = tail.inner_text()

        deadline = time.time() + 10
        while time.time() < deadline and echo.last() is None:
            page.wait_for_timeout(200)
        received = echo.last()
        assert received is not None, "探测请求没有到达回声服务"

        # Replay side equals the capture side: one Cookie line carrying both
        # captured pairs, one Authorization header with the captured value.
        assert received.get("authorization") == bearer_value, \
            f"回放头集合与采集头集合不一致：authorization={received.get('authorization')!r}"
        cookie_line = received.get("cookie") or ""
        assert f"SESSIONID={sid_value}" in cookie_line, f"回放 Cookie 缺采集对：{cookie_line!r}"
        assert f"csrftoken={csrf_value}" in cookie_line, f"回放 Cookie 缺采集对：{cookie_line!r}"

        # Trail side: the same two names, masked, and the header count matches.
        assert "请求头（共 2 项）" in trail or "请求头（共 2 项）" in tail.inner_text()
        req_cursor = _open_exchange_detail(page, needle="请求头（")
        req_text = page.locator(f'[data-test="trail-detail-{req_cursor}"]').inner_text()
        assert "authorization" in req_text, "递交的凭据头必须在尾流呈现"
        assert "cookie" in req_text, "递交的 Cookie 行必须在尾流呈现"
        assert "sessionid" in req_text.lower(), "Cookie 名必须可读（值才打码）"
        assert "（总长度 " in req_text, "凭据头值必须以长度掩码形式打码"

        for plaintext in (sid_value, csrf_value, bearer_value):
            assert plaintext not in req_text, f"展开帧严禁出现明文：{plaintext}"
            assert plaintext not in trail, f"过程流严禁出现明文：{plaintext}"

        # Negative spectrum across the persisted event stream: no plaintext row.
        for plaintext in (sid_value, csrf_value, bearer_value):
            leaked = sql_query(
                "SELECT count(*) FROM tp_ai_task_event WHERE job_kind = 'login-state-probe'"
                " AND (detail LIKE '%" + plaintext + "%' OR summary LIKE '%" + plaintext + "%')")
            assert leaked == "0", f"事件流出现明文（{plaintext}）：{leaked} 行"

        stamped = sql_query("SELECT count(*) FROM tp_login_state WHERE state_name = '"
                            + state_name + "' AND last_verified_at IS NOT NULL")
        assert stamped == "1", "有效判定必须盖验证时刻"

        assert_no_errors(collectors, "capture header replay")
        page.locator('[data-test="login-state-probe-close"]').click()
    finally:
        server.shutdown()
        server.server_close()
        purge_project(api_client, pid)
