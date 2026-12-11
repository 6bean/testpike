"""SE-3 acceptance: plan, batch and training-sample pickers search on the server.

Every write door here used to open on a capped first page (50 plans, 50 batches,
50 samples), so a row that sat further down the ledger could not be reached at
all. The three doors now forward the typed keyword to the server and replace
the option list with the narrowed page. This journey proves it in a real
browser: the target row is first proved absent from the open-time page, then
reached by typing.

Three doors:
  * defect create dialog — plan picker (single select');
  * evaluation-set write dialog — source batch picker;
  * the same dialog — training-sample multi select, where the already picked
    rows must survive a keyword change.
"""
import pytest
from playwright.sync_api import expect

from conftest import (
    MOUNT_BUDGET_MS,
    BASE_URL,
    assert_no_errors,
    assert_no_browser_issues,
    click_after_mount,
    sql_query,
)

pytestmark = pytest.mark.timeout(1800)

COUNT = 51
PAGE_SIZE = 50


def _mk_project(api, uniq: str) -> int:
    r = api.post("/projects", json={"name": f"SE3选项目{uniq}", "code": f"SE3SEL{uniq[:6].upper()}"})
    assert r.json().get("code") == "0", f"建项目失败: {r.text[:300]}"
    return r.json()["data"]


def _mk_env(api, pid: int, uniq: str) -> int:
    r = api.post(
        f"/projects/{pid}/envs",
        json={"name": f"SE3环境{uniq}", "envType": 2, "baseUrl": f"https://se3-{uniq}.tp-local.test"},
    )
    assert r.json().get("code") == "0", f"建环境失败: {r.text[:300]}"
    return r.json()["data"]


def _mk_case(api, pid: int, uniq: str) -> int:
    r = api.post(
        "/cases",
        json={
            "projectId": pid,
            "title": f"SE3样本用例{uniq}",
            "precondition": "无",
            "expectedResult": "符合预期",
            "priority": 1,
            "confidence": 2,
            "endType": "web",
            "status": 3,
            "phase": 1,
            "steps": [{"stepNo": 1, "description": "步骤", "isAssert": 1}],
        },
    )
    assert r.json().get("code") == "0", f"建用例失败: {r.text[:300]}"
    return r.json()["data"]["id"]


def _mk_plans(api, pid: int, env_id: int, uniq: str) -> list[str]:
    names = []
    for i in range(COUNT):
        name = f"SE3计划{i:02d}{uniq[:4]}"
        r = api.post(
            "/plans",
            json={
                "projectId": pid,
                "name": name,
                "targetVersion": "v1.0.0",
                "envIds": [env_id],
                "caseScope": {"phases": [1, 2, 3], "priorities": [0, 1], "keyword": None, "tagIds": []},
                "entryCriteria": {"requireSmokePass": False},
                "exitCriteria": {"minPassRate": 0.9, "noOpenDefects": False},
            },
        )
        assert r.json().get("code") == "0", f"建计划失败 #{i}: {r.text[:300]}"
        names.append(name)
    return names


def _mk_batches(api, pid: int, env_id: int, case_id: int, uniq: str) -> list[str]:
    names = []
    for i in range(COUNT):
        name = f"SE3批次{i:02d}{uniq[:4]}"
        r = api.post(
            "/batches",
            json={"projectId": pid, "name": name, "envId": env_id, "caseIds": [case_id]},
        )
        assert r.json().get("code") == "0", f"建批次失败 #{i}: {r.text[:300]}"
        names.append(name)
    return names


def _mk_samples(case_id: int, uniq: str) -> list[str]:
    """Training samples have no admin write API (the ai-service review chain is
    the only writer), so the ledger rows go in through the real slot database.
    Each row carries its own marker so the journey can name the oldest one,
    which sits outside the open-time page."""
    markers = []
    for i in range(COUNT):
        marker = f"SE3样本{i:02d}{uniq[:4]}"
        sql_query(
            "INSERT INTO tp_training_sample (case_id, sample_type, sample_json, source_version) "
            f"VALUES ({case_id}, '驳回', '{{\"note\": \"{marker}\"}}', 1)"
        )
        markers.append(marker)
    return markers


def _first_page_names(api, path: str, pid: int, key: str = "name") -> set[str]:
    r = api.get(path, params={"projectId": pid, "page": 1, "size": PAGE_SIZE})
    body = r.json()
    assert body.get("code") == "0", f"列表读取失败 {path}: {r.text[:300]}"
    data = body.get("data") or {}
    return {(row.get(key) or "") for row in (data.get("list") or [])}


def _target_outside_first_page(api, path: str, pid: int, names: list[str]) -> str:
    first = _first_page_names(api, path, pid)
    for name in names:
        if name not in first:
            return name
    raise AssertionError(f"{path} 第一页已含全部 {len(names)} 条，夹具无法证明服务端检索可达更后排")


def _open_select(page, select_locator):
    select_locator.click()
    input_box = select_locator.locator("input").first
    expect(input_box).to_be_visible(timeout=8000)
    return input_box


def _dropdown(page):
    return page.locator(".el-select-dropdown:visible").first


def _warm_page(page, url, root_selector):
    """Load a route once without assertions so its lazy chunk is compiled and cached."""
    page.goto(url, wait_until="domcontentloaded")
    expect(page.locator(root_selector)).to_be_visible(timeout=60000)


def _close_guarded_dialog(page, dialog):
    """Close a dirty dialog: the draft guard asks to discard before it closes."""
    dialog.locator(".el-dialog__headerbtn").first.click()
    confirm_box = page.locator(".el-message-box:visible")
    expect(confirm_box).to_be_visible(timeout=8000)
    confirm_box.locator(".el-message-box__btns .el-button--primary").click()
    expect(dialog).to_be_hidden(timeout=8000)


def test_plan_batch_and_sample_pickers_reach_rows_beyond_the_first_page(
    logged_in, collectors, api_client, uniq
):
    page = logged_in
    pid = _mk_project(api_client, uniq)
    env_id = _mk_env(api_client, pid, uniq)
    case_id = _mk_case(api_client, pid, uniq)
    plan_names = _mk_plans(api_client, pid, env_id, uniq)
    batch_names = _mk_batches(api_client, pid, env_id, case_id, uniq)
    sample_markers = _mk_samples(case_id, uniq)

    plan_target = _target_outside_first_page(api_client, "/plans", pid, plan_names)
    batch_target = _target_outside_first_page(api_client, "/batches", pid, batch_names)
    # Samples are ordered by id DESC on the server; the oldest marker is the one
    # the open-time page cannot hold.
    sample_target = sample_markers[0]

    try:
        # warm both routes first: first visit compiles lazy chunks (P16)
        _warm_page(page, f"{BASE_URL}/#/defects?projectId={pid}", '[data-test="defect-list-page"]')
        _warm_page(page, f"{BASE_URL}/#/judge/evalset?projectId={pid}", '[data-test="judge-evalset-page"]')

        # ---- door 1: defect create dialog, plan picker --------------------
        page.goto(f"{BASE_URL}/#/defects?projectId={pid}", wait_until="domcontentloaded")
        expect(page.locator('[data-test="defect-list-page"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
        click_after_mount(page.locator('[data-test="defect-create-btn"]'))
        dialog = page.locator('[data-test="defect-create-dialog"]')
        expect(dialog).to_be_visible(timeout=MOUNT_BUDGET_MS)

        plan_select = dialog.locator('[data-test="defect-form-plan"]')
        plan_input = _open_select(page, plan_select)
        dropdown = _dropdown(page)
        expect(dropdown.locator(".el-select-dropdown__item")).to_have_count(PAGE_SIZE, timeout=MOUNT_BUDGET_MS)
        expect(dropdown).not_to_contain_text(plan_target)

        plan_input.fill(plan_target)
        expect(dropdown).to_contain_text(plan_target, timeout=MOUNT_BUDGET_MS)
        dropdown.locator(".el-select-dropdown__item").filter(has_text=plan_target).first.click()
        expect(plan_select).to_contain_text(plan_target, timeout=8000)

        _close_guarded_dialog(page, dialog)

        # ---- door 2: evaluation-set write dialog, batch picker ------------
        page.goto(f"{BASE_URL}/#/judge/evalset?projectId={pid}", wait_until="domcontentloaded")
        expect(page.locator('[data-test="judge-evalset-page"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
        click_after_mount(page.locator('[data-test="evalset-promote-trigger"]'))
        page.locator('[data-test="evalset-batch-item"]').click()
        write_dialog = page.locator('[data-test="evalset-write-dialog"]')
        expect(write_dialog).to_be_visible(timeout=MOUNT_BUDGET_MS)

        batch_select = write_dialog.locator('[data-test="evalset-batch-select"]')
        batch_input = _open_select(page, batch_select)
        dropdown = _dropdown(page)
        expect(dropdown.locator(".el-select-dropdown__item")).to_have_count(PAGE_SIZE, timeout=MOUNT_BUDGET_MS)
        expect(dropdown).not_to_contain_text(batch_target)

        batch_input.fill(batch_target)
        expect(dropdown).to_contain_text(batch_target, timeout=MOUNT_BUDGET_MS)
        dropdown.locator(".el-select-dropdown__item").filter(has_text=batch_target).first.click()
        expect(batch_select).to_contain_text(batch_target, timeout=8000)

        write_dialog.locator(".el-dialog__headerbtn").first.click()
        expect(write_dialog).to_be_hidden(timeout=8000)

        # ---- door 3: same dialog, training-sample multi select ------------
        page.locator('[data-test="evalset-promote-trigger"]').click()
        page.locator('[data-test="evalset-training-item"]').click()
        expect(write_dialog).to_be_visible(timeout=MOUNT_BUDGET_MS)

        training_select = write_dialog.locator('[data-test="evalset-training-select"]')
        training_input = _open_select(page, training_select)
        dropdown = _dropdown(page)
        expect(dropdown.locator(".el-select-dropdown__item")).to_have_count(PAGE_SIZE, timeout=MOUNT_BUDGET_MS)
        expect(dropdown).not_to_contain_text(sample_target)

        training_input.fill(sample_target)
        expect(dropdown).to_contain_text(sample_target, timeout=MOUNT_BUDGET_MS)
        dropdown.locator(".el-select-dropdown__item").filter(has_text=sample_target).first.click()
        expect(training_select.locator(".el-tag").filter(has_text=sample_target)).to_have_count(
            1, timeout=8000
        )

        # Picking a second row under a different keyword must keep the first
        # label: a narrowed page never drops what the user already picked.
        second_marker = sample_markers[COUNT - 1]
        training_input.fill(second_marker)
        expect(dropdown).to_contain_text(second_marker, timeout=MOUNT_BUDGET_MS)
        dropdown.locator(".el-select-dropdown__item").filter(has_text=second_marker).first.click()
        expect(training_select.locator(".el-tag").filter(has_text=sample_target)).to_have_count(
            1, timeout=8000
        )
        expect(training_select.locator(".el-tag").filter(has_text=second_marker)).to_have_count(
            1, timeout=8000
        )

        assert_no_errors(collectors, "selector server search over the first page")
        assert_no_browser_issues(collectors.get("browser_issues", []), "selector server search over the first page")
    finally:
        try:
            sql_query(
                f"DELETE FROM tp_training_sample WHERE case_id = {case_id}"
            )
        finally:
            api_client.delete(f"/projects/{pid}")
