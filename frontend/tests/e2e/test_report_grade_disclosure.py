"""Report-drawer evidence-grade disclosure spectrum.

Feeds a real plan dataset whose cases sit on every point of the 0..3 axis
(tp_test_case.evidence_grade), generates the report through the live admin
API, then reconciles the drawer chips cell-by-cell against the same payload
the server just produced. The second case replays a report row persisted
before the axis existed: its stored wording must survive with grade=null
instead of the recomputed axis overwriting history.

Runs against real services on this chain's slot; no mocks (R3/R70).
"""
from playwright.sync_api import expect

from conftest import (
    BASE_URL,
    MOUNT_BUDGET_MS,
    add_member,
    assert_no_errors,
    click_after_mount,
    mk_tester,
    sql_query,
)

# Five cases spread over the axis: grade 0 once, 1 twice, 2 once, 3 once.
GRADES = [0, 1, 1, 2, 3]
EXPECTED_COUNTS = [1, 2, 1, 1]


def _mk_dataset(api, tag):
    """Project + plan + five cases pinned to every grade, assigned for real."""
    r = api.post("/projects", json={"name": f"报告分级披露项目{tag}", "code": f"GDR{tag[:6]}"})
    assert r.json().get("code") == "0", f"建项目失败: {r.text[:300]}"
    pid = r.json()["data"]

    # Plans require at least one execution environment (batching dimension);
    # the disclosure spectrum never runs, so a single env row satisfies it.
    r = api.post(f"/projects/{pid}/envs", json={
        "name": f"分级披露环境{tag[:6]}", "envType": 2, "baseUrl": f"https://gdr-{tag[:6]}.tp-local.test"})
    assert r.json().get("code") == "0", f"建环境失败: {r.text[:300]}"
    env_id = r.json()["data"]

    case_ids = []
    for i, grade in enumerate(GRADES):
        r = api.post("/cases", json={
            "projectId": pid, "title": f"分级用例{i}{tag[:6]}", "precondition": "无",
            "expectedResult": "符合预期", "priority": 1, "confidence": 2,
            "endType": "web", "status": 3, "phase": 3,
            "steps": [{"stepNo": 1, "description": "步骤", "isAssert": 1}]})
        assert r.json().get("code") == "0", f"建用例失败: {r.text[:300]}"
        cid = r.json()["data"]["id"]
        # The grade axis is a stored dimension seeded straight onto the row the
        # report counts (same channel as the coverage-matrix spectrum).
        sql_query(f"UPDATE tp_test_case SET evidence_grade = {grade} WHERE id = {cid}")
        case_ids.append(cid)

    r = api.post("/plans", json={
        "projectId": pid, "name": f"分级披露计划{tag[:6]}", "targetVersion": "v9.4.0",
        "envIds": [env_id],
        "caseScope": {"phases": [3], "priorities": [0, 1], "keyword": None, "tagIds": []},
        "entryCriteria": {"requireSmokePass": False},
        "exitCriteria": {"minPassRate": 0.9, "noOpenDefects": False},
        "planStart": "2026-09-01", "planEnd": "2026-09-10"})
    assert r.json().get("code") == "0", f"建计划失败: {r.text[:300]}"
    plan_id = r.json()["data"]["id"]

    tester, _ = mk_tester(api, tag, prefix="gdr")
    add_member(api, pid, tester)
    r = api.post(f"/plans/{plan_id}/assign", json={"caseIds": case_ids, "assigneeId": tester})
    assert r.json().get("code") == "0", f"分配失败: {r.text[:300]}"
    return pid, plan_id


def _generate(api, pid, plan_id):
    r = api.post("/reports/generate", json={
        "projectId": pid, "rangeType": 1, "planId": plan_id, "title": None})
    assert r.json().get("code") == "0", f"生成报告失败: {r.text[:300]}"
    return r.json()["data"]["id"]


def _open_drawer(page, api, pid, report_id):
    """Deep-link the report list onto this project and open the row's drawer."""
    from conftest import ADMIN_PASSWORD, api_login
    token = api_login("admin", ADMIN_PASSWORD)
    page.goto(f"{BASE_URL}/#/login", wait_until="domcontentloaded")
    page.evaluate(
        "() => { localStorage.setItem('tp_access_token', '%s');"
        "localStorage.setItem('tp_onboarding_dismissed', '1') }" % token)
    page.goto(f"{BASE_URL}/#/test-report?projectId={pid}", wait_until="domcontentloaded")
    expect(page.locator('[data-test="test-report-page"]')).to_be_visible(timeout=15000)
    click_after_mount(page.locator('[data-test="report-title-link"]').first)
    expect(page.locator('[data-test="report-detail-drawer"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)


def test_report_drawer_grade_axis_matches_payload(logged_in, collectors, api_client, uniq):
    """Every drawer chip must show exactly the payload's bucket: the numeric
    axis is fixed 0..3 zero-filled and its counts sum to the in-scope cases."""
    page = logged_in
    pid, plan_id = _mk_dataset(api_client, uniq)
    rid = None
    try:
        rid = _generate(api_client, pid, plan_id)
        d = api_client.get(f"/reports/{rid}").json()["data"]
        axis = d["byEvidenceGrade"]
        assert [x["grade"] for x in axis] == [0, 1, 2, 3], f"分级轴必须固定 0..3 补零: {axis}"
        assert [x["count"] for x in axis] == EXPECTED_COUNTS, f"分级计数与夹具不符: {axis}"
        assert sum(x["count"] for x in axis) == len(GRADES), f"分级和应等于范围内用例数: {axis}"

        _open_drawer(page, api_client, pid, rid)
        strip = page.locator('[data-test="report-grade-distribution"]')
        expect(strip).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(strip.locator('[data-test^="report-grade-chip-"]')).to_have_count(4)
        for bucket in axis:
            chip = strip.locator(f'[data-test="report-grade-chip-{bucket["grade"]}"]')
            expect(chip).to_be_visible(timeout=5000)
            expect(chip).to_contain_text(str(bucket["count"]), timeout=5000)
            text = chip.inner_text()
            assert text.replace(str(bucket["count"]), "").strip(), \
                f"分级格 {bucket['grade']} 应有标签文案,实际 {text!r}"
        assert_no_errors(collectors, "报告抽屉分级披露逐格对账")
    finally:
        if rid is not None:
            sql_query(f"DELETE FROM tp_test_report WHERE id = {rid}")
        api_client.delete(f"/projects/{pid}")


def test_report_drawer_legacy_row_replays_stored_wording(logged_in, collectors, api_client, uniq):
    """A report persisted before the axis existed must replay its stored
    wording with grade=null — recomputing history into the axis is a lie."""
    page = logged_in
    pid, plan_id = _mk_dataset(api_client, uniq)
    rid = None
    legacy_label = "分级轴上线前的存量文案"
    try:
        rid = _generate(api_client, pid, plan_id)
        sql_query(
            "UPDATE tp_test_report SET report_json = jsonb_set(report_json::jsonb,"
            " '{byEvidenceGrade}',"
            " '[{\"label\":\"%s\",\"count\":9,\"grade\":null}]'::jsonb)::text"
            " WHERE id = %s" % (legacy_label, rid))
        d = api_client.get(f"/reports/{rid}").json()["data"]
        replayed = d["byEvidenceGrade"]
        assert len(replayed) == 1 and replayed[0]["grade"] is None \
            and replayed[0]["label"] == legacy_label and replayed[0]["count"] == 9, \
            f"存量快照应原样回放 null 档: {replayed}"

        _open_drawer(page, api_client, pid, rid)
        chip = page.locator('[data-test="report-grade-chip-legacy"]')
        expect(chip).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(chip).to_contain_text(legacy_label, timeout=5000)
        expect(chip).to_contain_text("9", timeout=5000)
        assert_no_errors(collectors, "报告抽屉存量文案回放")
    finally:
        if rid is not None:
            sql_query(f"DELETE FROM tp_test_report WHERE id = {rid}")
        api_client.delete(f"/projects/{pid}")
