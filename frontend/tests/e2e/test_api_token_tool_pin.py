"""Worst-scale tool pinning and the pinned-out refusal on both locale tracks.

Real browser + real admin->Feign->core->DB chain plus the real api-module MCP
door (strict-testing-standards; no mocks). The fixture registers 32 capability
pairs (tp_tool + tp_mcp_capability) under a run-unique prefix so the pin list
is graded at worst scale instead of an empty catalog; teardown deletes only
these prefixed rows (the shipped baseline is never swept).

Journey:
1. Dialog at 32 registered tools: search narrows to the fixture, select-all
   visible echoes the full count, clearing then ticking exactly two tools
   echoes two, and the list container stays height-capped (no unbounded
   growth, no phantom emptiness).
2. A token pinned to those two tools answers MCP tools/list with exactly
   those two names - the wire list equals the scope expansion intersected
   with the checked pin.
3. tools/call on a registered, scope-reachable but unchecked tool is refused
   naming the exact tool literal and the fix path, once on the Chinese
   default track and once on the en-US track (X-Locale header).
Cleanup revokes the fixture token (revoke is the business terminal state).
"""
import os
import uuid

import httpx
import pytest
from api_token_harness import TABLE
from api_token_harness import open_token_page as _open_token_page
from api_token_harness import token_row as _token_row
from conftest import (
    MOUNT_BUDGET_MS,
    assert_no_errors,
    click_after_mount,
    row_cmd,
    sql_query,
)
from playwright.sync_api import expect

MCP_ORIGIN = os.environ.get("TP_E2E_MCP_ORIGIN") or "http://localhost:8082"
MCP_HEADERS = {"Accept": "application/json, text/event-stream"}
INPUT_SCHEMA = ('{"type":"object","properties":{"projectId":{"type":"integer"},'
                '"query":{"type":"string"}},"required":["projectId"]}')


def _capability_keys(uid):
    return [f"pin{uid}.{group}.tool{i:02d}"
            for group in ("alpha", "beta") for i in range(16)]


@pytest.fixture()
def pin_catalog():
    """Register 32 unique tools through both halves of the catalog pair."""
    uid = uuid.uuid4().hex[:6]
    keys = _capability_keys(uid)
    for key in keys:
        sql_query(
            "INSERT INTO tp_tool (project_id, name, type, category, description,"
            " input_schema, exec_kind, exec_spec, status, current_version, version)"
            f" VALUES (NULL, '{key}', 2, 'mcp-capability',"
            " 'E2E pin-catalog fixture tool.',"
            f" '{INPUT_SCHEMA}'::jsonb, 1,"
            " jsonb_build_object('method', 'GET', 'url', '/internal/knowledge/search'),"
            " 3, 1, 0)")
        sql_query(
            "INSERT INTO tp_mcp_capability (capability_key, tool_id, scope, rbac_domain,"
            " confirm_mode, idempotent_required, page_anchor, title_zh, title_en,"
            " status, sort_no, expose_status)"
            f" VALUES ('{key}', (SELECT id FROM tp_tool WHERE project_id IS NULL"
            f" AND name = '{key}'), 'mcp.read', 'e2e-pin', 'none', false, '/api-tokens',"
            f" '勾选面夹具', 'Pin catalog fixture', 'active', 9000, 'exposed')")  # no-cjk-keep: bilingual fixture title (business data)
    yield uid, keys
    sql_query(f"DELETE FROM tp_mcp_capability WHERE capability_key LIKE 'pin{uid}.%'")
    sql_query(f"DELETE FROM tp_tool WHERE name LIKE 'pin{uid}.%'")


def _rpc(method, params, token, headers=None):
    merged = dict(MCP_HEADERS)
    merged["Authorization"] = f"Bearer {token}"
    merged.update(headers or {})
    r = httpx.post(f"{MCP_ORIGIN}/mcp",
                   json={"jsonrpc": "2.0", "id": 1, "method": method, "params": params},
                   headers=merged, timeout=20)
    assert r.status_code == 200, f"MCP transport status={r.status_code} body={r.text[:200]}"
    return r.json()


def _issue_pinned_token(page, uid, checked_keys):
    """Create one mcp.read token pinned to checked_keys through the real dialog."""
    name = f"e2e-pin-{uid}"
    click_after_mount(page.locator('[data-test="token-create-open"]'))
    dialog = page.locator('[data-test="token-create-dialog"]')
    expect(dialog).to_be_visible()
    dialog.locator('[data-test="token-create-name"]').fill(name)
    click_after_mount(dialog.locator('[data-test="token-create-scopes"]'))
    click_after_mount(page.locator('.tp-token-scope-popper .el-select-dropdown__item',
                                   has_text="mcp.read").first)
    click_after_mount(dialog.locator(".el-dialog__header"))
    # switch to the pinned track: second radio of the mode group
    click_after_mount(dialog.locator('[data-test="token-tools-mode"] .el-radio').nth(1))
    pin = dialog.locator('[data-test="token-tool-pin"]')
    expect(pin).to_be_visible()
    pin.locator('[data-test="token-tools-search"]').fill(f"pin{uid}")
    visible = pin.locator('[data-test^="token-tool-"]')
    expect(visible.first).to_be_visible()
    assert visible.count() >= 30, f"worst-scale fixture missing: {visible.count()} rows"
    pin_box = page.locator('.tool-pin__list').bounding_box()
    assert pin_box and pin_box["height"] < 600, (
        f"the 32-row list escaped its height cap: {pin_box}")
    click_after_mount(pin.locator('[data-test="token-tools-all-visible"]'))
    expect(dialog.locator('[data-test="token-tools-count"]')).to_contain_text("32")
    click_after_mount(pin.locator('[data-test="token-tools-clear"]'))
    expect(dialog.locator('[data-test="token-tools-count"]')).to_contain_text("0")
    for key in checked_keys:
        click_after_mount(page.locator(f'[data-test="token-tool-{key}"]'))
    expect(dialog.locator('[data-test="token-tools-count"]')).to_contain_text("2")
    with page.expect_response(
        lambda r: "/api/v1/api-tokens" in r.url and r.request.method == "POST"
        and r.status == 200
    ):
        click_after_mount(dialog.locator('[data-test="token-create-submit"]'))
    plain = page.locator('[data-test="token-plaintext-dialog"]')
    expect(plain).to_be_visible()
    token = plain.locator('[data-test="token-plaintext"]').inner_text().strip()
    assert token and len(token) >= 20, f"plaintext echo: {token[:8]}"
    click_after_mount(plain.locator('[data-test="token-plain-done"]'))
    expect(plain).to_be_hidden()
    return name, token


def test_pinned_token_tool_face_spectrum(logged_in, collectors, pin_catalog):
    """30+ registered tools at worst scale, tools/list equals the pin, and the
    pinned-out refusal names the tool literal and fix path in both locales."""
    page = logged_in
    uid, keys = pin_catalog
    pinned = [keys[3], keys[20]]
    unpinned = keys[7]
    created = None
    try:
        _open_token_page(page)
        created, token = _issue_pinned_token(page, uid, pinned)

        listed = _rpc("tools/list", {}, token)
        names = {tool["name"] for tool in listed["result"]["tools"]}
        assert names == set(pinned), (
            f"the wire list must equal the checked pin, got {sorted(names)[:8]}...")

        zh = _rpc("tools/call", {"name": unpinned, "arguments": {}}, token)
        zh_msg = (zh.get("error") or {}).get("message", "")
        assert unpinned in zh_msg, f"zh refusal must name the exact tool literal: {zh_msg}"
        assert "工具白名单" in zh_msg and "API 令牌" in zh_msg, f"zh track copy: {zh_msg}"  # no-cjk-keep: zh refusal contract anchor

        en = _rpc("tools/call", {"name": unpinned, "arguments": {}}, token,
                  headers={"X-Locale": "en-US"})
        en_msg = (en.get("error") or {}).get("message", "")
        assert unpinned in en_msg, f"en refusal must name the exact tool literal: {en_msg}"
        assert "tool allowlist" in en_msg and "API Token page" in en_msg, \
            f"en track copy: {en_msg}"

        assert_no_errors(collectors, "T979 tool pin spectrum")
    finally:
        if created:
            try:
                _open_token_page(page)
                row_cmd(page, _token_row(page, created), "revoke")
            except Exception:  # noqa: BLE001 - UI revoke best-effort; DB fallback below
                sql_query("DELETE FROM tp_api_token WHERE name = "
                          f"'{created}' AND created_at > now() - interval '10 minutes'")


def test_pin_dialog_english_locale_frame(logged_in, collectors, pin_catalog):
    """The pinned-mode copy rides the en-US locale track (bilingual frame)."""
    page = logged_in
    _uid, _keys = pin_catalog
    _open_token_page(page)
    page.evaluate("() => localStorage.setItem('tp-locale', 'en-US')")
    page.reload(wait_until="domcontentloaded")
    expect(page.locator(TABLE)).to_be_visible(timeout=MOUNT_BUDGET_MS)
    click_after_mount(page.locator('[data-test="token-create-open"]'))
    dialog = page.locator('[data-test="token-create-dialog"]')
    expect(dialog).to_be_visible()
    click_after_mount(dialog.locator('[data-test="token-tools-mode"] .el-radio').nth(1))
    pin = dialog.locator('[data-test="token-tool-pin"]')
    expect(pin).to_be_visible()
    expect(pin.locator('[data-test="token-tools-all-visible"]')).to_contain_text(
        "Select all visible")
    expect(pin.locator('[data-test="token-tools-clear"]')).to_contain_text("Clear all")
    click_after_mount(pin.locator('[data-test="token-tools-search"]').first)
    pin.locator('[data-test="token-tools-search"]').fill("pin")
    expect(dialog.locator('[data-test="token-tools-count"]')).to_contain_text("0")
    assert_no_errors(collectors, "T979 pin dialog en frame")
    click_after_mount(dialog.locator(".el-dialog__header"))
    page.evaluate("() => localStorage.setItem('tp-locale', 'zh-CN')")
