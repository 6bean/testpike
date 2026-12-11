# -*- coding: utf-8 -*-
""" repayment door: R81 zero-phantom-scrollbar gauge on the API-inventory
page doors (URL-pull dialog + version-compare drawer).

Form is the single-source gauge from dialog_geom.py via the shared R81
preamble r81_doors_shared (R40 — import block lives there, not here).
The upload-contract door on this page is already measured by the phantom
gate (ENTRIES covers /api-inventory upload) and the material wizard door
by test_material_import_journey; this spectrum closes the two remaining
doors only — no duplicate journeys (R40).

Real chain only: preview build -> admin 8081 -> core Feign -> PostgreSQL.
Read/cancel only — no pull is ever submitted; the only writes are one
throwaway project plus a two-version contract chain uploaded through the
spec channel (project deletion cascades, R37 baseline intact):

 1. url-pull dialog — api-inventory-url-dialog (ownership echo + two
 fields; content sits far below the height cap, any reserved
 scrollbar gutter is a defect; closed through its own cancel button);
 2. compare drawer — api-inventory-compare-drawer (picked chain has
 two versions so the diff panel renders real counts — a body with
 content, drawer branch of the gauge).

Three zero-tolerance checks ride the journey: 4xx/5xx, console
error/warning, browser Issues (assert_no_errors bundles all three).
"""
import json

import httpx

from r81_doors_shared import (  # noqa: F401  (single-source preamble)
    ADMIN_PASSWORD,
    BASE_URL,
    assert_dialog_zero_phantom_scrollbar,
    assert_no_errors,
    expect,
    inject_user_token,
    pytest,
    pytestmark,
)
from conftest import API_BASE, MOUNT_BUDGET_MS, click_after_mount

_V1 = {
    "openapi": "3.0.1",
    "info": {"title": "R81 inventory contract", "version": "1.0.0"},
    "paths": {
        "/r81/orders/{id}": {"get": {
            "operationId": "getOrder", "summary": "read one order",
            "responses": {"200": {"description": "ok", "content": {
                "application/json": {"schema": {"type": "object", "properties": {
                    "orderId": {"type": "string"}}}}}}}}},
    },
}
# v2 adds a second endpoint so the compare drawer renders a real diff.
_V2 = json.loads(json.dumps(_V1))
_V2["info"]["version"] = "1.1.0"
_V2["paths"]["/r81/orders"] = {"post": {
    "operationId": "createOrder", "summary": "create one order",
    "responses": {"201": {"description": "created"}}}}


def _ok(response):
    assert response.status_code == 200, f"http {response.status_code}: {response.text[:300]}"
    body = response.json()
    assert str(body.get("code")) == "0", f"business refusal: {response.text[:300]}"
    return body.get("data")


def _upload(api_client, pid, name, contract):
    return _ok(httpx.post(
        f"{API_BASE}/api-specs", headers=api_client.headers,
        data={"projectId": str(pid), "name": name},
        files={"file": (f"{name}.json",
                        json.dumps(contract).encode(), "application/json")},
        timeout=60))


def test_r81_apinventory_doors_spectrum(page, collectors, api_client, uniq):
    suffix = uniq[:6]
    name = f"R81inv{suffix}"
    pid = None
    try:
        r = api_client.post("/projects", json={
            "name": f"R81 inventory {suffix}", "code": f"R81I{suffix}"})
        assert r.json().get("code") == "0", f"project creation failed: {r.text[:300]}"
        d = r.json()["data"]
        pid = d["id"] if isinstance(d, dict) else d

        _upload(api_client, pid, name, _V1)
        _upload(api_client, pid, name, _V2)

        inject_user_token(page, "admin", ADMIN_PASSWORD)
        page.goto(f"{BASE_URL}/#/api-inventory?projectId={pid}",
                  wait_until="domcontentloaded")
        page.reload(wait_until="domcontentloaded")
        expect(page.locator('[data-test="api-inventory-page"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)

        # ── Door 1: URL-pull dialog (never submitted, closed by its cancel) ──
        url_btn = page.locator('[data-test="api-inventory-url-btn"]')
        expect(url_btn).to_be_enabled(timeout=MOUNT_BUDGET_MS)
        click_after_mount(url_btn)
        url_dlg = page.locator('[data-test="api-inventory-url-dialog"]')
        expect(url_dlg).to_be_visible(timeout=MOUNT_BUDGET_MS)
        gauge1 = assert_dialog_zero_phantom_scrollbar(
            page, '[data-test="api-inventory-url-dialog"]')
        assert gauge1["kind"] == "dialog", f"unexpected door kind: {gauge1}"
        page.locator('[data-test="api-inventory-url-cancel"]').click()
        expect(url_dlg).not_to_be_visible()

        # ── Door 2: version-compare drawer on the seeded two-version chain ──
        page.locator('[data-test="api-inventory-filter-spec"]').click()
        option = page.locator(".el-select-dropdown__item", has_text=name).first
        expect(option).to_be_visible(timeout=MOUNT_BUDGET_MS)
        option.click()
        compare_btn = page.locator('[data-test="api-inventory-compare-btn"]')
        expect(compare_btn).to_be_enabled(timeout=MOUNT_BUDGET_MS)
        compare_btn.click()
        cmp_drw = page.locator('[data-test="api-inventory-compare-drawer"]')
        expect(cmp_drw).to_be_visible(timeout=MOUNT_BUDGET_MS)
        # Real diff content must be on screen before measuring (the drawer
        # branch of the gauge judges the body as rendered, not as planned).
        expect(page.locator('[data-test="api-inventory-compare-counts"]')
               ).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(page.locator('[data-test="api-inventory-compare-added-row"]')
               ).to_have_count(1, timeout=MOUNT_BUDGET_MS)
        gauge2 = assert_dialog_zero_phantom_scrollbar(
            page, '[data-test="api-inventory-compare-drawer"]')
        assert gauge2["kind"] == "drawer", f"unexpected door kind: {gauge2}"
        page.keyboard.press("Escape")
        expect(cmp_drw).to_be_hidden(timeout=5000)

        assert_no_errors(collectors, "R81 api-inventory doors")
    finally:
        if pid is not None:
            api_client.delete(f"/projects/{pid}")
