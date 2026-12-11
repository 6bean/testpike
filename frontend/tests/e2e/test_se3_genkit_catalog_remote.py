"""SE-3 acceptance: the generator catalog pickers narrow on the server.

Two doors open the same generator registry: the tool form function dropdown
and the script-tree step reference picker. Both used to ship the whole catalog
to the browser on open, so a registry that keeps growing would fill the
dropdown every time. They now forward the typed keyword to the server and
replace the option list with the narrowed page, while an already picked row
keeps its hint even after a narrower keyword drops it from the page.

Journeys:
  * tool form: open create dialog -> exec kind = generator -> open the
    function dropdown (full page) -> type "base64" -> the response payload and
    the rendered options both narrow to the encoding family -> pick one row ->
    type "md5" -> options narrow to one row and the picked row hint stays.
  * script tree: seed one case with an input step -> open the tree dialog ->
    select the step -> type "base64" in the generator reference picker -> the
    response payload and the rendered options both narrow.

Every assertion anchors on data-test attributes or on the network payload, so
the spec stays locale-proof. Fixtures are seeded through the API with a unique
suffix and purged by id in finally.
"""
import json

import httpx
import pytest
from playwright.sync_api import expect

from conftest import (
    MOUNT_BUDGET_MS,
    BASE_URL,
    assert_no_errors,
    assert_no_browser_issues,
    click_after_mount,
    core_base_url,
    sql_query,
)

pytestmark = pytest.mark.timeout(900)

BASE = BASE_URL
# Core addressing comes from the conftest chain-slot single source; the
# previous local env key was never exported and fell back to the main-slot
# port, so a slot run seeded scripts against the wrong database.
CORE = core_base_url()

BASE64_NAMES = {"base64Encode", "base64Decode"}


def _api_ok(r):
    assert r.status_code == 200 and str(r.json().get("code")) == "0", f"API failure: {r.text[:300]}"
    return r.json()["data"]


def _pick_visible_dropdown(page, popper_class: str):
    return page.locator(f".{popper_class}:visible")


def _function_names(payload):
    return [f["name"] for g in payload for f in g.get("functions", [])]


def test_tool_form_function_dropdown_narrows_on_server(logged_in, collectors):
    page = logged_in
    page.goto(f"{BASE}/#/tools", wait_until="domcontentloaded")
    click_after_mount(page.locator('[data-test="tool-create-btn"]'))
    dialog = page.locator('[data-test="tool-form-dialog"]')
    expect(dialog).to_be_visible(timeout=MOUNT_BUDGET_MS)
    dialog.locator('[data-test="tool-form-name"]').fill("genkit-picker-probe")

    dialog.locator('[data-test="tool-form-type"]').click()
    _pick_visible_dropdown(page, "tp-tool-form-type-popper").locator(
        ".el-select-dropdown__item"
    ).last.click()

    dialog.locator('[data-test="tool-form-exec-kind"]').click()
    exec_pop = _pick_visible_dropdown(page, "tp-tool-form-execkind-popper")
    exec_pop.locator(".el-select-dropdown__item").last.click()

    fn_select = dialog.locator('[data-test="tool-form-genkit-fn"]')
    expect(fn_select).to_be_visible(timeout=5000)
    fn_select.click()
    fn_popper = _pick_visible_dropdown(page, "tp-tool-form-genkit-fn-popper")
    full_items = fn_popper.locator(".el-select-dropdown__item")
    expect(full_items.first).to_be_visible(timeout=MOUNT_BUDGET_MS)
    assert full_items.count() >= 10, f"open-time page should hold the registry slice, got {full_items.count()}"

    with page.expect_response(
        lambda r: "genkit-catalog" in r.url and "keyword=base64" in r.url, timeout=15000
    ) as narrowed:
        fn_select.locator("input").fill("base64")
    payload = narrowed.value.json()["data"]
    assert set(_function_names(payload)) == BASE64_NAMES, f"server payload not narrowed: {payload}"

    expect(fn_popper.locator(".el-select-dropdown__item")).to_have_count(2, timeout=MOUNT_BUDGET_MS)
    expect(fn_popper.get_by_text("base64Encode", exact=True)).to_be_visible()
    expect(fn_popper.get_by_text("base64Decode", exact=True)).to_be_visible()

    fn_popper.get_by_text("base64Encode", exact=True).click()
    hint = dialog.locator('[data-test="tool-form-genkit-hint"]')
    expect(hint).to_be_visible(timeout=5000)
    hint_text = hint.inner_text()
    assert hint_text.strip(), "picked row must carry a parameter hint"

    fn_select.click()
    with page.expect_response(
        lambda r: "genkit-catalog" in r.url and "keyword=md5" in r.url, timeout=15000
    ) as re_narrowed:
        fn_select.locator("input").fill("md5")
    payload = re_narrowed.value.json()["data"]
    assert _function_names(payload) == ["md5"], f"second keyword payload wrong: {payload}"
    expect(_pick_visible_dropdown(page, "tp-tool-form-genkit-fn-popper")
           .locator(".el-select-dropdown__item")).to_have_count(1, timeout=MOUNT_BUDGET_MS)
    expect(hint).to_be_visible()
    assert hint.inner_text() == hint_text, "picked row hint must survive a narrower keyword"

    assert_no_errors(collectors, "tool form generator picker narrowing")
    assert_no_browser_issues(collectors["browser_issues"], "tool form generator picker narrowing")


def test_step_tree_generator_picker_narrows_on_server(logged_in, api_client, collectors, uniq):
    page = logged_in
    pid = _api_ok(api_client.post("/projects", json={"name": f"SE3Gen{uniq}", "code": f"SE3G{uniq[:6]}"}))
    try:
        case = _api_ok(api_client.post("/cases", json={
            "projectId": pid,
            "title": f"SE3 generator picker {uniq}",
            "precondition": "none",
            "expectedResult": "generator reference insertable",
            "priority": 1, "confidence": 1, "endType": "web", "status": 1,
            "steps": [{"stepNo": 1, "description": "open page", "isAssert": 0}],
        }))
        case_id = case["id"]
        doc = {
            "version": "v2", "caseId": case_id, "title": "genkit picker scenario", "endType": "web",
            "steps": [
                {"stepId": 1, "action": "goto", "url": "http://localhost:8899/search"},
                {"stepId": 2, "action": "input",
                 "target": {"text": "search-box", "chain": ["text"]}, "value": "init"},
            ],
            "env": {"ENV": "dev"},
        }
        r = httpx.post(f"{CORE}/internal/scripts", timeout=30,
                       json={"caseId": case_id, "schemaVersion": "v2",
                             "actionJson": json.dumps(doc, ensure_ascii=False), "generatedBy": 1})
        assert r.status_code == 200 and r.json().get("code") == "0", f"script seed failed: {r.text[:200]}"

        page.goto(f"{BASE}/#/cases/{case_id}", wait_until="domcontentloaded")
        click_after_mount(page.locator('[data-test="detail-script-tree-edit"]'))
        dialog = page.locator('[data-test="step-tree-dialog"]')
        expect(dialog).to_be_visible(timeout=MOUNT_BUDGET_MS)
        rows = dialog.locator('[data-test^="step-tree-row-"]')
        expect(rows).to_have_count(2, timeout=15000)

        rows.nth(1).click()
        gen_ref = dialog.locator('[data-test="step-tree-gen-ref"]')
        expect(gen_ref).to_be_visible(timeout=MOUNT_BUDGET_MS)
        gen_ref.locator(".el-select").scroll_into_view_if_needed()
        gen_ref.locator(".el-select").click()
        dropdown = page.locator(".el-select-dropdown:visible").last
        expect(dropdown.locator(".el-select-dropdown__item").first).to_be_visible(timeout=MOUNT_BUDGET_MS)
        assert dropdown.locator(".el-select-dropdown__item").count() >= 10, \
            "open-time page should hold the registry slice"

        with page.expect_response(
            lambda r: "genkit-catalog" in r.url and "keyword=base64" in r.url, timeout=15000
        ) as narrowed:
            gen_ref.locator("input").fill("base64")
        payload = narrowed.value.json()["data"]
        assert set(_function_names(payload)) == BASE64_NAMES, f"server payload not narrowed: {payload}"
        dropdown = page.locator(".el-select-dropdown:visible").last
        expect(dropdown.locator(".el-select-dropdown__item")).to_have_count(2, timeout=MOUNT_BUDGET_MS)
        expect(dropdown.get_by_text("base64Encode", exact=True)).to_be_visible(timeout=MOUNT_BUDGET_MS)

        assert_no_errors(collectors, "step tree generator picker narrowing")
        assert_no_browser_issues(collectors["browser_issues"], "step tree generator picker narrowing")
    finally:
        api_client.delete(f"/projects/{pid}/purge?force=true")
        assert sql_query(f"SELECT count(*) FROM tp_test_case WHERE project_id = {pid}") == "0"
