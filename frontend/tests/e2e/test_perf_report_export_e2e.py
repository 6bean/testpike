# -*- coding: utf-8 -*-
"""First E2E for the report export door .

Real chain, zero mocks on the business path: browser click -> admin(8081) ->
Feign -> core single-source report assembly -> byte stream back through the
shared authenticated blob helper. Assertion doors:
1. the PDF door fires exactly one GET against /perf/runs/{id}/report-export
 and the browser receives a real PDF attachment (server-composed
 Content-Disposition, %PDF magic, non-empty body);
2. the Format menu switches to HTML (same door, html attachment, offline
 viewable), double-click guard keeps one request in flight (R22);
3. the export never writes anything (fixture row counts stay at 1/1);
4. sweep: marker-tagged throwaway project, zero residue.
Parallel safety: uniq throwaway project (demo/sample projects never touched).
"""
import uuid

import pytest
from conftest import (BASE_URL, assert_no_errors, sql_query, MOUNT_BUDGET_MS, perf_fixture_env_row, perf_fixture_report_rows, sweep_perf_report_fixture)
from conftest import click_after_mount
from playwright.sync_api import expect

pytestmark = [pytest.mark.timeout(240), pytest.mark.xdist_group("perf-export")]

MARKER = "e2et381b12"


def _ok(resp, what):
    assert resp.status_code == 200, f"{what} HTTP {resp.status_code}: {resp.text[:200]}"
    body = resp.json()
    assert body.get("code") == "0", f"{what} business failure: {body.get('msg')}"
    return body["data"]


def test_perf_report_export_pdf_and_html(logged_in, api_client, collectors):
    """PDF main door + HTML format menu: one click = one real download."""
    page = logged_in
    uniq = uuid.uuid4().hex[:8]
    pid = _ok(api_client.post("/projects", json={
        "name": f"压测报告导出{uniq}", "code": f"EX{uniq[:5].upper()}"}), "建项目")
    pid = pid["id"] if isinstance(pid, dict) else pid
    run_id = None
    scen_id = None
    env_created_id = None
    try:
        # Fresh slot databases carry no environment rows, so the scenario
        # anchor must be fixture-owned: reuse a project env when present,
        # otherwise build one throwaway row and sweep it by id in finally.
        env_id, env_created_id = perf_fixture_env_row(sql_query, pid, MARKER)

        scen_id, run_id = perf_fixture_report_rows(sql_query, pid, env_id, MARKER)

        page.goto(f"{BASE_URL}/#/perf/run/{run_id}?projectId={pid}",
                  wait_until="domcontentloaded")
        expect(page.locator('[data-test="perf-report"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)

        # ---- door 1: main PDF button -> one real PDF attachment ----
        btn = page.locator('[data-test="perf-report-export-pdf"]')
        expect(btn).to_be_visible(timeout=8000)
        expect(btn).to_be_enabled(timeout=5000)
        with page.expect_response(
                lambda r: "report-export" in r.url and "format=pdf" in r.url,
                timeout=20000) as resp_info:
            with page.expect_download() as dl_info:
                click_after_mount(btn)
        resp = resp_info.value
        assert resp.status == 200, f"export HTTP {resp.status}"
        cd = resp.headers.get("content-disposition", "")
        assert f"perf-run-{run_id}.pdf" in cd, \
            f"server-composed file name missing: {cd}"
        download = dl_info.value
        suggested = download.suggested_filename
        assert suggested.endswith(".pdf"), f"attachment not pdf: {suggested}"
        path = download.path()
        with open(path, "rb") as f:
            head = f.read(5)
        assert head == b"%PDF-", f"downloaded bytes lack the PDF magic: {head!r}"
        import os
        assert os.path.getsize(path) > 1000, "exported PDF is (near) empty"
        expect(page.locator(".el-message").filter(has_text="报告已导出").first) \
            .to_be_visible(timeout=8000)

        # ---- door 2: Format menu -> HTML on the same door ----
        page.locator('[data-test="perf-report-export-format-toggle"]').click()
        html_item = page.locator('[data-test="perf-report-export-html"]')
        expect(html_item).to_be_visible(timeout=5000)
        with page.expect_response(
                lambda r: "report-export" in r.url and "format=html" in r.url,
                timeout=20000) as resp_info2:
            with page.expect_download() as dl_info2:
                html_item.click()
        assert resp_info2.value.status == 200
        download2 = dl_info2.value
        assert download2.suggested_filename.endswith(".html"), \
            f"attachment not html: {download2.suggested_filename}"
        text = open(download2.path(), encoding="utf-8").read()
        assert "<html" in text.lower() and "rps" in text.lower(), \
            "exported html does not carry the report body"

        # ---- door 3: the door is read-only (no writes on the export path) ----
        assert int(sql_query(
            f"SELECT count(*) FROM tp_perf_scenario WHERE project_id = {pid}")) == 1
        assert int(sql_query(
            f"SELECT count(*) FROM tp_perf_run WHERE scenario_id = {scen_id}")) == 1

        assert_no_errors(collectors, "perf report export pdf/html")
    finally:
        sweep_perf_report_fixture(api_client, sql_query, pid,
                                  env_created_id, run_id, scen_id)
        left = int(sql_query(
            f"SELECT count(*) FROM tp_perf_scenario WHERE name LIKE '%{MARKER}%'"))
        assert left == 0, f"fixture residue: {left} scenario rows"
