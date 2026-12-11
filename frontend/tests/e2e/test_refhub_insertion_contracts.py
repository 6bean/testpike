"""Shared insert-reference door contracts on the real UI.

Five journeys, one per wired surface, covering the door acceptance list:
- case step editor: an ENV/DATA/CRED token inserted through the shared door
  survives the backend save gate (save accepted + round-trips back), and the
  ENV key list equals the live slot database;
- api-test console: no focused input -> the door shows the guidance and locks
  the rows; after focusing, the insertion lands in the focused slot;
- perf wizard: consumes the same door with an honest tab set (a pressure
  step only resolves ENV/DATA/CRED/VAR), and the insertion lands in the focused
  step field; the visibility rule of the shared door also applies here, so a
  step without variables hides its VAR tab once the probe confirms it empty;
- auth editor secret slots: the door is narrowed to the credential source, an
  inserted {{CRED:key}} token passes the server save gate and rehydrates
  after a route reload;
- login-state register: the extra-row template slot carries the same
  CRED-only door; the inserted token saves through the register door and
  round-trips back when the edit dialog reopens.

Real admin->core chain, no mocks; the project is purged in teardown.
"""
import json
import re

import pytest
from conftest import (BASE_URL, MOUNT_BUDGET_MS, assert_no_errors,
                      click_after_mount, pick_enum_option, sql_query)
from playwright.sync_api import expect
from script_seed import base_doc, mk_case, mk_project, open_detail, open_tree_dialog, save_doc
from test_immediate_test_tails import _ledger_row, expect_success_toast

pytestmark = pytest.mark.timeout(240)

PICKER = '[data-test="reference-picker"]'
NO_TARGET = '[data-test="ref-pick-no-target"]'
ROW_PREFIX = "ref-pick-row-"


def _ok(resp, what):
    assert resp.status_code == 200, f"{what} HTTP {resp.status_code}: {resp.text[:200]}"
    body = resp.json()
    assert body.get("code") == "0", f"{what} rejected: {body.get('msg')}"
    return body["data"]


def _alnum(uniq: str) -> str:
    return re.sub(r"[^A-Za-z0-9]", "", uniq)[:6].lower()


@pytest.fixture()
def refhub_seed(api_client, uniq):
    """One throwaway project owning env params, a data factory and a vault
    credential; env keys are ASCII so the shared whitelist accepts them."""
    u = _alnum(uniq)
    env_keys = [f"rv_a_{u}", f"rv_b_{u}"]
    pid = mk_project(api_client, u, tag="RH")
    env_body = _ok(api_client.post(f"/projects/{pid}/envs", json={
        "name": f"refhubEnv{u}", "envType": 2,
        "baseUrl": "http://localhost:8899",
        "configJson": json.dumps({k: str(i) for i, k in enumerate(env_keys)})}),
        "create env")
    env_id = int(env_body["id"] if isinstance(env_body, dict) else env_body)

    # ENV keys must really reach the live database, otherwise the picker-vs-DB
    # assertion below would pass vacuously on an empty list.
    stored = sql_query("select config_json::text from tp_project_env where id=%d" % env_id)
    assert stored and set(json.loads(stored)) == set(env_keys), \
        f"env config_json not stored as seeded: {stored[:120]}"

    _ok(api_client.post("/data-factories", json={
        "projectId": pid, "envId": env_id, "type": 3,
        "name": f"RefData{u}",
        "content": "# poolKey=ref\nimport json\nprint(json.dumps([1]))\n"}),
        "create data factory")

    _ok(api_client.post(f"/appauto/credentials?projectId={pid}", json={
        "projectId": pid, "name": f"refhub cred {u}",
        "credKey": f"refcred{u}", "secret": "e2e-placeholder"}),
        "create credential")

    yield {
        "pid": pid, "env_id": env_id,
        "env_keys": env_keys, "data_key": f"RefData{u}", "cred_key": f"refcred{u}",
    }
    api_client.delete(f"/projects/{pid}/purge?force=true")


def _open_picker(page, trigger: str):
    page.locator(trigger).first.click()
    picker = page.locator(PICKER)
    expect(picker).to_be_visible(timeout=MOUNT_BUDGET_MS)
    return picker


def _close_picker(page):
    page.keyboard.press("Escape")
    expect(page.locator(PICKER)).not_to_be_visible(timeout=8000)


def _pick_tab(picker, tab: str):
    picker.locator(f"#tab-{tab}").click()


def _picker_tab_ids(picker):
    return picker.evaluate(
        "() => [...document.querySelectorAll('%s .rp-tabs .el-tabs__item')].map(e => e.id)"
        % PICKER)


def _row_keys(picker, tab: str):
    # locator.evaluate hands the element to parameter one and the call arg to
    # parameter two; the first revision took only (sel), stringified the
    # element into the selector and threw a querySelectorAll SyntaxError.
    return picker.evaluate(
        "(el, sel) => [...el.querySelectorAll(sel + ' [data-test^=\"ref-pick-row-\"]')]"
        ".map(e => e.getAttribute('data-test').slice('ref-pick-row-'.length))",
        f'[data-test="ref-pick-rows-{tab.lower()}"]')


def test_refhub_case_editor_tokens_pass_save_gate_per_type(logged_in, collectors, api_client,
                                                           uniq, refhub_seed):
    """Case step editor: every inserted token keeps the canonical namespace
    shape and the backend save gate accepts all three types together."""
    page = logged_in
    seed = refhub_seed
    case_id = mk_case(api_client, seed["pid"], _alnum(uniq))
    save_doc(case_id, base_doc(case_id, _alnum(uniq)))

    open_detail(page, case_id)
    dialog = open_tree_dialog(page)
    dialog.locator('[data-test^="step-tree-row-"]').first.click()

    url_input = dialog.locator('[data-test="step-tree-field-url"] input.el-input__inner')
    expect(url_input).to_be_visible(timeout=MOUNT_BUDGET_MS)
    trigger = dialog.locator('[data-test="step-tree-insert-ref"]').first

    inserted = []
    for tab, key in (("ENV", seed["env_keys"][0]),
                     ("DATA", seed["data_key"]),
                     ("CRED", seed["cred_key"])):
        trigger.click()
        picker = page.locator(PICKER)
        expect(picker).to_be_visible(timeout=MOUNT_BUDGET_MS)
        if tab == "ENV":
            # acceptance item: the key list equals the live slot database;
            # rows stream in after the open probe, so pin presence first
            expect(picker.locator(
                f'[data-test="{ROW_PREFIX}{seed["env_keys"][0]}"]').first
            ).to_be_visible(timeout=15000)
            assert set(_row_keys(picker, "ENV")) == set(seed["env_keys"]), \
                "picker ENV rows drifted from the live env config"
        _pick_tab(picker, tab)
        picker.locator(f'[data-test="{ROW_PREFIX}{key}"]').click()
        expect(picker).not_to_be_visible(timeout=8000)
        inserted.append("{{%s:%s}}" % (tab, key))
        expect(url_input).to_have_value(
            re.compile(".*".join(re.escape(t) for t in inserted), re.S))

    dialog.locator('[data-test="step-tree-save"]').click()
    diff = page.locator('[data-test="step-tree-diff-dialog"]')
    expect(diff).to_be_visible(timeout=MOUNT_BUDGET_MS)
    page.locator('[data-test="step-tree-diff-confirm"]').click()
    expect(diff).not_to_be_visible(timeout=MOUNT_BUDGET_MS)

    # Round trip: reopen the editor; the script came back through the gate,
    # so every per-type token persisted verbatim.
    dialog2 = open_tree_dialog(page)
    dialog2.locator('[data-test^="step-tree-row-"]').first.click()
    url2 = dialog2.locator('[data-test="step-tree-field-url"] input.el-input__inner')
    expect(url2).to_have_value(
        re.compile(".*".join(re.escape(t) for t in inserted), re.S))
    assert_no_errors(collectors, "refhub case editor save gate")


def test_refhub_api_console_no_focus_guidance_then_insert(logged_in, collectors, refhub_seed):
    """API console: the door refuses to insert without a focused slot and
    points it out; after focusing the url field the insertion lands there."""
    page = logged_in
    seed = refhub_seed
    page.goto(f"{BASE_URL}/#/api-test?projectId={seed['pid']}", wait_until="domcontentloaded")
    trigger = '[data-test="apitest-insert-ref-btn"]'
    expect(page.locator(trigger)).to_be_visible(timeout=15000)

    picker = _open_picker(page, trigger)
    expect(picker.locator(NO_TARGET)).to_be_visible()
    # rows stream from the list endpoints after the dialog opens; wait for the
    # first one, then require every rendered row to be locked without a focus
    expect(picker.locator(".rp-row").first).to_be_visible(timeout=15000)
    assert picker.locator(".rp-row").count() == picker.locator(".rp-row[disabled]").count() > 0, \
        "rows must stay locked while the host has no focused input"
    _close_picker(page)

    # el-input forwards plain attrs to the native input, so the data-test
    # marker sits ON input.el-input__inner itself; keep the descendant form
    # as a union fallback in case the marker ends up on the wrapper.
    url_input = page.locator(
        '[data-test="apitest-url-path"] input.el-input__inner, '
        'input.el-input__inner[data-test="apitest-url-path"]')
    click_after_mount(url_input)
    url_input.fill("orders")
    picker = _open_picker(page, trigger)
    expect(picker.locator(NO_TARGET)).not_to_be_visible()
    _pick_tab(picker, "ENV")
    picker.locator(f'[data-test="{ROW_PREFIX}{seed["env_keys"][1]}"]').click()
    expect(page.locator(PICKER)).not_to_be_visible(timeout=8000)
    expect(url_input).to_have_value(f"orders{{{{ENV:{seed['env_keys'][1]}}}}}")
    assert_no_errors(collectors, "refhub api console focus slots")


def test_refhub_perf_wizard_door_shared_and_tab_honesty(logged_in, collectors, refhub_seed):
    """Perf wizard: the same shared door, tabs limited to what a pressure
    step resolves (no login-state / page-element fake paths), insertion lands
    in the focused step url."""
    page = logged_in
    seed = refhub_seed
    page.goto(f"{BASE_URL}/#/perf?projectId={seed['pid']}", wait_until="domcontentloaded")
    expect(page.locator('[data-test="perf-page"]')).to_be_visible(timeout=15000)
    click_after_mount(page.locator('[data-test="perf-create-btn"]'))
    expect(page.locator('[data-test="perf-wizard"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)

    # the door sits inside each step's collapsible params block; open the
    # first http.request step before reaching for the trigger
    toggle = page.locator('[data-test="pw-step-params-toggle-0"]')
    expect(toggle).to_be_visible(timeout=MOUNT_BUDGET_MS)
    toggle.click()
    trigger = '[data-test="pw-insert-ref-btn"]'
    picker = _open_picker(page, trigger)
    expect(picker.locator(NO_TARGET)).to_be_visible()
    # visibility rule: the fresh step owns no variables, so the VAR tab is
    # removed once its probe confirms the source empty (unprobed tabs stay
    # visible on purpose); SESSION/ELEM are never offered here because the
    # perf allow-set excludes them -- both causes keep the honest-set promise.
    expect(picker.locator("#tab-VAR")).to_have_count(0, timeout=15000)
    tab_ids = _picker_tab_ids(picker)
    assert tab_ids == ["tab-ENV", "tab-DATA", "tab-CRED"], \
        f"perf door tabs drifted from the honest set: {tab_ids}"
    _close_picker(page)

    # same attrs-forwarding caveat as the api console url field above
    step_url = page.locator(
        '[data-test="pw-step-url"] input.el-input__inner, '
        'input.el-input__inner[data-test="pw-step-url"]')
    step_url.click()
    step_url.fill("http://localhost:8899/")
    picker = _open_picker(page, trigger)
    expect(picker.locator(NO_TARGET)).not_to_be_visible()
    _pick_tab(picker, "ENV")
    picker.locator(f'[data-test="{ROW_PREFIX}{seed["env_keys"][0]}"]').click()
    expect(page.locator(PICKER)).not_to_be_visible(timeout=8000)
    expect(step_url).to_have_value(f"http://localhost:8899/{{{{ENV:{seed['env_keys'][0]}}}}}")
    assert_no_errors(collectors, "refhub perf wizard shared door")


def test_refhub_auth_editor_cred_door(logged_in, collectors, api_client, uniq, refhub_seed):
    """Auth editor: the door is narrowed to the credential source (ENV/DATA
    are seeded and non-empty yet must not appear), the inserted {{CRED:key}}
    token passes the server save gate and rehydrates after a route reload."""
    page = logged_in
    seed = refhub_seed
    col = _ok(api_client.post("/apitest/collections", json={
        "projectId": seed["pid"], "parentId": 0,
        "name": f"refhubAuthCol{_alnum(uniq)}", "tags": ""}), "create collection")
    col_id = col["id"] if isinstance(col, dict) else col
    req = _ok(api_client.post("/apitest/requests", json={
        "collectionId": int(col_id), "name": "auth door probe", "method": "GET",
        "urlPath": "/health", "headersJson": "[]", "bodyText": "",
        "authJson": "{}",
        "assertionsJson": '[{"type":"status","op":"equals","expect":200}]'}),
        "create request")
    req_id = int(req["id"] if isinstance(req, dict) else req)

    page.goto(f"{BASE_URL}/#/api-test?projectId={seed['pid']}", wait_until="domcontentloaded")
    row = page.locator(f'[data-test="apitest-request-row-{req_id}"]')
    expect(row).to_be_visible(timeout=MOUNT_BUDGET_MS)
    click_after_mount(row)
    page.locator('[data-test="auth-enable"]').click()
    pick_enum_option(page, "auth-type-select", "bearer")
    token_input = page.locator(
        '[data-test="auth-token"] input, input[data-test="auth-token"]').first
    expect(token_input).to_be_visible(timeout=MOUNT_BUDGET_MS)

    picker = _open_picker(page, '[data-test="auth-token-ref-btn"]')
    expect(picker.locator(NO_TARGET)).not_to_be_visible()
    # CRED-only allow set: the seeded ENV/DATA sources stay off this door
    assert _picker_tab_ids(picker) == ["tab-CRED"], \
        "auth door must list the credential source only"
    expect(picker.locator(
        f'[data-test="{ROW_PREFIX}{seed["cred_key"]}"]').first).to_be_visible(timeout=15000)
    picker.locator(f'[data-test="{ROW_PREFIX}{seed["cred_key"]}"]').click()
    expect(page.locator(PICKER)).not_to_be_visible(timeout=8000)
    expect(token_input).to_have_value(f"{{{{CRED:{seed['cred_key']}}}}}")

    page.locator('[data-test="apitest-save-btn"]').click()
    expect(page.locator(".el-message--success").first).to_contain_text(
        "已保存", timeout=15000)  # no-cjk-keep: rendered zh locale toasts are the assertion subject
    stored = sql_query(f"select auth_json from tp_apitest_request where id={req_id}")
    assert "{{CRED:" + seed["cred_key"] + "}}" in stored, \
        f"auth token form lost on the way to the database: {stored[:200]}"

    # rehydrate: leave the route and come back, the slot echoes the reference
    page.goto(f"{BASE_URL}/#/dashboard", wait_until="domcontentloaded")
    expect(page.locator('[data-test="my-project-table"]').first).to_be_visible(timeout=15000)
    page.goto(f"{BASE_URL}/#/api-test?projectId={seed['pid']}", wait_until="domcontentloaded")
    expect(row).to_be_visible(timeout=MOUNT_BUDGET_MS)
    click_after_mount(row)
    expect(page.locator('[data-test="auth-form-editor"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
    expect(page.locator(
        '[data-test="auth-token"] input, input[data-test="auth-token"]').first
    ).to_have_value(f"{{{{CRED:{seed['cred_key']}}}}}", timeout=MOUNT_BUDGET_MS)
    assert_no_errors(collectors, "refhub auth editor cred door")


def test_refhub_login_state_extra_row_cred_door(logged_in, collectors, api_client, uniq,
                                                refhub_seed):
    """Login-state register: the extra-row template slot carries the same
    CRED-only door; the inserted token saves through the register door and
    round-trips back when the edit dialog reopens."""
    page = logged_in
    seed = refhub_seed
    page.goto(f"{BASE_URL}/#/login-states?projectId={seed['pid']}",
              wait_until="domcontentloaded")
    click_after_mount(page.locator('[data-test="login-state-create-btn"]'))
    expect(page.locator('[data-test="login-state-create-dialog"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
    state_name = f"refhub-state-{_alnum(uniq)}"
    page.fill('[data-test="login-state-create-name"]', state_name)
    pick_enum_option(page, "login-state-create-kind", "token")

    def create_field(label_text):
        return (page.locator('[data-test="login-state-create-dialog"] .el-form-item')
                .filter(has_text=label_text).locator("input, textarea").first)

    create_field("引用键").fill(f"rhmain_{_alnum(uniq)}")  # no-cjk-keep: rendered zh form labels are the assertion subject
    create_field("凭据值").fill("rh-placeholder-secret")  # no-cjk-keep: rendered zh form labels are the assertion subject

    page.locator('[data-test="login-state-extra-ref-add"]').click()
    page.locator('[data-test="login-state-extra-ref-name-0"]').fill("X-Refhub")
    pick_enum_option(page, "login-state-extra-ref-cred-0", seed["cred_key"])
    template_input = page.locator(
        '[data-test="login-state-extra-ref-template-0"] input, '
        'input[data-test="login-state-extra-ref-template-0"]').first

    picker = _open_picker(page, '[data-test="login-state-extra-ref-pick-0"]')
    assert _picker_tab_ids(picker) == ["tab-CRED"], \
        "login-state extra-row door must list the credential source only"
    expect(picker.locator(
        f'[data-test="{ROW_PREFIX}{seed["cred_key"]}"]').first).to_be_visible(timeout=15000)
    picker.locator(f'[data-test="{ROW_PREFIX}{seed["cred_key"]}"]').click()
    expect(page.locator(PICKER)).not_to_be_visible(timeout=8000)
    expect(template_input).to_have_value(f"{{{{CRED:{seed['cred_key']}}}}}")

    page.locator('[data-test="login-state-create-submit"]').click()
    expect_success_toast(page, "已登记")  # no-cjk-keep: rendered zh locale toasts are the assertion subject

    # round trip through the register door: reopen the edit dialog
    ledger_row = _ledger_row(page, state_name)
    ledger_row.locator('[data-test="login-state-edit-btn"]').click()
    expect(page.locator('[data-test="login-state-edit-dialog"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
    expect(page.locator(
        '[data-test="login-state-extra-ref-template-0"] input, '
        'input[data-test="login-state-extra-ref-template-0"]').first
    ).to_have_value(f"{{{{CRED:{seed['cred_key']}}}}}", timeout=MOUNT_BUDGET_MS)
    page.keyboard.press("Escape")
    assert_no_errors(collectors, "refhub login-state extra-row cred door")


def test_refhub_case_inline_step_desc_door(logged_in, collectors, api_client, uniq, refhub_seed):
    """Case detail inline edit: every step-description row carries the shared
    door. The inserted ENV token appends to the row, survives the draft save
    (read back from the case door), and the description input stretches into
    the leftover row width instead of the old fixed 360px."""
    page = logged_in
    seed = refhub_seed
    case_id = mk_case(api_client, seed["pid"], _alnum(uniq))
    token = "{{ENV:%s}}" % seed["env_keys"][0]

    open_detail(page, case_id)
    page.locator('[data-test="detail-edit"]').click()
    row = page.locator('[data-test="detail-edit-steps"] .step-row').first
    desc = row.locator('[data-test="detail-edit-step-desc"] input.el-input__inner, '
                       'input.el-input__inner[data-test="detail-edit-step-desc"]').first
    expect(desc).to_be_visible(timeout=MOUNT_BUDGET_MS)
    page.wait_for_timeout(300)

    row_box = row.bounding_box()
    desc_box = desc.bounding_box()
    assert row_box and desc_box and desc_box["width"] >= row_box["width"] * 0.5, \
        f"description input does not stretch: {desc_box} within {row_box}"

    row.locator('[data-test="detail-edit-step-insert-ref"]').click()
    picker = page.locator(PICKER)
    expect(picker).to_be_visible(timeout=MOUNT_BUDGET_MS)
    expect(picker.locator(
        f'[data-test="{ROW_PREFIX}{seed["env_keys"][0]}"]').first).to_be_visible(timeout=15000)
    tabs = _picker_tab_ids(picker)
    assert "tab-SESSION" not in tabs and "tab-GLOBAL" not in tabs and "tab-RUN" not in tabs, \
        f"inline rows own no session-bind/global/run consumer, tabs leaked: {tabs}"
    _pick_tab(picker, "ENV")
    picker.locator(f'[data-test="{ROW_PREFIX}{seed["env_keys"][0]}"]').click()
    expect(picker).not_to_be_visible(timeout=8000)
    expect(desc).to_have_value(
        re.compile(re.escape("打开登录页") + ".*" + re.escape(token), re.S))  # no-cjk-keep: seeded zh step text is the assertion subject

    page.locator('[data-test="detail-save-draft"]').click()
    expect_success_toast(page, "已保存")  # no-cjk-keep: rendered zh locale toast is the assertion subject

    data = api_client.get(f"/cases/{case_id}").json()["data"]
    assert token in json.dumps(data, ensure_ascii=False), f"token lost on draft save: {data}"

    # reopen the edit form: the row reads the persisted token back
    open_detail(page, case_id)
    page.locator('[data-test="detail-edit"]').click()
    desc2 = page.locator('[data-test="detail-edit-steps"] .step-row').first.locator(
        '[data-test="detail-edit-step-desc"] input.el-input__inner, '
        'input.el-input__inner[data-test="detail-edit-step-desc"]').first
    expect(desc2).to_have_value(
        re.compile(re.escape(token), re.S), timeout=MOUNT_BUDGET_MS)
    assert_no_errors(collectors, "refhub case inline step desc door")
