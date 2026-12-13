"""Re-run a booked vision row from the archived picture it was read with.

 opened the ledger-side re-run door for the two chat faces and the popup
learning face; the material archive keeps the exact bytes each face sent to
the model. Clicking re-run on such a row must ask the server again and land a
NEW ledger row whose input digest equals the archived picture's digest - that
digest is computed from the very bytes put into the model request, so equal
digests prove the request carried the original picture rather than a
re-derived one. A row whose picture is gone must answer with the reason and
open no new run at all.

Every surface is driven through the real UI against the live chain (real
admin -> core -> ai-service -> configured vision model); the ledger rows and
digests are read back from the database, so nothing here trusts the drawer's
rendering alone.
"""

import gzip
import hashlib
import io
import json
import os
import re

import httpx
import pytest
from conftest import (
    BASE_URL,
    MOUNT_BUDGET_MS,
    assert_no_errors,
    inject_token,
    launch_provider_stub,
    nav_to,
    purge_project,
    sql_query,
)
from conftest import click_after_mount
from PIL import Image, ImageDraw
from playwright.sync_api import expect

from test_aichat_session_library import _open_side_library, _set_sys_config_value
from test_ai_chat_page import CORE_BASE
from test_vision_ledger_context_entries import _mk_case, _mk_failed_task

pytestmark = [pytest.mark.timeout(600), pytest.mark.xdist_group("ai-chat-exec-switch")]

_DRAWER = '[data-test="vision-ledger-drawer"]'
_DRAWER_OPEN = '.el-drawer.open[data-test="vision-ledger-drawer"]'
_TABLE = '[data-test="vision-ledger-table"]'
_RERUN = '[data-test="vision-ledger-rerun-btn"]'

_RERUN_URL = re.compile(r"/vision/runs/\d+/rerun$")

# ---------------------------------------------------------------------------
# Face-side vision catalogue fixture.
# The re-run door resolves its model through the global catalogue only
# (ProjectLlmRouter.visualRoute takes the first enabled type-3 row, never a
# project binding), and the slot ships none — so every re-run leg that must
# reach a model would refuse on the missing-row branch forever. Each such test
# seeds a throwaway type-3 row bound to a local provider-position stub and
# reaps exactly that row id in its finally (R93: never a blanket sweep).
# The row is created through core's internal API so the api_key lands
# AES-encrypted like production (a raw SQL row decrypt-fails and the router
# silently falls back to the .env endpoint).
# ---------------------------------------------------------------------------
_VISION_STUB_PORT = int(os.environ.get("MOCK_LLM_VISION_STUB_PORT", "18096"))
_VISION_CFG_TYPE = 3

_USER_IMAGE_ANSWER = json.dumps({
    "schema": "vision.user-image/v1",
    "sections": [
        {"key": "content", "lines": ["A sign-in card: header band, two input boxes, one button."]},
        {"key": "text", "lines": ["Account sign in", "username", "password",
                                  "Sign in", "Forgot password"]},
        {"key": "uncertainties", "lines": ["Small captions may misread at this size."]},
    ],
}, ensure_ascii=False)

_FAILURE_SCREENSHOT_ANSWER = json.dumps({
    "schema": "vision.failure-screenshot/v1",
    "sections": [
        {"key": "scene", "lines": ["Sign-in screen captured at the failure moment."]},
        {"key": "observations", "lines": ["The asserted text is absent; the button reads Sign in."]},
        {"key": "evidence", "lines": ["Header Account sign in, username and password inputs, button Sign in."]},
        {"key": "uncertainties", "lines": ["A toast layer may hide part of the footer."]},
    ],
}, ensure_ascii=False)

# The locate contract only requires numeric pixel coordinates (VisionOutput
# Schema.POINT_FIELDS); the answer sits inside the archived candidate bounds.
_LOCATE_ANSWER = json.dumps({"x": 250, "y": 410, "confidence": 0.92})

# The popup contract requires top-level `rule` (object) + `title` (text).
_POPUP_ANSWER = json.dumps({
    "rule": {"detect": {"text": "Update available"},
             "dismiss": {"action": "app.tap", "target": {"text": "Later"}}},
    "title": "Update prompt dismissed by the Later button",
}, ensure_ascii=False)


def _seed_visual_row(uniq: str, answer_text: str, pid: int):
    """Launch the provider-position stub and register the two catalogue rows.

    The dial itself resolves through the chat route chain (project binding
    wins), while every vision face first gates on an enabled type-3 catalogue
    row for the model name — so the fixture needs both: a throwaway type-1
    row bound to the scratch project (keeps the stale global chat stub rows
    out of the way) and a throwaway type-3 row (opens the face gate). Both
    rows carry the same stub baseUrl, both are reaped by exact id.
    """
    stub = launch_provider_stub(
        "mock-llm-chatstream.py", _VISION_STUB_PORT,
        {"MOCK_LLM_HITS": f"/tmp/testpike-vision-rerun-hits-{uniq}.jsonl",
         "MOCK_LLM_ANSWER_TEXT": answer_text})

    def _create(name, model_type):
        landed = httpx.post(f"{CORE_BASE}/internal/llm-configs",
                            headers={"X-Operator-Id": "1"}, timeout=10,
                            json={"name": name, "provider": "openai",
                                  "modelName": f"vision-stub-{uniq}",
                                  "apiKey": "e2e-st...cret",
                                  "baseUrl": f"http://127.0.0.1:{_VISION_STUB_PORT}/v1",
                                  "status": 1, "isDefault": 0, "modelType": model_type,
                                  "description": "vision re-run face throwaway row"}).json()
        assert landed.get("code") == "0", f"catalogue row creation failed: {landed}"
        return int(landed["data"]["id"])

    visual_id = _create(f"rerun-vision-stub-{uniq}", _VISION_CFG_TYPE)
    dial_id = _create(f"rerun-vision-dial-{uniq}", 1)
    sql_query(f"UPDATE tp_project SET llm_config_id={dial_id} WHERE id={pid}")
    return stub, (visual_id, dial_id)


def _reap_visual_row(stub, cfg_ids, pid=None) -> None:
    """Delete exactly the rows this fixture registered, then close the stub.

    The core delete gate refuses a row still referenced by a project
    (llmconfig.crud.delete_in_use), so the scratch project binding is dropped
    before the row deletes — the project itself is purged afterwards by the
    test body.
    """
    try:
        if pid is not None:
            sql_query(f"UPDATE tp_project SET llm_config_id=NULL WHERE id={int(pid)}")
        for cfg_id in cfg_ids or ():
            gone = httpx.delete(f"{CORE_BASE}/internal/llm-configs/{cfg_id}",
                                timeout=10).json()
            assert gone.get("code") == "0", f"catalogue row reap failed: {gone}"
    finally:
        if stub is not None and stub.poll() is None:
            stub.terminate()
            stub.wait(timeout=10)


def _picture() -> bytes:
    """A readable sign-in form: the vision model has something to describe."""
    img = Image.new("RGB", (900, 520), (248, 248, 248))
    draw = ImageDraw.Draw(img)
    draw.rectangle([40, 40, 860, 130], fill=(28, 88, 196))
    draw.text((70, 75), "Account sign in", fill=(255, 255, 255))
    draw.rectangle([120, 180, 780, 240], outline=(150, 150, 150), width=2)
    draw.text((140, 200), "username", fill=(70, 70, 70))
    draw.rectangle([120, 270, 780, 330], outline=(150, 150, 150), width=2)
    draw.text((140, 290), "password", fill=(70, 70, 70))
    draw.rectangle([120, 380, 380, 440], fill=(28, 88, 196))
    draw.text((180, 400), "Sign in", fill=(255, 255, 255))
    draw.text((420, 400), "Forgot password", fill=(28, 88, 196))
    buf = io.BytesIO()
    img.save(buf, format="PNG")
    return buf.getvalue()


def _digest(payload: bytes) -> str:
    return hashlib.sha256(payload).hexdigest()


def _seed_run(feature: str, target_type: str, target_id: str, digest: str) -> int:
    sql_query(
        "INSERT INTO tp_vision_run (feature, target_type, target_id, input_digest, model,"
        " status, output_json, created_at, finished_at)"
        f" VALUES ('{feature}', '{target_type}', '{target_id}', '{digest}', 'probe',"
        " 'succeeded', NULL, now(), now())")
    return int(sql_query(
        "SELECT id FROM tp_vision_run"
        f" WHERE feature = '{feature}' AND target_id = '{target_id}'"
        " ORDER BY id DESC LIMIT 1").splitlines()[0])


def _seed_material(run_id: int, feature: str, target_type: str, target_id: str,
                   picture: bytes, digest: str, context: dict,
                   truncated: bool = False) -> None:
    ctx = json.dumps(context, ensure_ascii=False).replace("'", "''")
    if truncated:
        sql_query(
            "INSERT INTO tp_vision_material (feature, target_type, target_id, mime, digest,"
            " payload_bytes, stored_bytes, truncated, content_gzip, run_id, context_json,"
            " created_at, expires_at)"
            f" VALUES ('{feature}', '{target_type}', '{target_id}', 'image/png', '{digest}',"
            f" {len(picture)}, NULL, TRUE, NULL, {run_id}, '{ctx}'::jsonb,"
            " now(), now() + interval '30 days')")
        return
    packed = gzip.compress(picture)
    sql_query(
        "INSERT INTO tp_vision_material (feature, target_type, target_id, mime, digest,"
        " payload_bytes, stored_bytes, truncated, content_gzip, run_id, context_json,"
        " created_at, expires_at)"
        f" VALUES ('{feature}', '{target_type}', '{target_id}', 'image/png', '{digest}',"
        f" {len(picture)}, {len(packed)}, FALSE, decode('{packed.hex()}', 'hex'), {run_id},"
        f" '{ctx}'::jsonb, now(), now() + interval '30 days')")


def _cleanup(target_ids: list[str]) -> None:
    for target_id in target_ids:
        sql_query(f"DELETE FROM tp_vision_material WHERE target_id = '{target_id}'")
        sql_query(f"DELETE FROM tp_vision_run WHERE target_id = '{target_id}'")


def _open_drawer(page):
    """The visible ledger drawer; a page can mount more than one instance."""
    drawer = page.locator(_DRAWER_OPEN).last
    expect(drawer).to_be_visible(timeout=15000)
    return drawer


def _row(page, run_id: int):
    table = _open_drawer(page).locator(_TABLE)
    return table.locator("tbody tr").filter(
        has=page.locator("td", has_text=re.compile(rf"^\s*{run_id}\s*$"))).first


def _click_rerun(page, run_id: int):
    row = _row(page, run_id)
    expect(row).to_be_visible(timeout=MOUNT_BUDGET_MS)
    button = row.locator(_RERUN)
    expect(button).to_be_enabled(timeout=15000)
    with page.expect_response(
            lambda r: bool(_RERUN_URL.search(r.url)) and r.request.method == "POST",
            timeout=240000) as landed:
        button.click()
    return landed.value


def _receipt(response) -> dict:
    body = response.json()
    assert response.status == 200 and body.get("code") == "0", \
        f"re-run rejected: status={response.status} body={str(body)[:400]}"
    return body["data"]


def _assert_same_picture_run(new_run_id: int, digest: str) -> None:
    """The new row was fed the archived picture itself, and it reached a terminal state."""
    line = sql_query(
        "SELECT input_digest, status FROM tp_vision_run"
        f" WHERE id = {new_run_id}").splitlines()[0]
    got_digest, status = [part.strip() for part in line.split("|")]
    assert got_digest == digest, \
        f"re-run did not carry the archived picture: digest {got_digest} != {digest}"
    assert status == "succeeded", f"re-run did not reach a succeeded terminal state: {status}"
    archived = int(sql_query(
        f"SELECT count(*) FROM tp_vision_material WHERE run_id = {new_run_id}"))
    assert archived == 1, f"re-run did not keep its own material row: count={archived}"


def _assert_no_errors(collectors, name):
    assert_no_errors(collectors, name)


def test_chat_user_image_row_reruns_from_the_archived_picture(page, collectors, api_client, uniq):
    """Chat attached picture: re-run on the ledger row reads the archived picture again."""
    pid = None
    target_id = ""
    stub, cfg_ids = None, None
    _set_sys_config_value("ai.chat.exec-enabled", "true")
    try:
        pid = api_client.post("/projects", json={
            "name": f"重跑_对话附图_{uniq}", "code": f"VRU{uniq[:6].upper()}"}).json()["data"]
        admin_id = int(sql_query("SELECT id FROM tp_user WHERE username='admin'").splitlines()[0])
        sql_query("INSERT INTO tp_ai_chat_session (project_id,user_id,title,source,updated_at)"
                  f" VALUES ({pid},{admin_id},'附图重跑{uniq}',2,now())")
        sid = int(sql_query(
            f"SELECT id FROM tp_ai_chat_session WHERE project_id={pid} ORDER BY id DESC LIMIT 1"
        ).splitlines()[0])
        sql_query("INSERT INTO tp_ai_chat_message (session_id,role,content,status,"
                  "prompt_tokens,completion_tokens)"
                  f" VALUES ({sid},'user','这张图里是什么','done',10,20)")

        picture = _picture()
        digest = _digest(picture)
        target_id = f"session-{sid}"
        run_id = _seed_run("user-image", "chat-turn", target_id, digest)
        _seed_material(run_id, "user-image", "chat-turn", target_id, picture, digest,
                       {"projectId": pid, "chatSessionId": sid, "label": "signin.png"})
        stub, cfg_ids = _seed_visual_row(uniq, _USER_IMAGE_ANSWER, pid)

        _open_side_library(page, pid)
        row = page.locator('[data-test="session-row"]').filter(has_text=f"附图重跑{uniq}").first
        expect(row).to_be_visible(timeout=15000)
        row.click()
        door = page.locator('[data-test="chat-vision-ledger-btn"]')
        expect(door).to_be_visible(timeout=MOUNT_BUDGET_MS)
        door.click()
        expect(_open_drawer(page))

        landed = _click_rerun(page, run_id)
        receipt = _receipt(landed)
        assert receipt["outcome"] == "replayed", f"re-run did not replay: {receipt}"
        new_run_id = int(receipt["params"]["newRunId"])
        assert new_run_id > run_id, f"re-run row id not newer: {receipt}"
        _assert_same_picture_run(new_run_id, digest)

        expect(_open_drawer(page).locator(_TABLE).locator("tbody tr")).to_have_count(2, timeout=MOUNT_BUDGET_MS)
        expect(page.locator(".el-message").last).to_be_visible(timeout=MOUNT_BUDGET_MS)
        _assert_no_errors(collectors, "chat user image re-run door")
    finally:
        _reap_visual_row(stub, cfg_ids, pid)
        _set_sys_config_value("ai.chat.exec-enabled", "true")
        if target_id:
            _cleanup([target_id])
        if pid is not None:
            purge_project(api_client, pid)


def test_execution_failure_picture_row_reruns_from_the_archived_screenshot(page, collectors,
                                                                          api_client, uniq):
    """Failure screenshot: the failure block's re-read door replays the archived shot."""
    pid = None
    target_id = ""
    stub, cfg_ids = None, None
    try:
        name = f"重跑_失败截图_{uniq}"
        pid = api_client.post("/projects", json={
            "name": name, "code": f"VRF{uniq[:6].upper()}"}).json()["data"]
        case_id = _mk_case(api_client, pid, f"重跑用例_{uniq}")
        tid = _mk_failed_task(pid, case_id, f"第 2 步断言文本与产品返回不一致_{uniq}")

        picture = _picture()
        digest = _digest(picture)
        target_id = f"execution-{tid}"
        run_id = _seed_run("failure-screenshot", "chat-turn", target_id, digest)
        _seed_material(run_id, "failure-screenshot", "chat-turn", target_id, picture, digest,
                       {"projectId": pid, "executionId": tid,
                        "errorDetail": f"第 2 步断言文本与产品返回不一致_{uniq}"})
        stub, cfg_ids = _seed_visual_row(uniq, _FAILURE_SCREENSHOT_ANSWER, pid)

        inject_token(page)
        nav_to(page, "执行与试运行", "/execution", '[data-test="execution-root"]',
               submenu="执行测试")
        page.locator('[data-test="project-ctx-select"]').click()
        option = page.locator(
            ".el-select-dropdown:visible .el-select-dropdown__item:visible").filter(
            has_text=name).first
        expect(option).to_be_visible(timeout=5000)
        option.click()
        table = page.locator('[data-test="exec-task-table"]')
        expect(table).to_be_visible(timeout=15000)
        task_row = table.locator("tbody tr").filter(has_text=f"#{tid}").first
        expect(task_row).to_be_visible(timeout=MOUNT_BUDGET_MS)
        task_row.locator('[data-test="exec-task-detail"]').click()
        dialog = page.locator('[data-test="exec-detail-dialog"]')
        expect(dialog).to_be_visible(timeout=MOUNT_BUDGET_MS)

        door = dialog.locator('[data-test="exec-failure-shot-rerun-btn"]')
        expect(door).to_be_visible(timeout=15000)
        door.click()
        expect(_open_drawer(page))

        landed = _click_rerun(page, run_id)
        receipt = _receipt(landed)
        assert receipt["outcome"] == "replayed", f"re-run did not replay: {receipt}"
        new_run_id = int(receipt["params"]["newRunId"])
        assert new_run_id > run_id, f"re-run row id not newer: {receipt}"
        _assert_same_picture_run(new_run_id, digest)

        expect(_open_drawer(page).locator(_TABLE).locator("tbody tr")).to_have_count(2, timeout=MOUNT_BUDGET_MS)
        _assert_no_errors(collectors, "execution failure screenshot re-run door")
    finally:
        _reap_visual_row(stub, cfg_ids, pid)
        if target_id:
            _cleanup([target_id])
        if pid is not None:
            purge_project(api_client, pid)


def test_popup_learning_row_reruns_and_lands_a_live_run(page, collectors, api_client, uniq):
    """Popup learning: re-run from the archived source frames lands a live run row."""
    pid = None
    target_id = ""
    stub, cfg_ids = None, None
    try:
        name = f"重跑_弹窗_{uniq}"
        pid = api_client.post("/projects", json={
            "name": name, "code": f"VRP{uniq[:6].upper()}"}).json()["data"]
        case_id = _mk_case(api_client, pid, f"弹窗用例_{uniq}")
        tid = _mk_failed_task(pid, case_id, f"弹窗遮挡登录按钮_{uniq}")

        picture = _picture()
        # The popup face digests the frame bytes it hands to the model.
        digest = _digest(picture)
        target_id = f"task-{tid}"
        run_id = _seed_run("popup-learn", "popup-rule", target_id, digest)
        _seed_material(run_id, "popup-learn", "popup-rule", target_id, picture, digest,
                       {"taskId": tid, "projectId": pid})
        # The learn face refuses before dialing unless both gates are open.
        _set_sys_config_value("ai.vision.enabled", "1")
        _set_sys_config_value("ai.appauto.popup-rule-learn", "1")
        stub, cfg_ids = _seed_visual_row(uniq, _POPUP_ANSWER, pid)

        inject_token(page)
        page.goto(f"{BASE_URL}/#/appauto/popup-rules?projectId={pid}",
                  wait_until="domcontentloaded")
        door = page.locator('[data-test="popup-rule-vision-ledger-btn"]')
        expect(door).to_be_visible(timeout=MOUNT_BUDGET_MS)
        click_after_mount(door)
        expect(_open_drawer(page))

        landed = _click_rerun(page, run_id)
        receipt = _receipt(landed)
        assert receipt["outcome"] == "replayed", f"re-run did not replay: {receipt}"
        new_run_id = int(receipt["params"]["newRunId"])
        assert new_run_id > run_id, f"re-run row id not newer: {receipt}"

        line = sql_query(
            "SELECT input_digest, status FROM tp_vision_run"
            f" WHERE id = {new_run_id}").splitlines()[0]
        got_digest, status = [part.strip() for part in line.split("|")]
        assert got_digest == digest, \
            f"re-run did not carry the archived frames: {got_digest} != {digest}"
        assert status == "succeeded", f"popup learning re-run not succeeded: {status}"

        expect(_open_drawer(page).locator(_TABLE).locator("tbody tr").filter(
            has=page.locator("td", has_text=re.compile(rf"^\s*{new_run_id}\s*$"))).first
        ).to_be_visible(timeout=MOUNT_BUDGET_MS)
        _assert_no_errors(collectors, "popup learning re-run door")
    finally:
        _reap_visual_row(stub, cfg_ids, pid)
        if target_id:
            _cleanup([target_id])
        if pid is not None:
            purge_project(api_client, pid)


def test_missing_picture_answers_with_reason_and_opens_no_run(page, collectors, api_client, uniq):
    """When the archived picture is gone the row answers why and starts nothing."""
    pid = None
    target_id = ""
    try:
        name = f"重跑_素材缺失_{uniq}"
        pid = api_client.post("/projects", json={
            "name": name, "code": f"VRM{uniq[:6].upper()}"}).json()["data"]
        case_id = _mk_case(api_client, pid, f"素材缺失用例_{uniq}")
        tid = _mk_failed_task(pid, case_id, f"截图素材已过期_{uniq}")

        picture = _picture()
        digest = _digest(picture)
        target_id = f"execution-{tid}"
        run_id = _seed_run("failure-screenshot", "chat-turn", target_id, digest)
        _seed_material(run_id, "failure-screenshot", "chat-turn", target_id, picture, digest,
                       {"projectId": pid, "executionId": tid, "errorDetail": f"截图素材已过期_{uniq}"},
                       truncated=True)

        inject_token(page)
        nav_to(page, "执行与试运行", "/execution", '[data-test="execution-root"]',
               submenu="执行测试")
        page.locator('[data-test="project-ctx-select"]').click()
        option = page.locator(
            ".el-select-dropdown:visible .el-select-dropdown__item:visible").filter(
            has_text=name).first
        expect(option).to_be_visible(timeout=5000)
        option.click()
        table = page.locator('[data-test="exec-task-table"]')
        expect(table).to_be_visible(timeout=15000)
        task_row = table.locator("tbody tr").filter(has_text=f"#{tid}").first
        expect(task_row).to_be_visible(timeout=MOUNT_BUDGET_MS)
        task_row.locator('[data-test="exec-task-detail"]').click()
        dialog = page.locator('[data-test="exec-detail-dialog"]')
        expect(dialog).to_be_visible(timeout=MOUNT_BUDGET_MS)

        door = dialog.locator('[data-test="exec-failure-shot-rerun-btn"]')
        expect(door).to_be_visible(timeout=15000)
        door.click()
        expect(_open_drawer(page))

        landed = _click_rerun(page, run_id)
        body = landed.json()
        assert landed.status == 200 and str(body.get("code")) == "0", \
            f"gone picture was not answered as a receipt: status={landed.status} body={str(body)[:300]}"
        receipt = body["data"]
        assert receipt["outcome"] == "refused", f"gone picture was not refused: {receipt}"
        assert receipt["reasonKey"] == "vision.rerun.material_too_large", receipt
        toast = page.locator(".el-message").last
        expect(toast).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(toast).to_contain_text("超过单张大小上限", timeout=MOUNT_BUDGET_MS)  # no-cjk-keep: Chinese UI text is the assertion target

        expect(_open_drawer(page).locator(_TABLE).locator("tbody tr")).to_have_count(1, timeout=MOUNT_BUDGET_MS)
        runs = int(sql_query(
            "SELECT count(*) FROM tp_vision_run"
            f" WHERE feature = 'failure-screenshot' AND target_id = '{target_id}'"))
        assert runs == 1, f"a refused re-run still opened a run row: count={runs}"
        _assert_no_errors(collectors, "vision re-run with missing picture")
    finally:
        if target_id:
            _cleanup([target_id])
        if pid is not None:
            purge_project(api_client, pid)


def test_visual_locate_row_reruns_from_the_archived_screenshot(page, collectors, api_client, uniq):
    """Visual locate re-runs from the archived screenshot and lands a new terminal row.

    Both the locate face and the attribution face archive under the same key
    `task-<id>` of target type `execution-failure`, so the failure block of that
    task reaches both. Choosing the locate face and clicking re-run must ask the
    locate service again with the archived bytes and land a NEW succeeded row
    whose input digest equals that picture - proving the request carried the
    original screenshot rather than a re-derived one.
    """
    pid = None
    target_id = ""
    stub, cfg_ids = None, None
    try:
        name = f"重跑_定位_{uniq}"
        pid = api_client.post("/projects", json={
            "name": name, "code": f"VRL{uniq[:6].upper()}"}).json()["data"]
        case_id = _mk_case(api_client, pid, f"定位用例_{uniq}")
        tid = _mk_failed_task(pid, case_id, f"第 2 步无法定位登录按钮_{uniq}")

        picture = _picture()
        digest = _digest(picture)
        target_id = f"task-{tid}"
        run_id = _seed_run("visual-locate", "execution-failure", target_id, digest)
        _seed_material(run_id, "visual-locate", "execution-failure", target_id, picture, digest,
                       # The locate prompt reads its clue from `selector` / `text` / `value` /
                       # `description`; a step carrying only a `target` key leaves the model with
                       # no clue and it answers prose instead of the coordinate JSON.
                       {"taskId": tid, "projectId": pid,
                        "a11yCandidates": [{"name": "Sign in", "role": "button",
                                            "bounds": "[120,380][380,440]", "text": "Sign in"}],
                        "step": {"index": 2, "action": "click", "text": "Sign in"},
                        "action": "click", "verb": "click"})
        # The locate face refuses before dialing unless both gates are open.
        _set_sys_config_value("ai.vision.enabled", "1")
        _set_sys_config_value("ai.vision.appauto-locate", "1")
        stub, cfg_ids = _seed_visual_row(uniq, _LOCATE_ANSWER, pid)

        inject_token(page)
        nav_to(page, "执行与试运行", "/execution", '[data-test="execution-root"]',
               submenu="执行测试")
        page.locator('[data-test="project-ctx-select"]').click()
        option = page.locator(
            ".el-select-dropdown:visible .el-select-dropdown__item:visible").filter(
            has_text=name).first
        expect(option).to_be_visible(timeout=5000)
        option.click()
        table = page.locator('[data-test="exec-task-table"]')
        expect(table).to_be_visible(timeout=15000)
        task_row = table.locator("tbody tr").filter(has_text=f"#{tid}").first
        expect(task_row).to_be_visible(timeout=MOUNT_BUDGET_MS)
        task_row.locator('[data-test="exec-task-detail"]').click()
        dialog = page.locator('[data-test="exec-detail-dialog"]')
        expect(dialog).to_be_visible(timeout=MOUNT_BUDGET_MS)

        door = dialog.locator('[data-test="exec-vision-ledger-btn"]')
        expect(door).to_be_visible(timeout=15000)
        door.click()
        drawer = _open_drawer(page)

        # The door carries the archived key `task-<id>`; the face prefilter starts on
        # attribution, so switching to the locate face must surface this task's row.
        drawer.locator('[data-test="vision-ledger-feature-filter"]').click()
        face_option = page.locator(
            ".el-select-dropdown:visible .el-select-dropdown__item:visible").filter(
            has_text="视觉定位").first
        expect(face_option).to_be_visible(timeout=5000)
        face_option.click()
        expect(_row(page, run_id)).to_be_visible(timeout=MOUNT_BUDGET_MS)

        landed = _click_rerun(page, run_id)
        receipt = _receipt(landed)
        assert receipt["outcome"] == "replayed", f"locate re-run did not replay: {receipt}"
        new_run_id = int(receipt["params"]["newRunId"])
        assert new_run_id > run_id, f"locate re-run row id not newer: {receipt}"
        _assert_same_picture_run(new_run_id, digest)

        expect(_open_drawer(page).locator(_TABLE).locator("tbody tr")).to_have_count(2,
                                                                                   timeout=MOUNT_BUDGET_MS)
        _assert_no_errors(collectors, "visual locate re-run door")
    finally:
        _reap_visual_row(stub, cfg_ids, pid)
        if target_id:
            _cleanup([target_id])
        if pid is not None:
            purge_project(api_client, pid)
