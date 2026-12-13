
import re

import pytest
from conftest import (  # noqa: F401
    MOUNT_BUDGET_MS,  # shared mount/navigate wait budget
    api_client,
    assert_no_errors,
    click_after_mount,
    logged_in,
    sql_query,
)
from playwright.sync_api import expect

pytestmark = pytest.mark.timeout(120)

_STYLE_SWITCH = '[data-test="style-gate-card"] [data-test="style-gate-enabled"]'


def _db_style_gate_value():
    return sql_query("SELECT config_value FROM tp_sys_config "
                     "WHERE config_key='script.style-gate.enabled'")


def _restore_style_gate_off(api):
    # Teardown writes back through the product API, never a bare UPDATE: the
    # running config holder is cache-first, a raw row write leaves it stale
    # (gate off on disk, still on in the live cache) and skewed every later
    # generation batch with STEP_DESC retries.
    # The shared api_client base already carries /api/v1 (conftest API_BASE),
    # so these paths must stay prefix-free; a duplicated prefix lands on a
    # 40401 envelope whose data=null used to surface only as a bare TypeError.
    resp = api.get("/configs")
    rows = resp.json().get("data")
    if rows is None:
        raise RuntimeError(
            "configs readback unavailable: "
            f"{resp.status_code} {resp.text[:200]}"
        )
    hit = [c for c in rows if c["configKey"] == "script.style-gate.enabled"]
    if not hit:
        return
    cfg = hit[0]
    r = api.put(f"/configs/{cfg['id']}", json={
        "configKey": cfg["configKey"], "configValue": "0",
        "groupName": cfg.get("groupName") or "System",
        "valueType": cfg.get("valueType") or "bool",
        "encryptFlag": cfg.get("encryptFlag", 0),
        "description": cfg.get("description") or ""})
    assert r.status_code == 200, \
        f"style-gate restore failed: {r.status_code} {r.text[:200]}"


def test_b6_style_gate_switch_roundtrip(logged_in, api_client, collectors):
    pass
    page = logged_in
    try:
        base = page.url.split("#")[0]
        page.goto(f"{base}#/configs", wait_until="domcontentloaded")
        card = page.locator('[data-test="style-gate-card"]')
        expect(card).to_be_visible(timeout=MOUNT_BUDGET_MS)
        switch = page.locator(_STYLE_SWITCH).first
        assert "is-checked" not in (switch.get_attribute("class") or ""), \
            "初始应为关（默认关存量零变化）"
        click_after_mount(switch)
        expect(page.locator(".el-message--success").first).to_be_visible(timeout=5000)

        page.goto(f"{base}#/configs", wait_until="domcontentloaded")
        expect(page.locator(_STYLE_SWITCH).first).to_have_class(
            re.compile(r"is-checked"), timeout=5000)
        assert _db_style_gate_value() == "1"

        click_after_mount(page.locator(_STYLE_SWITCH).first)
        expect(page.locator(".el-message--success").first).to_be_visible(timeout=5000)
        assert _db_style_gate_value() == "0"
    finally:
        _restore_style_gate_off(api_client)
    assert_no_errors(collectors, "B6 脚本规范闸开关卡往返")
