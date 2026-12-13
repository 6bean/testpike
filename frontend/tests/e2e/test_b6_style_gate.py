"""B6 script style gate: post-retirement shape (switch retired by V927).

The enable switch no longer exists: its tp_sys_config row was deleted and
the configs page dropped the card, so the gate runs unconditionally for
codegen-source script saves. This spec pins all three retired-state facts:
card absent, config row absent (API + DB), and the door itself still bites
(violating codegen draft refused with named violations, clean draft still
accepted -- bidirectional, so a dead endpoint cannot fake the refusal).
"""

import json
import uuid

import httpx
import pytest
from conftest import (  # noqa: F401
    MOUNT_BUDGET_MS,
    api_client,
    assert_no_errors,
    core_base_url,
    logged_in,
    sql_query,
)
from playwright.sync_api import expect

pytestmark = pytest.mark.timeout(120)

_STYLE_KEY = "script.st...led"
_CORE = core_base_url()


def _mk_case(api, uid):
    """Unique project + case so parallel workers never collide."""
    r = api.post("/projects", json={"name": f"B6 gate project {uid}", "code": f"B6{uid[:6].upper()}"})
    assert r.status_code == 200 and r.json().get("code") == "0", f"project create failed: {r.text[:300]}"
    pid = r.json()["data"]
    r = api.post("/cases", json={
        "projectId": pid,
        "title": f"B6 style gate case {uid}",
        "precondition": f"case source is codegen ({uid})",
        "expectedResult": "style gate decides the save outcome",
        "priority": 1,
        "confidence": 1,
        "endType": "web",
        "status": 1,
        "steps": [{"stepNo": 1, "description": f"open login page ({uid})", "isAssert": 0}],
    })
    assert r.status_code == 200 and r.json().get("code") == "0", f"case create failed: {r.text[:300]}"
    return r.json()["data"]["id"]


def _save_script(case_id, doc):
    return httpx.post(f"{_CORE}/internal/scripts", timeout=30, json={
        "caseId": case_id, "schemaVersion": "v2",
        "actionJson": json.dumps(doc, ensure_ascii=False), "generatedBy": 2})


def _violating_doc(case_id):
    # Hard wait without target, positional css, missing step descriptions,
    # zero assertions -- one hit per major style category, all ASCII.
    return {
        "version": "v2", "caseId": case_id, "endType": "web",
        "steps": [
            {"action": "wait", "ms": 5000},
            {"action": "click", "target": {"css": "ul > li:nth-child(2)", "chain": ["css"]}},
        ],
        "env": {"ENV": "dev", "PACK": "none", "DATA": "default"},
    }


def _clean_doc(case_id):
    # Conditional wait + semantic locators + an assertion step. The gate
    # itself requires Chinese step descriptions, so this payload carries them.
    return {
        "version": "v2", "caseId": case_id, "endType": "web",
        "setup": [{"action": "goto", "description": "打开登录页",  # no-cjk-keep: zh step descriptions are the style contract's own requirement
                    "target": {"url": "http://localhost:8899/login"}}],
        "steps": [
            {"action": "wait", "state": "visible", "description": "等待登录表单出现",  # no-cjk-keep: zh step descriptions are the style contract's own requirement
             "target": {"css": "#username", "chain": ["css"]}},
            {"action": "expect", "description": "断言欢迎区域出现",  # no-cjk-keep: zh step descriptions are the style contract's own requirement
             "target": {"css": ".welcome", "chain": ["css"]}},
        ],
        "env": {"ENV": "dev", "PACK": "none", "DATA": "default"},
    }


def test_b6_style_gate_card_absent_after_retirement(logged_in, collectors):
    """Card gone: the retired switch keeps zero UI surface on /configs."""
    page = logged_in
    base = page.url.split("#")[0]
    page.goto(f"{base}#/configs", wait_until="domcontentloaded")
    # Anchor the render first: gate cards are on the page, so a count-0 on
    # the retired card proves removal instead of a blank page.
    expect(page.locator('[data-test="repair-gate-card"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
    expect(page.locator('[data-test="style-gate-card"]')).to_have_count(0)
    expect(page.locator('[data-test="style-gate-enabled"]')).to_have_count(0)
    assert_no_errors(collectors, "B6 style gate card absent after retirement")


def test_b6_style_gate_row_absent_from_api_and_db(api_client):
    """Row absent: V927 deleted the key from tp_sys_config and /configs."""
    resp = api_client.get("/configs")
    rows = resp.json().get("data")
    assert rows is not None, f"configs readback unavailable: {resp.status_code} {resp.text[:200]}"
    assert all(c["configKey"] != _STYLE_KEY for c in rows), \
        "retired style gate key is still served by /configs"
    db_value = sql_query(
        f"SELECT config_value FROM tp_sys_config WHERE config_key='{_STYLE_KEY}'")
    assert db_value == "", f"retired style gate row still in DB: {db_value}"


def test_b6_style_gate_refuses_violating_codegen_draft(api_client):
    """Violation refused unconditionally: no switch exists to turn the gate off."""
    uid = uuid.uuid4().hex[:8]
    case_id = _mk_case(api_client, uid)
    r = _save_script(case_id, _violating_doc(case_id))
    # The door answers 400 + business code 40001 on refusal (same envelope the
    # manual-edit validator uses); anything else means the door itself broke.
    assert r.status_code in (200, 400), f"internal script door broken: {r.status_code} {r.text[:200]}"
    body = r.json()
    assert body.get("code") != "0", f"violating codegen draft unexpectedly accepted: {r.text[:200]}"
    # The refusal names the violating step content, not just a generic error.
    assert "nth-child" in r.text, f"refusal lost the named violation detail: {r.text[:300]}"
    assert sql_query(
        f"SELECT COUNT(*) FROM tp_script WHERE case_id={case_id}") == "0", \
        "refused draft still landed a script row"

    clean = _save_script(case_id, _clean_doc(case_id))
    assert clean.status_code == 200 and clean.json().get("code") == "0", \
        f"clean codegen draft unexpectedly refused (negative control): {clean.text[:300]}"
