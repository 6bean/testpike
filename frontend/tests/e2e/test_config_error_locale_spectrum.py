"""Config-write refusals carry a stable error contract and render in the UI locale.

Journey (config write error contract and locale rendering):
1. API layer: a duplicate-key create and an over-long-key create must answer
   with message_key + params next to the legacy readable msg (old clients
   keep the same payload shape).
2. Browser layer: the System Configs page shows the refusal sentence in the
   current UI language — Chinese by default, English after the header
   language switch — and the English sentence contains no CJK residue.
3. Cleanup: probe configs are deleted and verified gone (no fixture pollution).
"""

import re

import httpx
import pytest
from playwright.sync_api import expect

from conftest import (ADMIN_PASSWORD, ADMIN_USERNAME, API_BASE, BASE_URL,
                      assert_no_errors, nav_to, whitelist_expected_reject)

CJK_RE = re.compile(r"[\u4e00-\u9fff]")


def _create(api, key, value="42", group="系统", vtype="int", encrypt=0, desc="E2E 错误契约探针"):  # no-cjk-keep: UI label is business content (zh-first journey text)
    return api.post("/configs", json={
        "configKey": key, "configValue": value, "groupName": group,
        "valueType": vtype, "encryptFlag": encrypt, "description": desc,
    })


def _find_config_id(api, key):
    r = api.get("/configs")
    for row in r.json().get("data", []):
        if row.get("configKey") == key:
            return row.get("id")
    return None


def _submit_duplicate_via_ui(page, collectors, key):
    page.locator('[data-test="config-create"]').click()
    dialog = page.locator('[data-test="config-dialog"]')
    expect(dialog).to_be_visible(timeout=5000)
    dialog.locator('[data-test="config-key-input"] input, [data-test="config-key-input"]').first.fill(key)
    dialog.locator('[data-test="config-value-input"] textarea, [data-test="config-value-input"] input, [data-test="config-value-input"]').first.fill("7")
    group = dialog.locator('[data-test="config-group-input"]').first
    if group.is_visible():
        group.click()
        option = page.locator('.el-select-dropdown__item:visible').first
        expect(option).to_be_visible(timeout=3000)
        option.click()
    page.locator('[data-test="config-submit"]').click()
    message = page.locator('.el-message').first
    expect(message).to_be_visible(timeout=8000)
    text = message.text_content() or ""
    # The refusal is asserted end-to-end above (toast names the key); account
    # for its one intentional 409 through the single-source helper so a missing
    # conflict can never pass silently (dropped count is asserted).
    assert whitelist_expected_reject(collectors, "/configs", status=409) == 1, \
        f"expected exactly one UI-triggered 409 refusal for key {key}"
    # The refusal keeps the dialog open (correct UX); close it so the overlay
    # never intercepts later header interactions (language switch, re-create).
    page.keyboard.press("Escape")
    expect(dialog).to_be_hidden(timeout=5000)
    return text


def test_config_write_error_contract_and_locale_rendering(logged_in, collectors, api_client, uniq):
    page = logged_in
    key = f"e2e.errlocale.{uniq}"
    long_key = "e2e.errlocale.long." + "x" * 101

    try:
        # --- API layer: stable contract rides next to the legacy message ---
        created = _create(api_client, key)
        assert created.status_code == 200 and created.json().get("code") == "0", \
            f"probe config creation failed: {created.text[:200]}"

        dup = _create(api_client, key)
        body = dup.json()
        assert body.get("code") != "0", f"duplicate create unexpectedly succeeded: {body}"
        assert body.get("message_key") == "config.write.duplicateKey", \
            f"duplicate refusal lost its stable key: {body}"
        assert key in (body.get("params") or []), \
            f"params must name the offending key: {body}"
        assert body.get("msg"), "legacy readable message must stay for old clients"

        too_long = _create(api_client, long_key)
        tl_body = too_long.json()
        assert tl_body.get("message_key") == "config.write.keyTooLong", \
            f"over-long key refusal lost its stable key: {tl_body}"
        assert 100 in (tl_body.get("params") or []) or "100" in (tl_body.get("params") or []), \
            f"params must carry the limit: {tl_body}"

        # --- Browser layer (Chinese default): refusal names object + entry ---
        nav_to(page, "系统配置", "/configs", '[data-test="config-page"]', submenu="系统管理")  # no-cjk-keep: UI label is business content (zh-first journey text)
        expect(page.locator('[data-test="config-table"]')).to_be_visible(timeout=10000)

        zh_text = _submit_duplicate_via_ui(page, collectors, key)
        assert key in zh_text, f"zh refusal must name the offending key: {zh_text}"
        assert "已存在" in zh_text, f"zh refusal must render the Chinese sentence: {zh_text}"  # no-cjk-keep: UI label is business content (zh-first journey text)

        # wait for the message to fade before switching language
        expect(page.locator('.el-message')).to_have_count(0, timeout=10000)

        page.locator('[data-test="lang-switch"]').click()
        english = page.locator('.el-dropdown-menu__item:visible').filter(has_text="English").first
        expect(english).to_be_visible(timeout=5000)
        english.click()
        page.wait_for_timeout(500)  # locale store persists; next request carries the header

        nav_to(page, "System Configs", "/configs", '[data-test="config-page"]', submenu=None)
        expect(page.locator('[data-test="config-table"]')).to_be_visible(timeout=10000)

        en_text = _submit_duplicate_via_ui(page, collectors, key)
        assert "already exists" in en_text, \
            f"en refusal still renders Chinese — locale did not reach the error contract: {en_text}"
        assert key in en_text, f"en refusal must still name the object: {en_text}"
        assert not CJK_RE.search(en_text), f"CJK residue in the English refusal sentence: {en_text}"
    finally:
        # --- cleanup: probe rows never stay behind ---
        cfg_id = _find_config_id(api_client, key)
        if cfg_id is not None:
            api_client.delete(f"/configs/{cfg_id}")
        assert _find_config_id(api_client, key) is None, "probe config survived cleanup"
        assert _find_config_id(api_client, long_key) is None

    assert_no_errors(collectors, "config error locale contract spectrum")
