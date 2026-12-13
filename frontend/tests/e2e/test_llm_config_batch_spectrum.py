"""Batch-action spectrum on the model access list (selection-state rules).

One serial browser journey over the real chain proves the four contract
faces of the batch bar delivered with the list remediation:
1. checks and the batch bar count share one source (count is derived from
   the picked rows, never an independent counter);
2. checks survive pagination (reserve-selection keyed by row id);
3. the cancel button clears both the picked array and the table instance
   (no resurrected boxes on the next selection change);
4. batch disable lands in the database (DB readback + reload keeps the
   switch off) and batch delete forces one confirmation naming the count.

The fixture creates 25 rows under one unique name prefix so the default
20-per-page window spans two pages, filters the list down to exactly those
rows and deletes only ids it created itself (user baseline protection:
no row that predates this journey is ever mutated or removed).
"""

import uuid

from playwright.sync_api import expect

from conftest import (  # noqa: F401
    click_after_mount,
    ADMIN_PASSWORD, ADMIN_USERNAME, BASE_URL, assert_no_errors, inject_user_token,
    nav_to, sql_query,
)
from issues_monitor import assert_no_browser_issues

BASE = BASE_URL
PAGE_ROOT = '[data-test="llm-config-page"]'
TABLE = '[data-test="llm-table"]'
SEARCH = '[data-test="llm-search-input"]'
BATCH_BAR = '[data-test="llm-batch-bar"]'
BATCH_STOP = '[data-test="llm-batch-stop"]'
BATCH_DELETE = '[data-test="llm-batch-delete"]'
CLEAR_BTN = '[data-test="llm-clear-selection-btn"]'
MSG = '.el-message__content'
PAGER = '[data-test="llm-pagination"]'
CONFIRM_BOX = '.el-message-box'
CHECKED_BOX = '.el-checkbox__input.is-checked'
CHECKED_SWITCH = '.el-switch.is-checked'

ROW_COUNT = 25
UNREACHABLE_URL = "http://127.0.0.1:59999/v1"


def _row(page, name):
    return page.locator(f'{TABLE} tbody tr:has-text("{name}")')


def _check(page, name):
    _row(page, name).locator('.el-checkbox').first.click()


def _goto_page(page, n):
    page.locator(f'{PAGER} .el-pager li:text-is("{n}")').click()


def _search(page, prefix):
    page.locator(SEARCH).fill(prefix)
    page.wait_for_function(
        "n => document.querySelectorAll('[data-test=\"llm-table\"] tbody tr').length > 0"
        .replace("n =>", "() =>"),
        timeout=15000,
    )


def _db_status(names):
    quoted = ", ".join(f"'{n.replace(chr(39), chr(39) * 2)}'" for n in names)
    return sql_query(
        f"SELECT string_agg(status::text, ',' ORDER BY name) FROM tp_llm_config "
        f"WHERE name IN ({quoted})")


def test_llm_config_batch_selection_spectrum(page, collectors, api_client):
    suffix = uuid.uuid4().hex[:8]
    prefix = f"e2e-bs-{suffix}-"
    names = [f"{prefix}{i:02d}" for i in range(1, ROW_COUNT + 1)]
    created_ids = []
    try:
        # --- fixture: 25 rows under one prefix (id-asc order is stable, the
        # server sorts non-default rows by id, so page 1 = rows 01-20).
        for n in names:
            r = api_client.post("/llm-configs", json={
                "name": n, "provider": "openai", "modelName": f"{n}-m",
                "baseUrl": UNREACHABLE_URL, "status": 1, "isDefault": 0,
                "modelType": 1, "promptLimitTokens": 1048576,
            })
            body = r.json()
            # The shared response envelope carries code as the string '0'.
            assert str(body.get("code")) == "0", f"fixture create failed: {body}"
            created_ids.append(body["data"]["id"])

        inject_user_token(page, ADMIN_USERNAME, ADMIN_PASSWORD)
        nav_to(page, "大模型配置", "/llm-configs", PAGE_ROOT, submenu="系统管理")  # no-cjk-keep: on-screen menu label
        expect(page.locator(PAGE_ROOT)).to_be_visible()
        _search(page, prefix)
        # The window really spans two pages under the fixture set.
        expect(_row(page, names[0]).first).to_be_visible()
        assert _row(page, names[24]).count() == 0, "row 25 leaked onto page 1"

        # --- rule: picked rows and the bar count share one source.
        _check(page, names[0])
        _check(page, names[1])
        expect(page.locator(BATCH_BAR)).to_be_visible()
        expect(page.locator(BATCH_BAR)).to_contain_text("已选 2 条")  # no-cjk-keep: on-screen selection count

        # --- rule: checks survive pagination (reserve-selection + row-key).
        _goto_page(page, 2)
        expect(_row(page, names[20]).first).to_be_visible()
        expect(page.locator(BATCH_BAR)).to_be_visible()
        expect(page.locator(BATCH_BAR)).to_contain_text("已选 2 条")  # no-cjk-keep: on-screen selection count
        _check(page, names[20])
        expect(page.locator(BATCH_BAR)).to_contain_text("已选 3 条")  # no-cjk-keep: on-screen selection count
        _goto_page(page, 1)
        assert _row(page, names[0]).locator(CHECKED_BOX).count() == 1, "page-1 check lost"
        assert _row(page, names[1]).locator(CHECKED_BOX).count() == 1, "page-1 check lost"

        # --- rule: cancel clears the picked array AND the table instance.
        page.locator(CLEAR_BTN).click()
        expect(page.locator(BATCH_BAR)).to_be_hidden()
        assert page.locator(f'{TABLE} {CHECKED_BOX}').count() == 0, "boxes resurrected after cancel"
        _goto_page(page, 2)
        assert _row(page, names[20]).locator(CHECKED_BOX).count() == 0, "off-page check survived cancel"
        _goto_page(page, 1)

        # --- verb: batch disable writes through, DB readback + reload agree.
        _check(page, names[0])
        _goto_page(page, 2)
        _check(page, names[20])
        page.locator(BATCH_STOP).click()
        expect(page.locator(MSG).filter(has_text="已停用 2 条模型配置").first).to_be_visible(timeout=15000)  # no-cjk-keep: batch result toast
        expect(page.locator(BATCH_BAR)).to_be_hidden()
        assert _db_status([names[0], names[20]]) == "0,0", "batch disable did not reach the database"
        page.goto(f"{BASE}/#/llm-configs", wait_until="domcontentloaded")
        expect(page.locator(PAGE_ROOT)).to_be_visible(timeout=15000)
        _search(page, prefix)
        assert _row(page, names[0]).locator(CHECKED_SWITCH).count() == 0, "switch still on after reload"
        assert page.locator(f'{TABLE} {CHECKED_SWITCH}').count() == 19, "page-1 switch tally drifted"

        # --- verb: batch delete confirms once, naming the count.
        _check(page, names[0])
        _check(page, names[1])
        click_after_mount(page.locator(BATCH_DELETE))
        expect(page.locator(CONFIRM_BOX)).to_be_visible()
        expect(page.locator(CONFIRM_BOX)).to_contain_text("将删除选中的 2 条模型配置")  # no-cjk-keep: confirm copy names the count
        page.locator(f'{CONFIRM_BOX}__btns button:has-text("删除")').click()  # no-cjk-keep: confirm button label
        expect(page.locator(MSG).filter(has_text="已删除 2 条模型配置").first).to_be_visible(timeout=15000)  # no-cjk-keep: batch result toast
        assert sql_query(
            f"SELECT count(*) FROM tp_llm_config WHERE name IN ('{names[0]}', '{names[1]}')"
        ) == "0", "batch delete left rows in the database"
        expect(_row(page, names[2])).to_have_count(1)
        assert _db_status([names[2]]) == "1", "untouched row status drifted"

        assert_no_errors(collectors, "llm-config batch selection spectrum")
        assert_no_browser_issues(collectors["browser_issues"], "llm-config batch selection spectrum")
    finally:
        # Owner-only cleanup: delete exactly the ids this journey created.
        for row_id in created_ids:
            api_client.delete(f"/llm-configs/{row_id}")
