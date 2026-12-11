"""Vision-type verb spectrum on the model access page.

One browser journey over the real chain admin -> core covers every verb the
catalogue exposes for the third model type, with hard assertions only:
1. create a vision row through the dialog (radio option three, unique name,
   unreachable base url so the probe result stays deterministic);
2. reload persistence plus the type filter face (the filter must enumerate the
   same three-type catalogue the radio does);
3. draft probe inside the edit dialog: live area visible, danger badge, repair
   line naming the Base URL field, and zero-writeback (row count and
   updated_at unchanged by probing);
4. default marking is scoped per type: promoting the fixture shows the vision
   default tag while the generation domain default keeps its holder;
5. delete the fixture (owner-only cleanup) and confirm it is gone in DB.

The fixture only ever touches rows it created itself (user baseline protection).
"""

import re
import time
import uuid

from conftest import (
    ADMIN_PASSWORD,
    ADMIN_USERNAME,
    BASE_URL,
    MOUNT_BUDGET_MS,
    assert_no_errors,
    click_after_mount,
    fill_after_mount,
    inject_user_token,
    llm_row_action,
    nav_to,
    sql_query,
)
from issues_monitor import assert_no_browser_issues
from playwright.sync_api import expect

# Origin single-source: the token lives in the conftest-resolved site
# origin; a hardcoded second hostname would split localStorage and the
# guard would bounce every reload to the login page.
BASE = BASE_URL
PAGE_ROOT = '[data-test="llm-config-page"]'
DIALOG = '[data-test="llm-dialog"]'
TABLE = '[data-test="llm-table"]'
FILTER = '[data-test="llm-type-filter"]'
TYPE_RADIO = '[data-test="llm-type-radio"]'
NAME_INPUT = '[data-test="llm-name-input"]'
MODEL_INPUT = '[data-test="llm-model-input"]'
BASEURL_INPUT = '[data-test="llm-baseurl-input"]'
PROBE_BTN = '[data-test="llm-probe"]'
KEY_INPUT = '[data-test="llm-key-input"]'
PROBE_LIVE = '[data-test="llm-probe-live"]'
PROBE_BADGE = '[data-test="llm-probe-badge"]'
PROBE_TIMINGS = '[data-test="llm-probe-timings"]'
PROBE_REPAIR = '[data-test="llm-probe-repair"]'
SAVE_BTN = '[data-test="llm-save"]'

UNREACHABLE_URL = "http://127.0.0.1:59999/v1"


def _row(page, name):
    return page.locator(f'{TABLE} tbody tr:has-text("{name}")')


def _open_edit(page, name):
    # Menu walk first: a direct hash goto bounces to /login (guard race, same
    # finding as the trial-run spectrum).
    if "/llm-configs" not in page.url:
        nav_to(page, "大模型配置", "/llm-configs", PAGE_ROOT, submenu="系统管理")  # no-cjk-keep: on-screen menu label
    _row(page, name).locator('[data-test="llm-edit"]').first.click()
    expect(page.locator(DIALOG)).to_be_visible()


def _save_and_close(page):
    page.locator(SAVE_BTN).click()
    expect(page.locator(DIALOG)).to_be_hidden(timeout=15000)


def _probe_count(name):
    escaped = name.replace("'", "''")
    return int(sql_query(
        f"SELECT count(*) FROM tp_llm_config WHERE name = '{escaped}'") or "0")


def _updated_at(name):
    escaped = name.replace("'", "''")
    return sql_query(
        "SELECT to_char(updated_at, 'YYYY-MM-DD HH24:MI:SS') FROM tp_llm_config "
        f"WHERE name = '{escaped}'")


def test_vision_type_full_verb_journey(page, collectors, api_client):
    suffix = uuid.uuid4().hex[:8]
    name = f"e2e-vision-{suffix}"
    try:
        # Fresh-document token injection (the boot pattern of the trial-run
        # spectrum): inject first so the router guard boots with the session.
        inject_user_token(page, ADMIN_USERNAME, ADMIN_PASSWORD)
        nav_to(page, "大模型配置", "/llm-configs", PAGE_ROOT, submenu="系统管理")  # no-cjk-keep: on-screen menu label
        expect(page.locator(PAGE_ROOT)).to_be_visible()

        # Baseline of the generation domain default (must stay untouched later).
        rows = api_client.get("/llm-configs").json().get("data") or []
        gen_default_before = [
            r["name"] for r in rows
            if r.get("modelType") == 1 and r.get("isDefault") == 1]

        # --- verb: create through the dialog with the vision radio option ---
        page.locator('[data-test="llm-create"]').click()
        expect(page.locator(DIALOG)).to_be_visible()
        # no-cjk-keep: on-screen radio labels asserted for the three-type catalogue
        radio_group = page.locator(TYPE_RADIO)
        for label in ("生成模型", "嵌入模型", "视觉模型"):  # no-cjk-keep: on-screen radio labels asserted for the three-type catalogue
            expect(radio_group.locator(f".el-radio:has-text('{label}')")).to_be_visible()
        radio_group.locator(".el-radio:has-text('视觉模型')").click()  # no-cjk-keep: on-screen radio label
        page.locator(NAME_INPUT).fill(name)
        page.locator(MODEL_INPUT).fill(f"e2e-vision-model-{suffix}")
        page.locator(BASEURL_INPUT).fill(UNREACHABLE_URL)
        _save_and_close(page)
        # no-cjk-keep: created toast text on screen
        expect(page.locator(".el-message__content").filter(has_text="模型已创建").first).to_be_visible()

        # --- reload persistence + type column tri-state tag ---
        page.goto(f"{BASE}/#/llm-configs", wait_until="domcontentloaded")
        # token injection survives on localStorage; re-assert the row.
        # The catalogue outgrew one table page (42 live rows, r1812 window),
        # so reach the row through the local search instead of assuming the
        # first page contains it.
        expect(page.locator(PAGE_ROOT)).to_be_visible(timeout=15000)
        fill_after_mount(page.locator('[data-test="llm-search-input"]'), name)
        my_row = _row(page, name)
        expect(my_row.first).to_be_visible()
        expect(my_row.first.get_by_text("视觉", exact=True).first).to_be_visible()  # no-cjk-keep: on-screen type tag

        # --- verb face: the type filter enumerates the same catalogue ---
        # Drop the name narrowing first: with the search active every other
        # row is already gone, so the filter's own exclusion needs the full
        # table to stay observable (assertions that can never fail, P18).
        page.locator('[data-test="llm-search-input"]').fill("")
        expect(page.locator(TABLE).locator("tr.el-table__row").first).to_be_visible()
        page.locator(FILTER).click()
        option = page.locator(".el-select-dropdown__item:has-text('视觉模型')").last  # no-cjk-keep: on-screen filter option
        expect(option).to_be_visible()
        option.click()
        # the vision subset is small again, so the row sits on page one
        expect(my_row.first).to_be_visible(timeout=MOUNT_BUDGET_MS)
        for r in rows:
            if r.get("modelType") in (1, 2) and r.get("name"):
                expect(_row(page, r["name"])).to_have_count(0)
        page.locator(FILTER).click()
        page.locator(".el-select-dropdown__item:has-text('全部类型')").last.click()  # no-cjk-keep: on-screen filter option
        page.locator('[data-test="llm-search-input"]').fill(name)
        expect(_row(page, name).first).to_be_visible()

        # --- verb: draft probe from the edit dialog (visual state spectrum) ---
        _open_edit(page, name)
        count_before = _probe_count(name)
        stamp_before = _updated_at(name)
        # The draft probe needs an inline key: a key-less draft is refused by
        # design with the keyed three-element message, so the fixture supplies
        # a placeholder (never persisted by the probe itself — zero-writeback
        # below proves it).
        page.locator(KEY_INPUT).fill("e2e-placeholder-key")
        page.locator(PROBE_BTN).click()
        expect(page.locator(PROBE_LIVE)).to_be_visible()
        expect(page.locator(PROBE_BADGE)).to_be_visible(timeout=70000)
        expect(page.locator(PROBE_BADGE)).to_contain_text("试跑未通过")  # no-cjk-keep: on-screen receipt badge
        expect(page.locator(PROBE_TIMINGS)).to_be_visible()
        expect(page.locator(PROBE_REPAIR)).to_contain_text("Base URL")
        # zero-writeback: probing must not persist anything
        assert _probe_count(name) == count_before == 1
        assert _updated_at(name) == stamp_before

        # --- verb: default marking scoped to the vision domain ---
        # data-test lands on the el-switch root button itself (no wrapper div).
        page.locator('[data-test="llm-default-switch"]').click()
        _save_and_close(page)
        page.goto(f"{BASE}/#/llm-configs", wait_until="domcontentloaded")
        expect(page.locator(PAGE_ROOT)).to_be_visible(timeout=15000)
        fill_after_mount(page.locator('[data-test="llm-search-input"]'), name)
        expect(_row(page, name).first.locator('[data-test="llm-default-badge"]')).to_have_text("默认")  # no-cjk-keep: on-screen unified default badge
        rows_after = api_client.get("/llm-configs").json().get("data") or []
        gen_default_after = [
            r["name"] for r in rows_after
            if r.get("modelType") == 1 and r.get("isDefault") == 1]
        assert gen_default_after == gen_default_before, (
            "vision promotion must not demote the generation domain default")

        # --- verb: status closed loop from the row itself (enable / disable) ---
        sw = _row(page, name).first.locator('[data-test^="llm-status-toggle"]')
        expect(sw).to_have_class(re.compile("is-checked"))
        click_after_mount(sw)
        expect(page.locator(".el-message__content").filter(has_text="已停用").first).to_be_visible()  # no-cjk-keep: on-screen toast naming the consequence
        page.goto(f"{BASE}/#/llm-configs", wait_until="domcontentloaded")
        fill_after_mount(page.locator('[data-test="llm-search-input"]'), name)
        expect(_row(page, name).first.locator('[data-test^="llm-status-toggle"]')).not_to_have_class(re.compile("is-checked"))
        _row(page, name).first.locator('[data-test^="llm-status-toggle"]').click()
        expect(page.locator(".el-message__content").filter(has_text="已启用").first).to_be_visible()  # no-cjk-keep: on-screen toast

        # --- verb: local search narrows the table (scale-safety remediation) ---
        page.locator('[data-test="llm-search-input"]').fill(name)
        expect(page.locator(TABLE).locator("tr.el-table__row")).to_have_count(1)
        page.locator('[data-test="llm-search-input"]').fill("")
        expect(page.locator(TABLE).locator("tr.el-table__row").first).to_be_visible()
        # narrow again so the delete verb can reach the row on any table page
        page.locator('[data-test="llm-search-input"]').fill(name)

        # --- verb: delete (owner-only cleanup) and persistence of removal ---
        llm_row_action(page, _row(page, name), "llm-delete")
        confirm = page.locator('.el-message-box__btns button:has-text("删除")')  # no-cjk-keep: on-screen confirm label
        expect(confirm).to_be_visible()
        confirm.click()
        expect(page.locator(".el-message__content").filter(has_text="模型已删除").first).to_be_visible()  # no-cjk-keep: on-screen toast
        page.goto(f"{BASE}/#/llm-configs", wait_until="domcontentloaded")
        expect(page.locator(PAGE_ROOT)).to_be_visible(timeout=15000)
        # search for the deleted name: removal is only proven when the local
        # filter over the full catalogue comes back empty (page one alone
        # would pass even with the row still present)
        fill_after_mount(page.locator('[data-test="llm-search-input"]'), name)
        expect(_row(page, name)).to_have_count(0)
        assert _probe_count(name) == 0
        time.sleep(0.2)  # allow trailing toast/audit frames to settle before the console audit

        assert_no_errors(collectors, "vision type full verb journey")
        assert_no_browser_issues(collectors.get("browser_issues", []),
                                 "vision type full verb journey")
    finally:
        leftover = api_client.get("/llm-configs", params={"modelType": 3}).json().get("data") or []
        for r in leftover:
            if (r.get("name") or "").startswith(f"e2e-vision-{suffix}"):
                api_client.delete(f"/llm-configs/{r['id']}")
