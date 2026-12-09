"""Case edit dialog vs. detail editor: full-field parity + persistence.

Locks the unification refactor against the reported drift:
- the list "Edit Case" dialog must render and persist every editable field
  the detail editor has (automation trio / mock binding / tags / assignee /
  full step editor) - the old dialog showed automation controls on edit and
  silently dropped them from the save payload;
- both surfaces keep identical visible label sets (one shared form, R40);
- the list dialog holds the review lock while open and releases it on close
  (cross-user acquire must be rejected in-session, accepted after close).
"""
import httpx
from playwright.sync_api import expect

from conftest import API_BASE, MOUNT_BUDGET_MS, api_login, assert_no_errors, inject_token, nav_to, row_cmd

PASSWORD = "Test@12345"  # standard E2E account password (same as n7 suite)


def _mk_project(api, uniq):
    r = api.post("/projects", json={"name": f"CEED_{uniq}", "code": f"CE{uniq.upper()}"})
    assert r.status_code == 200 and r.json().get("code") == "0", f"create project failed: {r.text[:300]}"
    return r.json()["data"]


def _mk_tag(api, pid, name):
    r = api.post("/tags", json={"projectId": pid, "name": name, "type": 4})
    assert r.status_code == 200 and r.json().get("code") == "0", f"create tag failed: {r.text[:300]}"
    return r.json()["data"]


def _mk_mp_profile(api, pid, uniq):
    """MP targets require a profile carrying projectPath (product gate
    appauto.envProfile.err.requiredForMp) - the dialog round-trip needs a
    real one to select."""
    r = api.post("/appauto/env-profiles", json={
        "projectId": pid, "name": f"CEED档案_{uniq}", "profileKind": "MP_DEVTOOLS",  # no-cjk-keep: business env-profile display name created via API, matched by its rendered text in the picker
        "payload": {"projectPath": f"/tmp/ceed-{uniq}"}})  # no-cjk-keep: business fixture data
    assert r.status_code == 200 and r.json().get("code") == "0", f"create profile failed: {r.text[:300]}"
    return r.json()["data"]


def _mk_tester(api, uniq):
    r = api.post("/users", json={
        "username": f"ceedt_{uniq}", "password": PASSWORD, "displayName": f"全字段测试员_{uniq}",  # no-cjk-keep: business display data under the Chinese UI
        "email": f"ceedt_{uniq}@test.local", "phone": "", "role": 1})
    assert r.status_code == 200 and r.json().get("code") == "0", f"create tester failed: {r.text[:300]}"
    return r.json()["data"]


def _go_cases(page, uniq):
    nav_to(page, "用例管理", "/cases", '[data-test="case-table"]', submenu="设计用例")  # no-cjk-keep: rendered Chinese menu is the navigation target
    page.locator("[data-test=project-ctx-select]").click()
    page.locator(".el-select-dropdown:visible .el-select-dropdown__item:visible").filter(has_text=f"CEED_{uniq}").first.click()
    expect(page.locator('[data-test="case-table"] tbody tr').first).to_be_visible(timeout=MOUNT_BUDGET_MS)


def _row_by_title(page, title):
    return page.locator('[data-test="case-table"] tbody tr').filter(has_text=title)


def _open_edit_dialog(page, title):
    row = _row_by_title(page, title)
    expect(row).to_be_visible(timeout=MOUNT_BUDGET_MS)
    row_cmd(page, row, "edit")
    expect(page.locator('[data-test="case-create-dialog"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
    return page.locator('[data-test="case-create-dialog"]')


def _dialog_labels(page):
    return sorted(x.strip() for x in page.locator('[data-test="case-create-dialog"] .el-form-item__label').all_inner_texts() if x.strip())


def _tester_client(username):
    token = api_login(username, PASSWORD)
    return httpx.Client(base_url=API_BASE, headers={"Authorization": f"Bearer {token}"}, timeout=10)


def test_dialog_edit_persists_every_field(page, collectors, api_client, uniq):
    api = api_client
    pid = _mk_project(api, uniq)
    tag = _mk_tag(api, pid, f"CEED标签_{uniq}")  # no-cjk-keep: business tag data
    prof = _mk_mp_profile(api, pid, uniq)
    uid = _mk_tester(api, uniq)
    r = api.post(f"/projects/{pid}/members", json={"userId": uid, "role": 2})
    assert r.json().get("code") == "0", f"add member failed: {r.text[:300]}"
    title = f"全字段编辑_{uniq}"  # no-cjk-keep: business case data
    new_title = f"全字段编辑改_{uniq}"  # no-cjk-keep: business case data
    r = api.post("/cases", json={
        "projectId": pid, "title": title, "precondition": "旧前置条件", "expectedResult": "旧预期",  # no-cjk-keep: business case data
        "priority": 1, "confidence": 2, "endType": "web",
        "steps": [{"stepNo": 1, "description": "旧动作", "isAssert": 0}]})  # no-cjk-keep: business step data
    assert r.json().get("code") == "0", f"create case failed: {r.text[:300]}"
    cid = r.json()["data"]["id"]
    tester_name = f"全字段测试员_{uniq}"  # no-cjk-keep: display name created at the user seed above, matched verbatim in the assignee dropdown
    try:
        inject_token(page)
        _go_cases(page, uniq)
        dialog = _open_edit_dialog(page, title)

        # Field-completeness on the live dialog: everything the detail editor
        # owns must be present here too.
        for anchor in ("case-create-automation-target", "case-create-mock-space-item",
                       "case-create-tags", "case-create-assignee", "case-create-steps",
                       "case-create-title", "case-create-precondition"):
            expect(dialog.locator(f'[data-test="{anchor}"]').first).to_be_visible(timeout=MOUNT_BUDGET_MS)

        # Automation trio round trip (the historical dead-write bug).
        grp = dialog.locator('[data-test="case-create-automation-target"]')
        grp.locator('label:has-text("小程序")').first.click()  # no-cjk-keep: rendered Chinese UI text is the click target
        expect(dialog.locator('[data-test="case-create-appauto-engine-item"]').first).to_be_visible(timeout=MOUNT_BUDGET_MS)
        profile_door = dialog.locator('[data-test="case-create-env-profile"]').first
        expect(profile_door).to_be_visible(timeout=MOUNT_BUDGET_MS)
        profile_door.click()
        page.locator(".el-select-dropdown:visible .el-select-dropdown__item:visible").filter(has_text=f"CEED档案_{uniq}").first.click()  # no-cjk-keep: rendered Chinese option text is the click target
        page.keyboard.press("Escape")

        dialog.locator('[data-test="case-create-title"]').fill(new_title)
        dialog.locator('[data-test="case-create-precondition"]').fill("")
        tags = dialog.locator('[data-test="case-create-tags"]')
        tags.click()
        page.locator(".el-select-dropdown:visible .el-select-dropdown__item:visible").filter(has_text=f"CEED标签_{uniq}").first.click()  # no-cjk-keep: rendered Chinese tag option is the click target
        page.keyboard.press("Escape")
        assignee = dialog.locator('[data-test="case-create-assignee"]')
        assignee.click()
        page.locator(".el-select-dropdown:visible .el-select-dropdown__item:visible").filter(has_text=tester_name).first.click()
        page.keyboard.press("Escape")
        # Full step editor: add via the shared door, drop the old first row.
        dialog.locator('[data-test="case-add-step"]').click()
        dialog.locator('[data-test="case-create-step-row"]').last.locator('[data-test="case-create-step-desc"]').fill("新动作")  # no-cjk-keep: business step data
        dialog.locator('[data-test="case-create-step-row"]').first.locator(".el-button.is-link").click()
        assert dialog.locator('[data-test="case-create-step-row"]').count() == 1

        # While the dialog edits this row the review lock is held: a second
        # user entering the same row must be refused (same posture as detail).
        with _tester_client(f"ceedt_{uniq}") as tc:
            blocked = tc.post(f"/cases/{cid}/review-lock")
            body = blocked.json() if blocked.status_code == 200 else {}
            assert blocked.status_code == 409 or body.get("code") not in (None, "0"), \
                f"dialog session did not hold the review lock: {blocked.status_code} {body}"

        dialog.locator('[data-test="case-create-submit"]').click()
        expect(page.locator(".el-message--success").last).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(page.locator('[data-test="case-create-dialog"]:visible')).to_have_count(0, timeout=5000)

        # Every field landed server-side (this is what the old dialog dropped).
        got = api.get(f"/cases/{cid}").json()["data"]
        assert got["title"] == new_title, got["title"]
        assert not got.get("precondition"), f"precondition not cleared: {got.get('precondition')!r}"
        assert got["automationTarget"] == "mp", got.get("automationTarget")
        assert got.get("appautoEnvProfileId") == prof, f"profile not persisted: {got.get('appautoEnvProfileId')!r}"
        assert got["assigneeId"] == uid, got.get("assigneeId")
        assert [t["id"] for t in got.get("tags", [])] == [tag["id"]], got.get("tags")
        assert len(got.get("steps", [])) == 1 and got["steps"][0]["description"] == "新动作", got.get("steps")  # no-cjk-keep: business step data

        # Closing the dialog released the lock: the same fresh acquire now wins.
        with _tester_client(f"ceedt_{uniq}") as tc:
            freed = tc.post(f"/cases/{cid}/review-lock")
            assert freed.status_code == 200 and freed.json().get("code") == "0", f"lock not released on close: {freed.text[:300]}"
            tc.delete(f"/cases/{cid}/review-lock")

        assert_no_errors(collectors, "case edit dialog full fields")
    finally:
        api.delete(f"/projects/{pid}/purge?force=true")
        api.delete(f"/users/{uid}")


def test_dialog_and_detail_edit_same_field_set(page, collectors, api_client, uniq):
    api = api_client
    pid = _mk_project(api, uniq)
    title = f"两态一致_{uniq}"  # no-cjk-keep: business case data
    r = api.post("/cases", json={
        "projectId": pid, "title": title, "precondition": "前置", "expectedResult": "预期",  # no-cjk-keep: business case data
        "priority": 1, "confidence": 2, "endType": "web",
        "steps": [{"stepNo": 1, "description": "动作", "isAssert": 0}]})  # no-cjk-keep: business step data
    assert r.json().get("code") == "0", f"create case failed: {r.text[:300]}"
    try:
        inject_token(page)
        _go_cases(page, uniq)

        _open_edit_dialog(page, title)
        dialog_labels = _dialog_labels(page)
        page.keyboard.press("Escape")
        expect(page.locator('[data-test="case-create-dialog"]:visible')).to_have_count(0, timeout=5000)

        row = _row_by_title(page, title)
        row_cmd(page, row, "detail")
        expect(page.locator('[data-test="detail-edit"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
        page.locator('[data-test="detail-edit"]').click()
        expect(page.locator('[data-test="case-edit-form"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
        detail_labels = sorted(
            x.strip() for x in page.locator('[data-test="case-edit-form"] .el-form-item__label').all_inner_texts() if x.strip())

        assert dialog_labels == detail_labels, (
            f"the two edit surfaces drifted again:\n dialog={dialog_labels}\n detail={detail_labels}")

        assert_no_errors(collectors, "dialog vs detail field parity")
    finally:
        api.delete(f"/projects/{pid}/purge?force=true")
