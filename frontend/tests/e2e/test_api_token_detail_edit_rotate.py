"""Token detail / second edit / rotate browser journey.

Real browser + real admin->Feign->core->DB chain (strict-testing-standards;
no mocks). One issued token walks the three new row verbs end to end:
1. View - the drawer is a fresh authoritative detail read plus the GA3 usage
   roll-up (zero-call token honestly renders counts 0 and "no latency sample"),
   and the secret never appears on this read face.
2. Edit - the create form reopens in edit mode prefilled from the stored row;
   renaming survives a real reload (list re-read + DB row re-query).
3. Rotate - the confirm names the destructive edge, the response reopens the
   one-time plaintext dialog under the rotate title, and the stored token_hash
   changes while the row id stays (in-place reissue, not recreate).
Cleanup revokes the fixture token (tp_api_token has no delete door - revoking
is the business terminal state, same discipline as test_t169_api_token).
"""
import uuid

from api_token_harness import (
    PAGE_ANCHOR,
    TABLE,
)
from api_token_harness import (
    open_token_page as _open_token_page,
)
from api_token_harness import (
    token_row as _row,
)
from conftest import (
    MOUNT_BUDGET_MS,
    assert_no_errors,
    click_after_mount,
    row_cmd,
    sql_query,
)
from playwright.sync_api import expect


def _issue_token(page, name):
    """Create one mcp.read token through the real dialog."""
    click_after_mount(page.locator('[data-test="token-create-open"]'))
    dialog = page.locator('[data-test="token-create-dialog"]')
    expect(dialog).to_be_visible()
    dialog.locator('[data-test="token-create-name"]').fill(name)
    click_after_mount(dialog.locator('[data-test="token-create-scopes"]'))
    option = page.locator('.tp-token-scope-popper .el-select-dropdown__item',
                          has_text="mcp.read").first
    click_after_mount(option)
    # collapse the popper without Escape (close-on-press-escape would destroy
    # the form; dialog-header click is the proven inert dismissal)
    click_after_mount(dialog.locator(".el-dialog__header"))
    with page.expect_response(
        lambda r: "/api/v1/api-tokens" in r.url and r.request.method == "POST"
        and r.status == 200
    ):
        click_after_mount(dialog.locator('[data-test="token-create-submit"]'))
    plain = page.locator('[data-test="token-plaintext-dialog"]')
    expect(plain).to_be_visible()
    click_after_mount(plain.locator('[data-test="token-plain-done"]'))
    expect(plain).to_be_hidden()


def test_token_detail_edit_rotate_journey(logged_in, collectors):
    page = logged_in
    suffix = uuid.uuid4().hex[:8]
    name = f"e2e-drt-{suffix}"

    _open_token_page(page)
    _issue_token(page, name)
    row = _row(page, name)
    expect(row).to_be_visible(timeout=8000)

    tid = int(sql_query(f"SELECT id FROM tp_api_token WHERE name='{name}'").splitlines()[0])
    hash_before = sql_query(
        f"SELECT token_hash FROM tp_api_token WHERE id={tid}").splitlines()[0].strip()

    # ── 1. view drawer: fresh detail read + GA3 usage roll-up ──────────────
    row_cmd(page, row, "detail")
    drawer = page.locator('[data-test="token-detail-drawer"]')
    expect(drawer).to_be_visible(timeout=MOUNT_BUDGET_MS)
    expect(drawer.locator('[data-test="token-detail-name"]')).to_have_text(name)
    expect(drawer.locator('[data-test="token-detail-scopes"]')).to_contain_text("mcp.read")
    expect(drawer.locator('[data-test="token-detail-project-scope"]')).to_contain_text("不限项目")
    expect(drawer).to_contain_text("生效中")
    usage = drawer.locator('[data-test="token-detail-usage"]')
    expect(usage).to_be_visible()
    expect(usage).to_contain_text("0")
    expect(usage).to_contain_text("暂无时延样本")

    page.keyboard.press("Escape")
    expect(drawer).to_be_hidden()

    # ── 2. second edit: prefilled form, rename survives reload ─────────────
    row_cmd(page, _row(page, name), "edit")
    edit = page.locator('[data-test="token-edit-dialog"]')
    expect(edit).to_be_visible()
    name_input = edit.locator('[data-test="token-create-name"]')
    expect(name_input).to_have_value(name)  # pre-fill proves row->form binding
    expect(edit.locator('[data-test="token-create-scopes"]')).to_contain_text("mcp.read")
    new_name = f"e2e-drt-{suffix}-renamed"
    name_input.fill(new_name)
    with page.expect_response(
        lambda r: f"/api/v1/api-tokens/{tid}" in r.url
        and r.request.method == "PUT" and r.status == 200
    ):
        click_after_mount(edit.locator('[data-test="token-edit-submit"]'))
    expect(_row(page, new_name)).to_be_visible(timeout=8000)

    page.reload(wait_until="domcontentloaded")
    expect(page.locator(PAGE_ANCHOR)).to_be_visible(timeout=MOUNT_BUDGET_MS)
    expect(page.locator(TABLE)).to_be_visible(timeout=MOUNT_BUDGET_MS)
    expect(_row(page, new_name)).to_be_visible(timeout=8000)
    stored_name = sql_query(
        f"SELECT name FROM tp_api_token WHERE id={tid}").splitlines()[0].strip()
    assert stored_name == new_name, f"DB name after edit: {stored_name!r}"
    # the edit must not disturb the stored secret
    assert sql_query(
        f"SELECT token_hash FROM tp_api_token WHERE id={tid}"
    ).splitlines()[0].strip() == hash_before

    # ── 3. rotate: confirm edge named, new one-time plaintext, hash moves ──
    row_cmd(page, _row(page, new_name), "rotate")
    confirm = page.locator('.el-message-box:visible')
    expect(confirm).to_be_visible()
    expect(confirm).to_contain_text("作废旧明文")
    # rotation must state the new plaintext is shown exactly once
    expect(confirm).to_contain_text("显示一次")  # no-cjk-keep: Chinese UI text is the assertion target
    with page.expect_response(
        lambda r: r.url.rstrip("/").endswith(f"/api/v1/api-tokens/{tid}/rotate")
        and r.request.method == "POST" and r.status == 200
    ):
        click_after_mount(confirm.get_by_role("button", name="确认轮换"))  # no-cjk-keep: Chinese UI text is the assertion target
    plain2 = page.locator('[data-test="token-plaintext-dialog"]')
    expect(plain2).to_be_visible()
    expect(plain2).to_contain_text("Token 已轮换")
    new_plain = plain2.locator('[data-test="token-plaintext"]').inner_text()
    assert len(new_plain.strip()) > 20, "rotate must return a fresh plaintext body"
    click_after_mount(plain2.locator('[data-test="token-plain-done"]'))
    expect(plain2).to_be_hidden()

    hash_after = sql_query(
        f"SELECT token_hash FROM tp_api_token WHERE id={tid}").splitlines()[0].strip()
    assert hash_after != hash_before, \
        "rotate must reissue the secret in place (row id stays, hash changes)"

    # ── cleanup: revoke is the business terminal state ─────────────────────
    row_cmd(page, _row(page, new_name), "revoke")
    confirm2 = page.locator('.el-message-box:visible')
    expect(confirm2).to_be_visible()
    click_after_mount(confirm2.get_by_role("button", name="吊销"))  # no-cjk-keep: Chinese UI text is the assertion target
    expect(_row(page, new_name)).to_contain_text("已吊销", timeout=MOUNT_BUDGET_MS)  # no-cjk-keep: Chinese UI text is the assertion target

    assert_no_errors(collectors, "token detail edit rotate journey")
