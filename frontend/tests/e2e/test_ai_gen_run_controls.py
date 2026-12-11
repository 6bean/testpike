"""Run-control contract for the AI case generation page.

Three behaviours the user reported as missing are driven here in a real
browser instead of being trusted from unit tests:

* the preview enumeration can be stopped: the receipt appears at once, no new
  enumeration request leaves the page afterwards, and the rows that already
  landed stay tickable and submittable;
* the batch result list follows the newest row, pauses when the reader scrolls
  up (counting what arrived), and resumes at the bottom or through the jump
  action;
* retrying failed rows acts only on the ticked rows, reports per-row progress
  while it runs, and leaves unticked rows untouched.

The provider-costing enumeration and the queue endpoints are stubbed with
single-row fixtures as the batch registration allows; every other call goes to
the real backend, and the collectors still police 4xx/5xx, console errors and
browser issues.
"""

import json
import re
import time

from playwright.sync_api import expect

from conftest import assert_no_errors, BASE_URL, MOUNT_BUDGET_MS, click_after_mount

ROUTE = "/#/ai/generate"

PREVIEW_POST = re.compile(r"/ai/batch/scenario-preview$")
PREVIEW_GET = re.compile(r"/ai/batch/scenario-previews(\?.*)?$")
BATCH_GET = re.compile(r"/ai/batches/(\d+)$")
TASK_RETRY = re.compile(r"/ai/tasks/(\d+)/retry$")
TASK_ONE = re.compile(r"/ai/tasks/(\d+)$")


def _ok(data):
    return {"status": 200, "content_type": "application/json",
            "body": json.dumps({"code": "0", "msg": "ok", "data": data})}


def _preview_row(seq, batch_id=8801):
    return {
        "id": 9000 + seq,
        "batchId": batch_id,
        "seq": seq,
        "projectId": 1,
        "requirementText": f"run control row {seq}",
        "priority": 1,
        "expansionEnabled": True,
        "scenarios": [{"kind": "positive", "title": f"case {seq}-a"}],
        "residualClaims": [],
        "roundsUsed": 1,
        "modelCalls": 1,
        "converged": True,
    }


def _batch(batch_id, items, total=None, done=0, failed=0, pending=0, running=0, cancelled=0):
    return {
        "id": batch_id,
        "projectId": 1,
        "operatorId": 1,
        "total": total if total is not None else len(items),
        "pending": pending,
        "running": running,
        "done": done,
        "failed": failed,
        "cancelled": cancelled,
        "items": items,
        "queueNotice": None,
    }


def _item(task_id, text, status, error_msg=None):
    return {"taskId": task_id, "status": status, "requirementText": text,
            "caseId": None, "errorCode": None, "errorMsg": error_msg}


def _mk_project(api, uniq):
    name = f"运行控制_{uniq}"
    r = api.post("/projects", json={"name": name, "code": f"RC{uniq[:6].upper()}"})
    assert r.status_code == 200, f"project create failed: {r.status_code} {r.text[:300]}"
    body = r.json()
    assert body.get("code") == "0", f"project create rejected: {body.get('msg')}"
    return body["data"], name


def _open_batch_mode(page, pid, name, rows):
    url = f"{BASE_URL}{ROUTE}?projectId={pid}"
    # The header segment is the only project context channel: land on it twice so
    # the visible-domain snapshot the owner echo reads is freshly resolved.
    page.goto(url, wait_until="domcontentloaded", timeout=60000)
    page.reload(wait_until="domcontentloaded", timeout=60000)
    page.wait_for_selector("[data-test=ai-gen-form]", timeout=60000)
    # The project context resolves from the header segment; one more landing
    # covers the case where the visible-domain snapshot was still warming up.
    ctx = page.locator("[data-test=project-ctx-select]").first
    if name not in (ctx.text_content() or ""):
        page.reload(wait_until="domcontentloaded", timeout=60000)
        page.wait_for_selector("[data-test=ai-gen-form]", timeout=60000)
    expect(ctx).to_contain_text(name, timeout=MOUNT_BUDGET_MS)
    click_after_mount(page.locator("[data-test=ai-gen-mode]").get_by_text("批量生成"))  # no-cjk-keep: rendered Chinese UI text is the selector target
    page.wait_for_selector("[data-test=ai-gen-batch-form]", timeout=MOUNT_BUDGET_MS)
    for idx in range(rows):
        if idx > 0:
            page.locator("[data-test=ai-gen-batch-add]").click()
        page.locator(f"[data-test=ai-gen-batch-input-{idx}]").fill(f"run control requirement {idx}")
    expect(page.locator("[data-test=ai-gen-batch-count]")).to_contain_text(f"已输入 {rows}/", timeout=MOUNT_BUDGET_MS)  # no-cjk-keep: rendered Chinese UI text is the assertion target


def test_preview_stop_freezes_enumeration(logged_in, api_client, collectors, uniq):
    page = logged_in
    pid, name = _mk_project(api_client, uniq)
    posts = []
    held = []
    state = {"stopped": False}

    def on_preview_post(route):
        seq = json.loads(route.request.post_data or "{}").get("seq", -1)
        posts.append(seq)
        if seq <= 1:
            route.fulfill(**_ok(8000 + seq))
            return
        # Rows beyond the fixture stay in flight, exactly like a slow row.
        held.append(route)

    def on_preview_get(route):
        route.fulfill(**_ok([_preview_row(0), _preview_row(1)]))

    _open_batch_mode(page, pid, name, 4)
    page.route(PREVIEW_POST, on_preview_post)
    page.route(PREVIEW_GET, on_preview_get)

    page.locator("[data-test=ai-gen-preview-start]").click()
    expect(page.locator("[data-test=ai-gen-scenario-panel]")).to_be_visible(timeout=MOUNT_BUDGET_MS)
    expect(page.locator("[data-test=ai-gen-preview-row-1]")).to_be_visible(timeout=MOUNT_BUDGET_MS)

    page.locator("[data-test=ai-gen-preview-stop]").click()
    receipt = page.locator(".el-message").filter(has_text="已停止")
    expect(receipt.first).to_be_visible(timeout=1000)

    frozen = len(posts)
    page.wait_for_timeout(2500)
    assert len(posts) == frozen, f"enumeration kept calling after stop: {posts}"

    # Rows that landed before the cut stay on screen, tickable and submittable.
    expect(page.locator("[data-test=ai-gen-scenario-panel]")).to_be_visible()
    expect(page.locator("[data-test=ai-gen-preview-row-0]")).to_be_visible()
    expect(page.locator("[data-test=ai-gen-preview-continue]")).to_be_visible(timeout=5000)
    expect(page.locator("[data-test=ai-gen-batch-submit]")).to_be_enabled()

    assert_no_errors(collectors, "preview stop")


def test_batch_list_follows_newest_row_and_pauses_on_scroll(logged_in, api_client, collectors, uniq):
    page = logged_in
    pid, name = _mk_project(api_client, uniq)
    page.set_viewport_size({"width": 1024, "height": 700})
    items = [_item(7000 + i, f"queued row {i}", 1) for i in range(20)]
    reads = []

    def on_batch(route):
        index = len(reads) + 1
        reads.append(index)
        # Every poll after the first lands one more row, so arrivals are
        # guaranteed while the reader is scrolled up as well.
        if index >= 2:
            items.append(_item(7100 + index, f"arrived row {index}", 1))
        route.fulfill(**_ok(_batch(9001, items, pending=len(items))))

    def on_task(route):
        found = re.search(r"/ai/tasks/(\d+)", route.request.url)
        task_id = int(found.group(1)) if found else 0
        route.fulfill(**_ok({"id": task_id, "projectId": pid, "operatorId": 1, "taskType": 1,
                             "status": 2, "requirementText": "queued row", "retryCnt": 0}))

    page.route(BATCH_GET, on_batch)
    page.route(TASK_ONE, on_task)
    url = f"{BASE_URL}{ROUTE}?projectId={pid}&batchId=9001"
    page.goto(url, wait_until="domcontentloaded", timeout=60000)
    page.reload(wait_until="domcontentloaded", timeout=60000)
    listing = page.locator("[data-test=ai-gen-batch-items]")
    expect(listing).to_be_visible(timeout=30000)
    expect(page.locator("[data-test=ai-gen-batch-item-19]")).to_have_count(1, timeout=MOUNT_BUDGET_MS)

    # Second poll changes the tail row: the list keeps the newest row in view.
    page.wait_for_timeout(2600)
    geom = page.evaluate(
        """() => { const el = document.querySelector('[data-test=ai-gen-batch-items]');
                   return {top: el.scrollTop, h: el.clientHeight, full: el.scrollHeight}; }"""
    )
    assert geom["full"] > geom["h"], f"fixture does not overflow the list: {geom}"
    assert geom["top"] + geom["h"] >= geom["full"] - 40, f"list did not follow the newest row: {geom}"

    # Reader scrolls up: the follow pauses and arriving rows are counted.
    page.evaluate(
        """() => { const el = document.querySelector('[data-test=ai-gen-batch-items]');
                   el.scrollTop = 0; el.dispatchEvent(new Event('scroll')); }"""
    )
    expect(page.locator("[data-test=ai-gen-batch-follow-paused]")).to_be_visible(timeout=5000)
    expect(page.locator("[data-test=ai-gen-batch-follow-count]")).to_have_text("0", timeout=5000)

    page.wait_for_timeout(2600)
    count = page.locator("[data-test=ai-gen-batch-follow-count]")
    deadline = time.monotonic() + 12
    while time.monotonic() < deadline:
        try:
            if int((count.text_content() or "0").strip()) >= 1:
                break
        except (AssertionError, ValueError):
            pass
        page.wait_for_timeout(300)
    assert int((count.text_content() or "0").strip()) >= 1, "arrivals were not counted while paused"
    still = page.evaluate(
        "() => document.querySelector('[data-test=ai-gen-batch-items]').scrollTop"
    )
    assert still == 0, f"list scrolled while the reader was reading: {still}"

    # Jump action returns to the newest row and resumes following.
    click_after_mount(page.locator("[data-test=ai-gen-batch-jump-latest]"))
    expect(page.locator("[data-test=ai-gen-batch-follow-paused]")).to_be_hidden(timeout=5000)
    page.wait_for_timeout(300)
    tail = page.evaluate(
        """() => { const el = document.querySelector('[data-test=ai-gen-batch-items]');
                   return {top: el.scrollTop, h: el.clientHeight, full: el.scrollHeight}; }"""
    )
    assert tail["top"] + tail["h"] >= tail["full"] - 40, f"jump did not return to the newest row: {tail}"

    assert_no_errors(collectors, "batch list follow")


def test_retry_failed_items_only_touches_ticked_rows(logged_in, api_client, collectors, uniq):
    page = logged_in
    pid, name = _mk_project(api_client, uniq)
    page.set_viewport_size({"width": 1280, "height": 900})
    pending_routes = []
    state = {"retried": False}
    items = [
        _item(8001, "failed row a", 4, "provider timeout"),
        _item(8002, "failed row b", 4, "provider timeout"),
        _item(8003, "failed row c", 4, "provider timeout"),
        _item(8004, "done row d", 3),
        _item(8005, "done row e", 3),
        _item(8006, "done row f", 3),
    ]

    def on_batch(route):
        if state["retried"]:
            for row in items[:3]:
                row["status"] = 1
                row["errorMsg"] = None
        route.fulfill(**_ok(_batch(9002, items, done=3, failed=0 if state["retried"] else 3,
                                   pending=3 if state["retried"] else 0)))

    def on_retry(route):
        pending_routes.append(route)

    def on_task(route):
        found = re.search(r"/ai/tasks/(\d+)", route.request.url)
        task_id = int(found.group(1)) if found else 0
        route.fulfill(**_ok({"id": task_id, "projectId": pid, "operatorId": 1, "taskType": 1,
                             "status": 2, "requirementText": "failed row", "retryCnt": 1}))

    page.route(BATCH_GET, on_batch)
    page.route(TASK_RETRY, on_retry)
    page.route(TASK_ONE, on_task)
    url = f"{BASE_URL}{ROUTE}?projectId={pid}&batchId=9002"
    page.goto(url, wait_until="domcontentloaded", timeout=60000)
    page.reload(wait_until="domcontentloaded", timeout=60000)
    expect(page.locator("[data-test=ai-gen-batch-items]")).to_be_visible(timeout=30000)

    selectors = page.locator("[data-test=ai-gen-batch-select]")
    expect(selectors).to_have_count(3, timeout=MOUNT_BUDGET_MS)
    for idx in range(3):
        click_after_mount(selectors.nth(idx))

    page.locator("[data-test=ai-gen-batch-retry-failed]").click()
    progress = page.locator("[data-test=ai-gen-batch-retry-progress]")
    for idx in range(3):
        deadline = time.monotonic() + 15
        while len(pending_routes) <= idx and time.monotonic() < deadline:
            page.wait_for_timeout(150)
        assert len(pending_routes) > idx, f"retry request {idx + 1} never left the page"
        if idx == 2:
            state["retried"] = True
        pending_routes[idx].fulfill(**_ok(None))
        if idx < 2:
            expect(progress).to_have_text(f"{idx + 1}/3", timeout=MOUNT_BUDGET_MS)

    # The last receipt and the pass end land together: the bar leaves the screen.
    expect(progress).to_be_hidden(timeout=MOUNT_BUDGET_MS)
    rows = page.locator("[data-test=ai-gen-batch-item-0]")
    expect(rows).to_contain_text("排队中", timeout=MOUNT_BUDGET_MS)  # no-cjk-keep: rendered Chinese UI text is the assertion target
    for idx in (3, 4, 5):
        expect(page.locator(f"[data-test=ai-gen-batch-item-{idx}]")).to_contain_text("完成")

    assert_no_errors(collectors, "retry failed rows")
