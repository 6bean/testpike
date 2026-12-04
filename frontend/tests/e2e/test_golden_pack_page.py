
import hashlib
import json
import re
import uuid

import pytest
from conftest import assert_no_errors, inject_token, sql_query
from dialog_geom import assert_dialog_zero_phantom_scrollbar
from playwright.sync_api import expect
from r81_doors_shared import open_page

pytestmark = pytest.mark.timeout(600)

NS = f"gpk-e2e-{uuid.uuid4().hex[:6]}"
PAGE_ROWS = 34


def _scalar(q: str) -> str:
    return sql_query(q).strip().splitlines()[0].strip()


def _digest(i: int) -> str:
    return hashlib.sha256(f"{NS}.{i}".encode()).hexdigest()


def _seed(project_id: int) -> dict:
    for i in range(PAGE_ROWS):
        name = f"{NS}-alpha" if i % 2 == 0 else f"{NS}-beta"
        version = i // 2 + 1
        sql_query(
            "INSERT INTO tp_ai_golden_pack (project_id, pack_name, pack_version, "
            "snapshot_digest, requirement_total, case_total, material_document_total, "
            f"note) VALUES ({project_id}, '{name}', {version}, '{_digest(i)}', "
            f"{3 + i % 5}, {7 + i % 9}, {i % 3}, '{NS} 预置基线')"
        )
    req_a = _scalar(
        "INSERT INTO tp_requirement (project_id, title) VALUES "
        f"({project_id}, '{NS} 需求点甲：会话过期前自动续期') RETURNING id")
    req_b = _scalar(
        "INSERT INTO tp_requirement (project_id, title) VALUES "
        f"({project_id}, '{NS} 需求点乙：导出账单核对金额字段') RETURNING id")
    case_a = _scalar(
        "INSERT INTO tp_test_case (project_id, case_no, title) VALUES "
        f"({project_id}, '{NS}-C1', '{NS} 用例：token 到期前无感续登') RETURNING id")
    case_b = _scalar(
        "INSERT INTO tp_test_case (project_id, case_no, title) VALUES "
        f"({project_id}, '{NS}-C2', '{NS} 用例：90 天订单导出金额核对') RETURNING id")
    return {"reqs": [req_a, req_b], "cases": [case_a, case_b]}


def _cleanup(project_id: int) -> None:
    sql_query(
        "DELETE FROM tp_ai_golden_pack_item WHERE pack_id IN "
        f"(SELECT id FROM tp_ai_golden_pack WHERE project_id = {project_id})")
    sql_query(f"DELETE FROM tp_ai_golden_pack WHERE project_id = {project_id}")
    sql_query(f"DELETE FROM tp_requirement WHERE project_id = {project_id}")
    sql_query(f"DELETE FROM tp_test_case WHERE project_id = {project_id}")
    sql_query(f"DELETE FROM tp_user_project WHERE project_id = {project_id}")
    sql_query(f"DELETE FROM tp_project WHERE id = {project_id}")


def _rows(page):
    return page.locator("[data-test='golden-pack-table'] .el-table__body-wrapper tbody tr.el-table__row")


def test_golden_pack_page_journey(page, collectors, api_client):
    # The project goes through the real API door, not a bare SQL insert: the
    # create path writes the creator's tp_user_project row, and only projects
    # inside that membership snapshot reach the /users/me visible segment. A
    # SQL-only head falls back to the top-bar project and renders an empty
    # ledger, so the 34 seeded rows never paint (r14 red, fixture defect not
    # product defect).
    r = api_client.post("/projects", json={
        "name": f"{NS} project", "code": NS[:18].lower()})
    assert r.json().get("code") == "0", f"project creation failed: {r.text[:300]}"
    d = r.json()["data"]
    project_id = int(d["id"] if isinstance(d, dict) else d)
    _seed(project_id)
    try:
        inject_token(page)
        base = page.url.split("#")[0]
        origin = base.rstrip("/").split("//")[-1]
        page.context.grant_permissions(["clipboard-read", "clipboard-write"],
                                       origin=f"http://{origin}")

        # open_page absorbs the first-nav session-restore race (cold budget
        # 8s + deterministic re-navigation at 15s, R40 single source).
        open_page(page, f"judge/golden-packs?projectId={project_id}",
                  "golden-pack-page")

        # Worst scale: 34 seeded rows render on the fixed 50-row page.
        expect(_rows(page)).to_have_count(PAGE_ROWS)

        # Name filter narrows to the alpha half and the state travels in the URL.
        page.fill("[data-test='golden-pack-name-input']", f"{NS}-alpha")
        page.click("[data-test='golden-pack-query']")
        expect(_rows(page)).to_have_count(PAGE_ROWS // 2)
        expect(page).to_have_url(re.compile("[?&]pack="))

        # Digest cell is truncated on screen; the copy door moves the full
        # 64-char fingerprint into the clipboard.
        first_digest = _rows(page).first.locator("[data-test='golden-pack-digest']").inner_text()
        assert len(first_digest.replace("…", "").strip()) == 12
        page.locator("[data-test='golden-pack-digest']").first.scroll_into_view_if_needed()
        _rows(page).first.locator("[data-test='golden-pack-digest-copy']").click()
        expect(page.locator(".el-message").last).to_be_visible()
        clipboard = page.evaluate("() => navigator.clipboard.readText()")
        assert clipboard in {d for d in (_digest(i) for i in range(PAGE_ROWS))}
        # Truncated cell must echo the full fingerprint on hover (native title),
        # so the visible 12-char prefix is never the only readable form.
        hover_title = page.locator("[data-test='golden-pack-digest']").first.get_attribute("title")
        assert hover_title in {d for d in (_digest(i) for i in range(PAGE_ROWS))}

        # Real build door: admin -> core, append-only across two builds.
        page.fill("[data-test='golden-pack-name-input']", "")
        page.click("[data-test='golden-pack-query']")
        expect(_rows(page)).to_have_count(PAGE_ROWS)
        page.click("[data-test='golden-pack-build']")
        dialog = page.locator("[data-test='golden-pack-build-dialog']")
        expect(dialog).to_be_visible()
        # R81 door repayment : the build form is a short two-field
        # dialog — a scrollbar below the cap is the phantom form.
        assert_dialog_zero_phantom_scrollbar(page, '[data-test="golden-pack-build-dialog"]')
        expect(dialog.locator("[data-test='golden-pack-owner-echo']")).to_contain_text(f"{NS} project")
        page.fill("[data-test='golden-pack-form-name']", f"{NS}-built")
        page.click("[data-test='golden-pack-form-submit']")
        expect(page.locator(".el-message").last).to_contain_text("已固化为版本 v1")

        page.fill("[data-test='golden-pack-name-input']", f"{NS}-built")
        page.click("[data-test='golden-pack-query']")
        expect(_rows(page)).to_have_count(1)
        built = _rows(page).first.inner_text()
        assert "2" in built  # requirement_total from the two live entries
        assert "v1" in built or built.count("1") >= 1

        page.click("[data-test='golden-pack-build']")
        page.fill("[data-test='golden-pack-form-name']", f"{NS}-built")
        page.click("[data-test='golden-pack-form-submit']")
        expect(page.locator(".el-message").last).to_contain_text("已固化为版本 v2")
        # Ledger rows are version-granular (the table's version column exists
        # precisely because rebuilding a name appends a row, header note above):
        # after two builds the exact-name filter shows both versions, newest first.
        expect(_rows(page)).to_have_count(2)
        assert "v2" in _rows(page).first.inner_text()  # ORDER BY pack_version DESC

        # Reload proves the append-only ledger landed in the database.
        page.goto(f"{base}#/judge/golden-packs?projectId={project_id}&pack={NS}-built&page=1",
                  wait_until="domcontentloaded")
        expect(_rows(page)).to_have_count(2)
        versions = json.loads(
            sql_query(
                "SELECT json_agg(pack_version ORDER BY pack_version) FROM tp_ai_golden_pack "
                f"WHERE project_id = {project_id} AND pack_name = '{NS}-built'").replace("\n", ""))
        assert versions == [1, 2]

        assert_no_errors(collectors, "golden pack page journey")
    finally:
        _cleanup(project_id)
