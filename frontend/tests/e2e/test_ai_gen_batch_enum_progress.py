"""Acceptance journey for the pre-submit scenario enumeration progress panel.

Batch mode with ten requirement lines, each enumeration POST slowed by a
browser-side network latency (the real chain still answers — the delay only
widens the window that used to be blind). Proves the three red-line items of
the incident report: the detail panel is visible within two seconds of the
click (local render, not the network), the settled-row count grows
monotonically through at least three observed increments, and the stage badge
switches when the cost-confirm dialog opens while the detail list stays
reviewable.
"""

import os
import time

import httpx
import pytest
from playwright.sync_api import expect

from conftest import (
    click_after_mount,
    MOUNT_BUDGET_MS,
    assert_no_errors,
    API_BASE,
    BASE_URL,
    ADMIN_USERNAME,
    ADMIN_PASSWORD,
)

# Ten rows behind an >=8s browser-side lane plus the real LLM enumeration
# cost; the dialog wait budget keeps the whole journey inside the window
# timeout. The lane lives in Chromium, not in a route handler: a python sleep
# inside a sync-API handler blocks the driver loop and poisons every timing
# measured after the click.
pytestmark = pytest.mark.timeout(1500)

ENUM_LANE_LATENCY_MS = max(8000, int(float(os.environ.get("XD_ENUM_LANE_LATENCY_MS", "8000"))))
ENUM_ROWS = 10
FIRST_FRAME_MS = 2000
ROW_GROW_BUDGET_S = 240
DIALOG_BUDGET_MS = 900_000


def _login() -> str:
    r = httpx.post(
        f"{API_BASE}/auth/login",
        json={"username": ADMIN_USERNAME, "password": ADMIN_PASSWORD},
        timeout=10,
    )
    assert r.status_code == 200, f"登录失败: {r.status_code} {r.text[:300]}"
    return r.json()["data"]["accessToken"]


def _mk_project(api, uniq):
    name = f"XD枚举进度项目_{uniq}"
    code = f"XD{uniq[:6].upper()}"
    r = api.post("/projects", json={"name": name, "code": code})
    assert r.status_code == 200, f"创建项目失败: {r.status_code} {r.text[:300]}"
    body = r.json()
    assert body.get("code") == "0", f"创建项目业务失败: {body.get('msg')}"
    return body["data"], name


def _wait_count_growth(rows, prev, budget_s, label):
    """Block until the settled-row count strictly exceeds ``prev``.

    A hard wait with a budget — the assertion can never vacuously pass on an
    empty conditional branch, the incident acceptance forbids that shape."""
    end = time.monotonic() + budget_s
    while time.monotonic() < end:
        current = rows.count()
        assert current >= prev, f"{label}: 明细行数回退 {prev} -> {current}（禁止收缩）"
        if current > prev:
            return current
        time.sleep(2)
    raise AssertionError(f"{label}: 枚举明细在 {budget_s}s 内未从 {prev} 行增长")


def test_batch_enum_progress_visible_and_monotonic(logged_in, api_client, collectors, uniq):
    page = logged_in
    pid, pname = _mk_project(api_client, uniq)
    page.goto(f"{BASE_URL}/#/ai/generate?projectId={pid}", wait_until="domcontentloaded")
    page.reload(wait_until="domcontentloaded")
    expect(page.locator('[data-test="ai-gen-form"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)

    # Batch mode + ten filled requirement lines.
    click_after_mount(page.locator('[data-test="ai-gen-mode"]').get_by_text("批量").first)  # no-cjk-keep: rendered Chinese UI text is the selector target
    expect(page.locator('[data-test="ai-gen-batch-form"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
    for _ in range(ENUM_ROWS - 1):
        page.locator('[data-test="ai-gen-batch-add"]').click()
    expect(page.locator('[data-test="ai-gen-batch-add"]')).to_be_visible()
    for i in range(ENUM_ROWS):
        page.locator(f'[data-test="ai-gen-batch-input-{i}"]').fill(
            f"在线支付功能_行{i + 1}_{uniq}：支持微信与支付宝两种支付方式，"
            "支付成功后订单状态变为已支付，超时未支付自动关单，重复支付需拦截"
        )

    # Slow lane, browser side: Chromium network latency delays every request
    # without touching the driver thread, so timings after the click stay
    # truthful. The responses remain real (preview rows land server-side),
    # only the wall window between click and dialog is stretched to a
    # measurable length. Started right before the click so the page/vite
    # traffic earlier in the journey is not slowed.
    cdp = page.context.new_cdp_session(page)
    cdp.send("Network.enable")
    cdp.send(
        "Network.emulateNetworkConditions",
        {
            "offline": False,
            "latency": ENUM_LANE_LATENCY_MS,
            "downloadThroughput": -1,
            "uploadThroughput": -1,
        },
    )

    t_click = time.monotonic()
    page.locator('[data-test="ai-gen-batch-submit"]').click()

    # Acceptance section 4 item 3: the first progress frame is a local render — the panel
    # must be visible within 2s, long before any enumeration row settles.
    panel = page.locator('[data-test="ai-gen-enum-progress"]')
    expect(panel).to_be_visible(timeout=FIRST_FRAME_MS)
    elapsed_ms = (time.monotonic() - t_click) * 1000
    assert elapsed_ms <= FIRST_FRAME_MS + 1000, f"首响超预算: {elapsed_ms:.0f}ms"
    badge = page.locator('[data-test="ai-gen-enum-badge"]')
    expect(badge).to_contain_text("枚举中", timeout=3000)
    expect(badge).to_contain_text(f"/{ENUM_ROWS}")

    # Acceptance section 4 item 1: settled detail rows grow monotonically — three strict
    # increments observed, never a shrink, no conditional-assert vacuity.
    rows = page.locator('[data-test^="ai-gen-enum-row-"]')
    c1 = _wait_count_growth(rows, 0, ROW_GROW_BUDGET_S, "第一增长")
    c2 = _wait_count_growth(rows, c1, ROW_GROW_BUDGET_S, "第二增长")
    c3 = _wait_count_growth(rows, c2, ROW_GROW_BUDGET_S, "第三增长")
    assert c1 >= 1 and c2 > c1 and c3 > c2, f"计数须严格单调: {c1} {c2} {c3}"

    # The pass runs to completion behind the growth window; when the estimate
    # lands, the cost-confirm dialog opens and the stage badge switches while
    # the detail list stays on screen (terminal fold-up keeps visibility).
    dialog = page.locator(".el-message-box")
    expect(dialog).to_be_visible(timeout=DIALOG_BUDGET_MS)
    stage = page.locator('[data-test="ai-gen-enum-stage"]')
    expect(stage).to_contain_text("枚举已完成", timeout=5000)
    expect(badge).to_contain_text("枚举结束", timeout=5000)
    expect(panel).to_be_visible()
    expect(rows).not_to_have_count(0, timeout=5000)

    # Lane over: restore normal network conditions and detach the CDP session
    # so the cancel click and the quiet re-reads behind it stay real-time.
    cdp.send(
        "Network.emulateNetworkConditions",
        {
            "offline": False,
            "latency": 0,
            "downloadThroughput": -1,
            "uploadThroughput": -1,
        },
    )
    cdp.detach()

    # Cancel the human cost gate — this spec verifies progress visibility,
    # not submission, and must not launch paid generation tasks. The cancel
    # button renders as the zh-CN "think again" label, not a generic cancel word.
    page.locator('.el-message-box__btns button:has-text("再想想")').first.click()
    expect(dialog).to_be_hidden(timeout=MOUNT_BUDGET_MS)

    assert_no_errors(collectors, "XD 批量枚举进度可见性")
