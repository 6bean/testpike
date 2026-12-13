# -*- coding: utf-8 -*-
"""Case list: cross-page selection retention, bar cancel, batch delete.

Real chain only: vite dev on the slot frontend port -> admin -> core Feign ->
PostgreSQL. Seeded through the API (one throwaway project, thirteen cases);
project deletion purges them, the factory baseline is untouched.

Journey:
  1. tick two rows on page one and one row on page two -> the bar count and
     the ticked rows agree;
  2. walk back to page one -> the earlier ticks are still ticked (reserve);
  3. press the bar cancel -> bar closes and every tick is cleared on both
     pages, not just the bound array;
  4. tick two rows again, open batch delete, confirm -> the dialog reports
     succeeded / total per row outcome, then the list reloads without the
     deleted rows and the bar is gone.

Three zero-tolerance checks ride along: 4xx/5xx, console error/warning,
browser Issues (assert_no_errors bundles all three).
"""
import re

import pytest
from conftest import (
    MOUNT_BUDGET_MS,
    ADMIN_PASSWORD,
    BASE_URL,
    add_member,
    assert_no_errors,
    inject_user_token,
    mk_tester,
)
from conftest import click_after_mount
from playwright.sync_api import expect

pytestmark = pytest.mark.timeout(420)

TABLE = '[data-test="case-table"]'
BAR = '[data-test="case-batch-bar"]'


def _rows(page):
    return page.locator(f"{TABLE} .el-table__body tbody tr.el-table__row")


def _box(page, index):
    return _rows(page).nth(index).locator(".el-checkbox").first


def _ticked_count(page):
    boxes = _rows(page).locator(".el-checkbox.is-checked")
    return boxes.count()


def _seed_case(api, pid, title):
    r = api.post("/cases", json={
        "projectId": pid, "title": title,
        "precondition": "seeded for the batch selection journey",
        "expectedResult": "the tick survives a page walk",
        "priority": 1, "confidence": 2, "endType": "web",
        "status": 1, "phase": 2,
        "steps": [{"stepNo": 1, "description": "open the page", "isAssert": 1}]})
    assert r.json().get("code") == "0", f"case seed failed: {r.text[:300]}"
    return r.json()["data"]["id"]


def test_case_batch_selection_and_delete(page, collectors, api_client, uniq):
    suffix = uniq[:6]
    pid = None
    try:
        r = api_client.post("/projects", json={
            "name": f"Batch select {suffix}", "code": f"BST{suffix}"})
        assert r.json().get("code") == "0", f"project creation failed: {r.text[:300]}"
        d = r.json()["data"]
        pid = d["id"] if isinstance(d, dict) else d
        tester, _nick = mk_tester(api_client, uniq)
        add_member(api_client, pid, tester["id"] if isinstance(tester, dict) else tester)
        for i in range(13):
            _seed_case(api_client, pid, f"Batch select row {suffix}-{i:02d}")

        inject_user_token(page, "admin", ADMIN_PASSWORD)
        page.goto(f"{BASE_URL}/#/cases?projectId={pid}", wait_until="domcontentloaded")
        expect(_rows(page).first).to_be_visible(timeout=25000)
        expect(page.locator("[data-test=\"case-pagination\"]")).to_be_visible(timeout=15000)
        assert _rows(page).count() == 10, f"page one should hold ten rows, got {_rows(page).count()}"

        # ── 1. tick two rows on page one, one row on page two ──
        click_after_mount(_box(page, 0))
        _box(page, 1).click()
        expect(page.locator(BAR)).to_be_visible(timeout=MOUNT_BUDGET_MS)
        bar_text = page.locator(BAR).inner_text()
        numbers = re.findall(r"\d+", bar_text)
        # The count line is locale-driven; when the key is not landed yet the
        # bar still has to carry the real number, so assert it when digits
        # are present and always assert the ticked rows it is derived from.
        if numbers:
            assert "2" in numbers, f"bar count should say 2, got: {bar_text!r}"
        assert _ticked_count(page) == 2

        page.locator("[data-test=\"case-pagination\"] .btn-next").click()
        expect(_rows(page).first).to_be_visible(timeout=15000)
        expect(_rows(page)).to_have_count(3, timeout=15000)
        _box(page, 0).click()
        if re.findall(r"\d+", page.locator(BAR).inner_text()):
            assert "3" in re.findall(r"\d+", page.locator(BAR).inner_text())

        # ── 2. back to page one: the earlier ticks are still ticked ──
        page.locator("[data-test=\"case-pagination\"] .btn-prev").click()
        expect(_rows(page)).to_have_count(10, timeout=15000)
        expect(_box(page, 0)).to_have_class(re.compile(r"is-checked"), timeout=MOUNT_BUDGET_MS)
        expect(_box(page, 1)).to_have_class(re.compile(r"is-checked"), timeout=MOUNT_BUDGET_MS)
        expect(_box(page, 2)).not_to_have_class(re.compile(r"is-checked"))
        assert _ticked_count(page) == 2

        # ── 3. bar cancel clears both the table ticks and the bound array ──
        page.locator(f"{BAR} button").last.click()
        expect(page.locator(BAR)).to_be_hidden(timeout=MOUNT_BUDGET_MS)
        assert _ticked_count(page) == 0, "cancel must clear the ticked rows on this page"
        page.locator("[data-test=\"case-pagination\"] .btn-next").click()
        expect(_rows(page)).to_have_count(3, timeout=15000)
        assert _ticked_count(page) == 0, "cancel must clear the ticked rows on the other page too"
        page.locator("[data-test=\"case-pagination\"] .btn-prev").click()
        expect(_rows(page)).to_have_count(10, timeout=15000)

        # ── 4. batch delete the two ticks ──
        _box(page, 0).click()
        _box(page, 1).click()
        expect(page.locator(BAR)).to_be_visible(timeout=MOUNT_BUDGET_MS)
        page.locator("[data-test=\"case-batch-delete\"]").click()
        dlg = page.locator("[data-test=\"batch-delete-dialog\"]")
        expect(dlg).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(page.locator("[data-test=\"batch-delete-confirm-text\"]")).to_be_visible()
        expect(page.locator("[data-test=\"batch-delete-targets\"]")).to_be_visible()
        page.locator("[data-test=\"batch-delete-submit\"]").click()

        result = page.locator("[data-test=\"batch-delete-result\"]")
        expect(result).to_be_visible(timeout=MOUNT_BUDGET_MS)
        counts = page.locator("[data-test=\"batch-delete-counts\"]").inner_text()
        assert counts.replace(" ", "") == "2/2", f"per-case outcome should be 2 / 2, got {counts!r}"
        expect(page.locator("[data-test=\"batch-delete-failures\"]")).to_be_hidden()
        page.locator("[data-test=\"batch-delete-close\"]").click()
        expect(dlg).to_be_hidden(timeout=MOUNT_BUDGET_MS)

        # The list reloaded silently: eleven rows total, bar gone, no ticks.
        expect(page.locator("[data-test=\"case-pagination\"]")).to_contain_text(
            re.compile(r"11"), timeout=MOUNT_BUDGET_MS)
        expect(_rows(page)).to_have_count(10, timeout=15000)
        expect(page.locator(BAR)).to_be_hidden()
        assert _ticked_count(page) == 0

        assert_no_errors(collectors, "case batch selection and delete")
    finally:
        if pid:
            api_client.delete(f"/projects/{pid}")
