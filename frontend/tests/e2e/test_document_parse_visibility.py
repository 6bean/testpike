"""Document parsing visibility journey (close-verify for the parse-state
visibility work item; traceability anchor lives in the schedule sheet).

Three live assertions against the running slot0 stack:
1. a parsing row shows the badge without any manual action;
2. a zombie row (idle past the image stall window) is reclaimed by the
   stall sweeper and the list re-reads itself into the failed state with
   no reload (R62 quiet terminal re-read);
3. the failed row offers a re-parse door that returns the row to parsing
   under a fresh generation token (R63: the guidance names the very door).
"""

import time

import httpx
from playwright.sync_api import expect

from conftest import ADMIN_PASSWORD, API_BASE, BASE_URL, assert_no_errors, inject_user_token, sql_query, MOUNT_BUDGET_MS
from conftest import click_after_mount

PNG_1x1 = bytes.fromhex(
    "89504e470d0a1a0a0000000d4948445200000001000000010806000000"
    "1f15c4890000000d49444154789c62f8cfc0f01f00050380fff730db0a"
    "0000000049454e44ae426082"
)

STALL_TOKEN = "e2e-stall-"
PARSE_POLL_WAIT_S = 200  # sweeper cron 2 min + quiet poll 5 s + margin


def _mk_project(api, uniq):
    r = api.post("/projects", json={"name": f"解析可见性{uniq}", "code": f"PVX{uniq[:6].upper()}"})
    assert r.status_code == 200, f"创建项目失败: {r.status_code} {r.text[:300]}"
    body = r.json()
    assert body.get("code") == "0", f"创建项目业务失败: {body.get('msg')}"
    return body["data"]


def _upload_image(api, pid, name, png: bytes = PNG_1x1):
    """Upload an image document. Default bytes stay the 1x1 stub (the zombie
    journey relies on the honest upstream-reject fast terminal); the revisit
    journey passes a real 64x64 image so the vision leg can succeed."""
    r = httpx.post(
        f"{API_BASE}/ai/documents", headers=api.headers,
        files={"file": (f"{name}.png", png, "image/png")},
        data={"projectId": str(pid)}, timeout=60)
    assert r.status_code == 200, f"上传图片文档失败: {r.status_code} {r.text[:300]}"
    body = r.json()
    assert body.get("code") == "0", f"上传业务失败: {str(body)[:200]}"
    return body["data"]["id"]


def _wait_terminal_parse(api, doc_id, timeout_s=120):
    """Let the real dispatch settle so no in-flight writer races the fixture."""
    deadline = time.time() + timeout_s
    while time.time() < deadline:
        r = api.get(f"/ai/documents/{doc_id}")
        st = r.json()["data"]["status"]
        if st != 0:
            return st
        time.sleep(3)
    raise AssertionError(f"解析未在 {timeout_s}s 内落终态，夹具不可用")


def _inject_zombie(doc_id, uniq):
    token = STALL_TOKEN + uniq
    sql_query(
        "UPDATE tp_document SET status = 0, parse_token = '" + token + "',"
        " updated_at = now() - interval '90 minutes'"
        f" WHERE id = {doc_id}")
    return token


def _row(page, name):
    return page.locator('[data-test="doc-table"] tbody tr').filter(has_text=name)


def _badge(row, text):
    """Transition-safe status badge locator.

    Element Plus swaps the tag with a zoom transition, so for ~300ms the old
    badge (leave frame) and the new badge (enter frame) both sit in the DOM.
    A bare [data-test="doc-status-tag"] locator then resolves to two nodes
    and strict mode aborts the wait even though the flip did happen.
    Filtering by the badge's own text keeps exactly one match per state.
    """
    return row.locator('[data-test="doc-status-tag"]').filter(has_text=text)


def test_zombie_reclaim_visible_and_reparse_door(page, collectors, api_client, uniq):
    pid = _mk_project(api_client, uniq)
    name = f"解析僵尸夹具{uniq}"
    doc_id = _upload_image(api_client, pid, name)
    _wait_terminal_parse(api_client, doc_id)
    old_token = _inject_zombie(doc_id, uniq)

    inject_user_token(page, "admin", ADMIN_PASSWORD)
    page.goto(f"{BASE_URL}/#/documents?projectId={pid}", wait_until="domcontentloaded")
    page.reload(wait_until="domcontentloaded")
    expect(page.locator('[data-test="doc-list-page"]')).to_be_visible(timeout=15000)

    row = _row(page, name)
    expect(row).to_be_visible(timeout=MOUNT_BUDGET_MS)

    # 1) badge present while the row is parsing
    expect(_badge(row, "解析中")).to_be_visible(timeout=MOUNT_BUDGET_MS)  # no-cjk-keep: rendered Chinese UI text is the assertion target

    # 2) zombie self-reclaim surfaces without any manual refresh: the stall
    #    sweeper flips the row and the quiet re-read carries it to screen.
    expect(_badge(row, "解析失败")).to_be_visible(timeout=PARSE_POLL_WAIT_S * 1000)

    # 3) the failed row offers the re-parse door; one click returns it to
    #    parsing under a fresh generation token.
    door = row.locator('[data-test="ra-reparse"]')
    if door.count() == 0:
        # action overflow: open the row's more-menu, then the door must be
        # reachable (explicit branch, never a silent skip)
        click_after_mount(row.locator('[data-test="ra-more"]'))
    expect(door).to_be_visible(timeout=5000)
    door.click()
    expect(_badge(row, "解析中")).to_be_visible(timeout=MOUNT_BUDGET_MS)  # no-cjk-keep: rendered Chinese UI text is the assertion target

    fresh = sql_query(f"SELECT parse_token FROM tp_document WHERE id = {doc_id}")
    assert fresh and not fresh.startswith(STALL_TOKEN), \
        f"重提未换发新代际令牌: {fresh!r}"

    assert_no_errors(collectors, "zombie reclaim + reparse door")
