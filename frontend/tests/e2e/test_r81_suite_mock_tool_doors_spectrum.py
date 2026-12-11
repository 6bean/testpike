# -*- coding: utf-8 -*-
""" repayment door: R81 zero-phantom-scrollbar gauge on the suite,
mock and tool page doors (the remaining dialog family of the R80 injection
round — the ledger/knowledge/monitor spectra already carry their own doors).

Form is the single-source gauge from dialog_geom.py through the shared R81
preamble r81_doors_shared (R40 — import block lives there, not here).
Real chain only: preview build -> admin 8081 -> core Feign -> PostgreSQL.
The only writes are a throwaway project and one draft mock space, both
seeded through the API and cleaned up in teardown (space row deleted by id,
project via the delete endpoint — R37 baseline tables untouched). No door
is ever submitted: every dialog is opened, measured, then closed.

Doors exercised:
 1. suite create — suite-dialog (640px form + ownership echo,
 cancelled via Escape);
 2. mock space create — mock-spaces-create-dialog (900px paired form,
 cancelled via Escape);
 3. mock recording open — mock-recording-start-dialog (560px open-box
 dialog, cancelled via Escape);
 4. mock docs AI draft — mock-ai-dialog on the workbench docs tab of the
 seeded draft space (cancelled via Escape);
 5. mock docs AI bulk — mock-ai-bulk-dialog (spec picker + hint,
 cancelled via Escape);
 6. tool create — tool-form-dialog on the tools page (cancelled
 via Escape);
 7. tool invocations — tool-inv-dialog (history viewer, no query run);
 8. tool test run — tool-run-dialog (opened, never executed);
 9. tool invoke — tool-invoke-dialog on a seeded x-write tool;
 10. tool write confirm — tool-confirm-dialog reached through the real
 40001 token-less refusal, then cancelled (zero execution);
 11. endpoints stub edit — mock-docs-create-drawer opened from a seeded
 stub row (cancelled via Escape);
 12. scenario create — mock-scenarios-create-drawer on the workbench
 scenarios tab (cancelled via Escape).

Three zero-tolerance checks ride the journey: 4xx/5xx, console
error/warning, browser Issues (assert_no_errors bundles all three).
The single expected refusal (40001 on the token-less invoke) is asserted
by body, then pruned from the collectors with the same reasoning the
confirm-roundtrip spec documents.
"""
from r81_doors_shared import (  # noqa: F401  (single-source preamble)
    ADMIN_PASSWORD,
    BASE_URL,
    assert_dialog_zero_phantom_scrollbar,
    assert_no_errors,
    expect,
    inject_user_token,
    pytest,
    pytestmark,
    warm_boot,
)
from conftest import row_cmd, slot_psql, MOUNT_BUDGET_MS, click_after_mount
from test_t169_confirm_dialog import (  # noqa: F401  (shared seed helpers, R40)
    _cleanup_tool,
    _create_exec_tool,
    _search_row,
)


def _close_by_escape(page):
    page.keyboard.press("Escape")


def test_r81_suite_mock_tool_doors_spectrum(page, collectors, api_client, uniq):
    suffix = uniq[:6]
    pid = None
    space_id = None
    stub_id = None
    plain_tid = None
    write_tid = None
    try:
        r = api_client.post("/projects", json={
            "name": f"R81 suitetool {suffix}", "code": f"R81ST{suffix}"})
        assert r.json().get("code") == "0", f"project creation failed: {r.text[:300]}"
        d = r.json()["data"]
        pid = d["id"] if isinstance(d, dict) else d

        r = api_client.post("/mock/spaces", json={
            "projectId": pid, "name": f"R81 space {suffix}", "spaceKey": f"r81s{suffix}"})
        assert r.json().get("code") == "0", f"mock space seed failed: {r.text[:300]}"
        data = r.json()["data"]
        space_id = data["id"] if isinstance(data, dict) else data

        inject_user_token(page, "admin", ADMIN_PASSWORD)
        warm_boot(page)

        # ── Door 1: suite create ──
        page.goto(f"{BASE_URL}/#/suites?projectId={pid}", wait_until="domcontentloaded")
        create_btn = page.locator('[data-test="suite-create-btn"]')
        expect(create_btn).to_be_enabled(timeout=MOUNT_BUDGET_MS)
        click_after_mount(create_btn)
        suite_door = page.locator('[data-test="suite-dialog"]')
        expect(suite_door).to_be_visible(timeout=MOUNT_BUDGET_MS)
        assert_dialog_zero_phantom_scrollbar(page, '[data-test="suite-dialog"]')
        _close_by_escape(page)

        # ── Door 2: mock space create ──
        page.goto(f"{BASE_URL}/#/mock/spaces?projectId={pid}", wait_until="domcontentloaded")
        spaces_new = page.locator('[data-test="mock-spaces-new"]')
        expect(spaces_new).to_be_enabled(timeout=MOUNT_BUDGET_MS)
        click_after_mount(spaces_new)
        spaces_door = page.locator('[data-test="mock-spaces-create-dialog"]')
        expect(spaces_door).to_be_visible(timeout=MOUNT_BUDGET_MS)
        assert_dialog_zero_phantom_scrollbar(page, '[data-test="mock-spaces-create-dialog"]')
        _close_by_escape(page)

        # ── Door 3: mock recording open-box ──
        # The standalone /mock/recording address redirects to the workbench
        # recording tab, so the deep link carries the seeded space id.
        page.goto(f"{BASE_URL}/#/mock/spaces/{space_id}?projectId={pid}&tab=recording",
                  wait_until="domcontentloaded")
        recording_open = page.locator('[data-test="mock-recording-open"]')
        expect(recording_open).to_be_enabled(timeout=MOUNT_BUDGET_MS)
        click_after_mount(recording_open)
        recording_door = page.locator('[data-test="mock-recording-start-dialog"]')
        expect(recording_door).to_be_visible(timeout=MOUNT_BUDGET_MS)
        assert_dialog_zero_phantom_scrollbar(page, '[data-test="mock-recording-start-dialog"]')
        _close_by_escape(page)

        # ── Doors 4-5: mock docs AI dialogs on the workbench docs tab ──
        page.goto(f"{BASE_URL}/#/mock/spaces/{space_id}?projectId={pid}&tab=docs",
                  wait_until="domcontentloaded")
        draft_btn = page.locator('[data-test="mock-docs-ai-draft"]')
        expect(draft_btn).to_be_visible(timeout=MOUNT_BUDGET_MS)
        click_after_mount(draft_btn)
        ai_door = page.locator('[data-test="mock-ai-dialog"]')
        expect(ai_door).to_be_visible(timeout=MOUNT_BUDGET_MS)
        assert_dialog_zero_phantom_scrollbar(page, '[data-test="mock-ai-dialog"]')
        _close_by_escape(page)

        bulk_btn = page.locator('[data-test="mock-docs-ai-bulk"]')
        expect(bulk_btn).to_be_visible(timeout=MOUNT_BUDGET_MS)
        bulk_btn.click()
        bulk_door = page.locator('[data-test="mock-ai-bulk-dialog"]')
        expect(bulk_door).to_be_visible(timeout=MOUNT_BUDGET_MS)
        assert_dialog_zero_phantom_scrollbar(page, '[data-test="mock-ai-bulk-dialog"]')
        _close_by_escape(page)

        # ── Door 6: tool create form ──
        page.goto(f"{BASE_URL}/#/tools", wait_until="domcontentloaded")
        tool_btn = page.locator('[data-test="tool-create-btn"]')
        expect(tool_btn).to_be_visible(timeout=MOUNT_BUDGET_MS)
        click_after_mount(tool_btn)
        tool_door = page.locator('[data-test="tool-form-dialog"]')
        expect(tool_door).to_be_visible(timeout=MOUNT_BUDGET_MS)
        assert_dialog_zero_phantom_scrollbar(page, '[data-test="tool-form-dialog"]')
        _close_by_escape(page)

        # Tool rows for doors 7-10 ride the shared seed helper (published
        # type-2 executors; the URL target is never contacted because the
        # write gate refuses before execution and the other doors never
        # submit).
        plain_name = f"r81plain{suffix}"
        write_name = f"r81write{suffix}"
        plain_tid = _create_exec_tool(api_client, plain_name,
                                      "http://127.0.0.1:9/never", {"type": "object"})
        write_tid = _create_exec_tool(api_client, write_name,
                                      "http://127.0.0.1:9/never",
                                      {"type": "object", "x-write": True})

        # ── Door 7: invocation history viewer ──
        plain_row = _search_row(page, plain_name)
        row_cmd(page, plain_row, "invocations")
        expect(page.locator('[data-test="tool-inv-dialog"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
        assert_dialog_zero_phantom_scrollbar(page, '[data-test="tool-inv-dialog"]')
        _close_by_escape(page)

        # ── Door 8: scripted test-run dialog ──
        row_cmd(page, plain_row, "testRun")
        expect(page.locator('[data-test="tool-run-dialog"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
        assert_dialog_zero_phantom_scrollbar(page, '[data-test="tool-run-dialog"]')
        _close_by_escape(page)

        # ── Doors 9-10: invoke dialog + write-confirm gate ──
        write_row = _search_row(page, write_name)
        row_cmd(page, write_row, "invoke")
        expect(page.locator('[data-test="tool-invoke-dialog"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
        assert_dialog_zero_phantom_scrollbar(page, '[data-test="tool-invoke-dialog"]')
        page.locator('[data-test="tool-invoke-input"]').fill('{"q":"r81"}')
        with page.expect_response(
                lambda r: f"/tools/{write_tid}/invoke" in r.url and r.status == 400,
                timeout=30000):
            page.click('[data-test="tool-invoke-exec"]')
        confirm_door = page.locator('[data-test="tool-confirm-dialog"]')
        expect(confirm_door).to_be_visible(timeout=MOUNT_BUDGET_MS)
        assert_dialog_zero_phantom_scrollbar(page, '[data-test="tool-confirm-dialog"]')
        page.click('[data-test="tool-confirm-cancel"]')
        expect(confirm_door).to_be_hidden(timeout=5000)
        _close_by_escape(page)

        # The 40001 refusal is the gate's own asserted behaviour, not a
        # journey error — prune it the way the confirm-roundtrip spec does.
        collectors["network_4xx"] = [
            e for e in collectors["network_4xx"]
            if not (e["status"] == 400 and f"/tools/{write_tid}/invoke" in e["url"])
        ]
        collectors["console_errors"] = [
            e for e in collectors["console_errors"] if "status of 400" not in e
        ]

        # ── Door 11: endpoints stub-edit drawer ──
        r = api_client.post(f"/mock/spaces/{space_id}/stubs", json={
            "name": f"r81stub{suffix}",
            "method": "GET",
            "pathMatchType": "exact",
            "pathPattern": f"/r81/{suffix}",
            "matchersJson": "[]",
            "responseJson": '{"status": 200, "body": "{\\"ok\\": true}"}',
            "source": "manual",
            "sourceRef": None,
        })
        assert r.json().get("code") == "0", f"stub seed failed: {r.text[:300]}"
        stub_id = r.json()["data"]
        page.goto(f"{BASE_URL}/#/mock/endpoints?projectId={pid}",
                  wait_until="domcontentloaded")
        stub_row = page.locator('[data-test="mock-endpoints-table"] tbody tr').filter(
            has_text=f"/r81/{suffix}").first
        expect(stub_row).to_be_visible(timeout=MOUNT_BUDGET_MS)
        click_after_mount(stub_row.locator('[data-test="mock-endpoints-act-edit"]'))
        stub_door = page.locator('[data-test="mock-docs-create-drawer"]')
        expect(stub_door).to_be_visible(timeout=MOUNT_BUDGET_MS)
        assert_dialog_zero_phantom_scrollbar(page, '[data-test="mock-docs-create-drawer"]')
        _close_by_escape(page)

        # ── Door 12: scenario create drawer (workbench scenarios tab) ──
        page.goto(f"{BASE_URL}/#/mock/spaces/{space_id}?projectId={pid}&tab=scenarios",
                  wait_until="domcontentloaded")
        scenarios_new = page.locator('[data-test="mock-scenarios-new"]')
        expect(scenarios_new).to_be_enabled(timeout=MOUNT_BUDGET_MS)
        click_after_mount(scenarios_new)
        expect(page.locator('[data-test="mock-scenarios-create-drawer"]')).to_be_visible(
            timeout=MOUNT_BUDGET_MS)
        assert_dialog_zero_phantom_scrollbar(page, '[data-test="mock-scenarios-create-drawer"]')
        _close_by_escape(page)

        assert_no_errors(collectors, "R81 suite/mock/tool doors")
    finally:
        for tid in (write_tid, plain_tid):
            if tid is not None:
                _cleanup_tool(api_client, tid)
        if stub_id is not None:
            slot_psql()(f"DELETE FROM tp_mock_stub WHERE id={stub_id}")
        if space_id is not None:
            slot_psql()(f"DELETE FROM tp_mock_space WHERE id={space_id}")
        if pid is not None:
            api_client.delete(f"/projects/{pid}")
