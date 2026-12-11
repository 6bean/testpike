# -*- coding: utf-8 -*-

import json

from conftest import (
    MOUNT_BUDGET_MS,
    assert_no_errors,
    click_after_mount,
    fill_after_mount,
    sql_query,
)
from mock_space_kit import create_project, mk_space, publish_space, workbench_url
from playwright.sync_api import expect


def _mk_stub(api, space_id, name, path, fault=None, method="GET"):
    response = {"status": 200, "bodyMode": "static", "body": '{"ok":true}'}
    if fault:
        response["fault"] = fault
    r = api.post(
        f"/mock/spaces/{space_id}/stubs",
        json={
            "name": name,
            "method": method,
            "pathMatchType": "exact",
            "pathPattern": path,
            "responseJson": json.dumps(response, ensure_ascii=False),
            "source": "manual",
        },
    )
    assert r.status_code == 200 and r.json().get("code") == "0", f"stub create failed: {r.text[:300]}"
    return r.json()["data"]


def _teardown(space_id, pid):
    sql_query(f"DELETE FROM tp_mock_stub WHERE space_id = {space_id}")
    sql_query(f"DELETE FROM tp_mock_space WHERE id = {space_id}")


def test_t363b_drawer_fault_rule_journey(logged_in, collectors, api_client, uniq):
    """Drawer create (delay fault) -> fault chip -> reload persists -> blank-path local stop."""
    page = logged_in
    proj_name = f"FaultE2E {uniq}"
    pid = create_project(api_client, proj_name, f"fe{uniq}"[:12])
    space_key = f"fe{uniq}".lower()
    space_id = mk_space(api_client, pid, f"fault-space-{uniq}", space_key)
    publish_space(api_client, space_id, 0)
    try:
        # full reload after the deep link (T396b precedent): the visible
        # project fleet must re-fetch or the freshly created id stays outside
        # the stale snapshot and the ownership echo has no name to show
        page.goto(workbench_url(space_id, pid), wait_until="domcontentloaded")
        page.reload(wait_until="domcontentloaded")
        expect(page.locator('[data-test="mock-docs-page"]')).to_be_visible(timeout=15000)
        # header context landed on the deep-linked project (context = single source)
        expect(page.locator('[data-test="project-ctx-trigger"]')).to_contain_text(
            proj_name, timeout=15000)
        # the freshly created space auto-selects (first row of the loaded list)
        expect(page.locator('[data-test="mock-docs-new-structured"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)

        # --- local guard first (no server traffic expected either way) ---
        click_after_mount(page.locator('[data-test="mock-docs-new-structured"]'))
        drawer = page.locator('[data-test="mock-docs-create-drawer"]')
        expect(drawer).to_be_visible(timeout=8000)
        # iron rule: ownership echo read-only, single-sourced from the header context
        echo = drawer.locator('[data-test="owner-echo"]')
        expect(echo).to_be_visible(timeout=8000)
        expect(echo.locator('[data-test="owner-echo-value"]')).to_have_text(proj_name, timeout=8000)
        # rule 1: no selector forked inside the drawer
        expect(drawer.locator('[data-test="owner-echo"] .el-select')).to_have_count(0)

        drawer.locator('[data-test="mock-docs-f-name-input"]').fill(f"blank-path-guard-{uniq}")
        page.locator('[data-test="mock-docs-f-save"]').click()
        hint = page.locator('[data-test="mock-docs-form-error"]')
        expect(hint).to_be_visible(timeout=5000)
        expect(hint).to_contain_text("路径", timeout=5000)
        rows = sql_query(f"SELECT count(*) FROM tp_mock_stub WHERE space_id = {space_id}")
        assert int(rows.strip().split("\n")[-1]) == 0, "local guard leaked a create to the server"

        # --- full drawer journey: GET /faulted-demo with a delay fault ---
        drawer.locator('[data-test="mock-docs-f-path-input"]').fill("/faulted-demo")
        drawer.locator('[data-test="mock-docs-f-fault-switch"] .el-switch').click()
        expect(drawer.locator('[data-test="mock-docs-f-fault-type"]')).to_be_visible(timeout=5000)
        # vision dim1 fix: the fault parameter block is separated from the
        # base-response fields by a rule line (DOM cross-check of the shot)
        divider = drawer.locator('[data-test="mock-docs-f-fault-divider"]')
        expect(divider).to_be_visible(timeout=5000)
        # default type is delay; type the probability gate and the interval
        drawer.locator('[data-test="mock-docs-f-probability"] input').fill("100")
        drawer.locator('[data-test="mock-docs-f-minms"] input').fill("1200")
        drawer.locator('[data-test="mock-docs-f-maxms"] input').fill("1800")
        page.locator('[data-test="mock-docs-f-save"]').click()
        # V240 assertion correction (precedent: t361b re-anchored by ):
        # small spaces now AUTO-EXPAND on write — a created rule that stayed
        # collapsed read as "the page lost my work". The group header still
        # counts, and the card is visible WITHOUT a manual expand click.
        # (The scale half of this suite — 33-rule fixtures — still asserts the
        # collapsed default, so the display-scale law keeps its anchor.)
        head = page.locator('[data-test="mock-docs-stub-group-head-faulted-demo"]')
        expect(head).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(head).to_contain_text("1", timeout=5000)
        card = page.locator('[data-test="mock-docs-card"]')
        expect(card).to_have_count(1, timeout=5000)
        expect(card).to_contain_text("GET", timeout=5000)
        chip = card.locator('[data-test="mock-docs-card-fault"]')
        expect(chip).to_contain_text("延迟响应", timeout=5000)
        expect(chip).to_contain_text("100%", timeout=5000)

        # the persisted shape: fault block carries ONLY the delay-owned keys
        body = sql_query(
            f"SELECT response_json::text FROM tp_mock_stub WHERE space_id = {space_id}")
        doc = json.loads(body.strip().split("\n")[-1])
        fault = doc.get("fault") or {}
        assert fault.get("type") == "delay" and fault.get("probability") == 100 \
            and fault.get("minMs") == 1200 and fault.get("maxMs") == 1800, \
            f"fault payload drift: {fault}"
        assert set(fault.keys()) == {"type", "probability", "minMs", "maxMs"}, \
            f"payload carried foreign keys: {fault}"

        # reload keeps truth — row + chip survive. V240: the small space
        # auto-expands on load, so the card is there WITHOUT a click (the
        # old manual head.click() would now TOGGLE the auto-expanded group
        # closed — the mirrored seam of the same half-done display-scale
        # correction; asserting the auto state directly is the honest pin).
        page.reload(wait_until="domcontentloaded")
        expect(page.locator('[data-test="mock-docs-stub-group-head-faulted-demo"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(page.locator('[data-test="mock-docs-card-fault"]')).to_contain_text("延迟响应", timeout=5000)

        assert_no_errors(collectors, "T363b drawer fault journey")
    finally:
        _teardown(space_id, pid)
        api_client.delete(f"/projects/{pid}/purge")


def test_t363b_worst_scale_grouping_and_search(logged_in, collectors, api_client, uniq):
    """30+ rules: collapsed groups with counts + instant search narrowing (zero extra requests)."""
    page = logged_in
    pid = create_project(api_client, f"ScaleE2E {uniq}", f"sc{uniq}"[:12])
    space_key = f"sc{uniq}".lower()
    space_id = mk_space(api_client, pid, f"scale-space-{uniq}", space_key)
    publish_space(api_client, space_id, 0)
    # worst-case fixture: 33 rules over 3 resource groups (display-scale iron law —
    # small samples hide the wall, so the E2E must feed the bad shape). The
    # expected tallies derive from the same source as the creation loop.
    group_keys = ("orders", "users", "catalog")
    rule_rows = 33
    expected_counts = {g: sum(1 for i in range(rule_rows) if group_keys[i % 3] == g)
                       for g in group_keys}
    for i in range(rule_rows):
        group = group_keys[i % 3]
        _mk_stub(api_client, space_id, f"scale-{group}-{i}-{uniq}", f"/{group}/r{i}",
                 fault={"type": "status", "statusCode": 503, "probability": 50} if group == "users" else None)
    try:
        page.goto(workbench_url(space_id, pid), wait_until="domcontentloaded")
        expect(page.locator('[data-test="mock-docs-page"]')).to_be_visible(timeout=15000)
        heads = page.locator('[data-test="mock-docs-stub-group"]')
        expect(heads).to_have_count(3, timeout=MOUNT_BUDGET_MS)
        # collapsed by default: zero cards rendered at the worst scale
        expect(page.locator('[data-test="mock-docs-card"]')).to_have_count(0, timeout=2000)
        # The stub list pages by design (sizes 20/50/100): the default 20-row
        # window truncates the tallies at this fixture size. Raise the window to
        # 50 — the operator's real move on the pager — so every fixture row lands
        # inside it and each header names its own full count over the space.
        click_after_mount(
            page.locator('[data-test="mock-docs-stub-pager"] .el-pagination__sizes .el-select')
        )
        page.locator('.el-select-dropdown:visible .el-select-dropdown__item:visible').filter(has_text="50").first.click()
        for g in group_keys:
            expect(page.locator(f'[data-test="mock-docs-stub-group-head-{g}"]')).to_contain_text(str(expected_counts[g]), timeout=5000)

        # instant search over the loaded window narrows the groups — no second
        # request. el-input lands data-test on the native input itself (pit 23).
        search = page.locator('[data-test="mock-docs-stub-search"]')
        fill_after_mount(search, "users")
        expect(page.locator('[data-test="mock-docs-stub-group"]')).to_have_count(1, timeout=5000)
        page.locator('[data-test="mock-docs-stub-group-head-users"]').click()
        cards = page.locator('[data-test="mock-docs-card"]')
        expect(cards).to_have_count(expected_counts["users"], timeout=5000)
        # the users group is the faulted one — every card carries the chip
        chips = page.locator('[data-test="mock-docs-card-fault"]')
        expect(chips).to_have_count(expected_counts["users"], timeout=5000)
        expect(chips.first).to_contain_text("状态码故障", timeout=5000)

        search.fill("")
        expect(page.locator('[data-test="mock-docs-stub-group"]')).to_have_count(3, timeout=5000)

        assert_no_errors(collectors, "T363b worst-scale grouping")
    finally:
        _teardown(space_id, pid)
        api_client.delete(f"/projects/{pid}/purge")
