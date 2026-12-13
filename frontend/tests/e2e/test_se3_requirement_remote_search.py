"""SE-3 acceptance: the generate page's requirement select searches on the server.

A project with more requirement points than one page (60 > the 50-row page) must
still offer every point through keyword search, and a prefilled id outside the
first page must keep its label. Both were broken while the select loaded one
fixed page and filtered locally.
"""
import httpx
import pytest
from playwright.sync_api import expect

from conftest import (
    API_BASE,
    ADMIN_USERNAME,
    ADMIN_PASSWORD,
    BASE_URL,
    assert_no_errors,
)
from conftest import MOUNT_BUDGET_MS
from conftest import click_after_mount

pytestmark = pytest.mark.timeout(600)

REQUIREMENT_COUNT = 60


def _login() -> str:
    r = httpx.post(
        f"{API_BASE}/auth/login",
        json={"username": ADMIN_USERNAME, "password": ADMIN_PASSWORD},
        timeout=10,
    )
    assert r.status_code == 200, f"登录失败: {r.status_code} {r.text[:300]}"
    return r.json()["data"]["accessToken"]


def _mk_project(api, uniq):
    name = f"SE3选择框_{uniq}"
    r = api.post("/projects", json={"name": name, "code": f"SE3{uniq[:6].upper()}"})
    assert r.status_code == 200, f"创建项目失败: {r.status_code} {r.text[:300]}"
    body = r.json()
    assert body.get("code") == "0", f"创建项目业务失败: {body.get('msg')}"
    payload = body["data"]
    pid = payload if isinstance(payload, int) else payload["id"]
    return pid, name


def _mk_requirements(pid, token) -> list[dict]:
    headers = {"Authorization": f"Bearer {token}"}
    created = []
    with httpx.Client(timeout=20) as client:
        for i in range(REQUIREMENT_COUNT):
            r = client.post(
                f"{API_BASE}/projects/{pid}/requirements",
                json={"title": f"SE3需求点{i:02d}", "source": 1},
                headers=headers,
            )
            assert r.status_code == 200, f"创建需求点失败 #{i}: {r.status_code} {r.text[:300]}"
            body = r.json()
            assert body.get("code") == "0", f"创建需求点业务失败 #{i}: {body.get('msg')}"
            payload = body["data"]
            created.append(payload if isinstance(payload, dict) else {"id": payload, "title": f"SE3需求点{i:02d}"})
    return created


def test_requirement_select_searches_beyond_the_first_page(logged_in, api_client, collectors, uniq):
    page = logged_in
    pid, _name = _mk_project(api_client, uniq)
    token = _login()
    created = _mk_requirements(pid, token)
    # The newest point sits past the first server page; only a server-side search can reach it.
    tail = created[-1]
    tail_title = tail["title"]

    page.goto(f"{BASE_URL}/#/ai/generate?projectId={pid}", wait_until="domcontentloaded")
    page.reload(wait_until="domcontentloaded")
    expect(page.locator('[data-test="ai-gen-form"]')).to_be_visible(timeout=15000)

    select = page.locator('[data-test="ai-gen-requirement-select"]')
    expect(select).to_be_visible(timeout=MOUNT_BUDGET_MS)
    click_after_mount(select)
    select.locator("input").first.fill(tail_title)

    option = page.locator(f'.el-select-dropdown:visible .el-select-dropdown__item:has-text("{tail_title}")').first
    expect(option).to_be_visible(timeout=15000)
    option.click()
    expect(select).to_contain_text(tail_title, timeout=MOUNT_BUDGET_MS)

    assert_no_errors(collectors, "requirement select remote search")


def test_prefilled_requirement_outside_first_page_keeps_its_label(logged_in, api_client, collectors, uniq):
    page = logged_in
    pid, _name = _mk_project(api_client, uniq)
    token = _login()
    created = _mk_requirements(pid, token)
    tail = created[-1]

    # Deep-link prefill arrives before any search: the label must resolve even
    # though the row is not on the first page.
    page.goto(
        f"{BASE_URL}/#/ai/generate?projectId={pid}&requirementId={tail['id']}",
        wait_until="domcontentloaded",
    )
    page.reload(wait_until="domcontentloaded")
    expect(page.locator('[data-test="ai-gen-form"]')).to_be_visible(timeout=15000)
    expect(page.locator('[data-test="ai-gen-requirement-select"]')).to_contain_text(tail["title"], timeout=15000)

    assert_no_errors(collectors, "requirement prefill label")
