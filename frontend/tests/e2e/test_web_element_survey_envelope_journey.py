"""Survey envelope journey: the ledger page's survey door declares the
request verb, custom headers, a JSON body and a project login state, refuses
malformed input in place, and the dispatch round trip opens the shared tail
drawer while the frozen envelope lands on the session row.

Real chain: vite dev -> admin -> core Feign -> PostgreSQL. The dispatch test
targets a closed port so the asynchronously failing collection never enters
the LLM path; the envelope persistence and the tail window frames are what
this journey proves. The full collection terminal state is covered by the
survey tail window spec (same drawer component, separate fixture page).
"""
import json
import time
import uuid

import psycopg2

from web_element_ledger_kit import dsn
import pytest
from conftest import (MOUNT_BUDGET_MS, 
    assert_no_errors,
    nav_to,
    pick_project_in_header,
    seed_project,
    token_shaped_secret,
)
from issues_monitor import assert_no_browser_issues
from playwright.sync_api import expect

LEDGER_PAGE = "[data-test='web-element-ledger-page']"
DIALOG = "[data-test='ledger-survey-dialog']"
CLOSED_PORT_URL = "http://127.0.0.1:9/envelope-probe"
VIEWPORTS = ((1440, 900), (1280, 800))


@pytest.fixture()
def envelope_fixture(api_client):
    """Throwaway project plus one vault-backed login-state row.

    The login state registers through the real ledger door: a raw row insert
    carries no vault reference, so the try-one probe would refuse with the
    "re-register the state" guidance instead of replaying the frozen request
    (the row shape has to match what a real user's registration produces).
    """
    suffix = uuid.uuid4().hex[:8]
    name = f"e2e-yw-{suffix}"[:20]
    state_name = f"e2e-state-{suffix}"
    project_id = seed_project(api_client, suffix, "YW", display_name=name)
    registered = api_client.post(
        "/session-states",
        json={
            "projectId": project_id,
            "stateName": state_name,
            "kind": "token",
            "credKey": f"yw_{suffix}",
            "secret": token_shaped_secret(int(time.time()) + 86400),
            "accountLabel": "Envelope Journey Account",
        },
    )
    assert registered.status_code == 200 and registered.json().get("code") == "0", (
        f"login state registration failed: {registered.text[:300]}"
    )
    state_id = registered.json()["data"]
    yield {
        "project_id": project_id,
        "project_name": name,
        "state_name": state_name,
        "state_id": state_id,
    }
    # Remove the ledger row through its own door first: the delete runs its
    # project membership gate, and the scratch project below is about to go.
    api_client.delete(f"/session-states/{state_id}")
    with psycopg2.connect(dsn()) as conn, conn.cursor() as cur:
        cur.execute(
            "SELECT id FROM tp_explore_session WHERE project_id = %s",
            (project_id,),
        )
        session_ids = [r[0] for r in cur.fetchall()]
        if session_ids:
            cur.execute(
                "DELETE FROM tp_explore_step WHERE session_id = ANY(%s)",
                (session_ids,),
            )
            cur.execute(
                "DELETE FROM tp_ai_task_event WHERE job_ref = ANY(%s)",
                ([str(s) for s in session_ids],),
            )
        cur.execute(
            "DELETE FROM tp_explore_session WHERE project_id = %s", (project_id,)
        )
        # The probe journey files one draft card under the scratch project;
        # drop it with the project so repeat runs leave no orphan rows.
        cur.execute(
            "DELETE FROM tp_ai_chat_draft WHERE project_id = %s", (project_id,)
        )
        # The manage door retires the ledger row but keeps the vault row for
        # audit, so a scratch fixture has to sweep both before the project can
        # go (FK: the ledger row references the credential row).
        cur.execute(
            "DELETE FROM tp_login_state WHERE project_id = %s", (project_id,)
        )
        cur.execute("DELETE FROM tp_credential WHERE project_id = %s", (project_id,))
        # Membership rows come from the real create door (seed_project), so
        # the project row cannot go before them.
        cur.execute(
            "DELETE FROM tp_user_project WHERE project_id = %s", (project_id,)
        )
        cur.execute("DELETE FROM tp_project WHERE id = %s", (project_id,))
        conn.commit()


@pytest.fixture()
def survey_posts():
    collected = []
    return collected


def _watch_survey_posts(page, sink):
    page.on(
        "request",
        lambda req: sink.append(req.url)
        if "/api/v1/web-elements/survey" in req.url and req.method == "POST"
        else None,
    )


def _open_survey_dialog(page, fixture):
    nav_to(page, "页面元素库", "/web-elements", LEDGER_PAGE, submenu="设计用例")  # no-cjk-keep: rendered zh locale labels are the assertion subject
    pick_project_in_header(page, fixture["project_name"])
    door = page.locator("[data-test='ledger-survey-btn']")
    expect(door).to_be_enabled(timeout=15000)
    door.click()
    dialog = page.locator(DIALOG)
    expect(dialog).to_be_visible()
    return dialog


def _pick_method(page, method):
    # One page address answers one request shape, so the menu is single-select:
    # open it, pick the verb, and the field shows exactly that label.
    select = page.locator("[data-test='ledger-survey-method']")
    select.click()
    option = page.locator(
        ".el-select-dropdown:visible .el-select-dropdown__item:visible"
    ).filter(has_text=method).first
    option.click()
    expect(select).to_contain_text(method)


def _survey_field(page, attr_expr):
    """Resolve exactly one editable survey field.

    Element Plus forwards non-prop attributes (data-test) onto the native
    input/textarea, so the field node is normally the passthrough element
    itself; the wrapper form stays accepted for components that keep the
    attribute on their root element.
    """
    target = page.locator(
        f"input[{attr_expr}], textarea[{attr_expr}], "
        f"[{attr_expr}] input, [{attr_expr}] textarea"
    )
    expect(target).to_have_count(1)
    return target


def _header_name_fields(page):
    """One editable node per request-header row."""
    return page.locator(
        "input[data-test^='ledger-survey-header-name-'], "
        "[data-test^='ledger-survey-header-name-'] input"
    )


def _add_header(page, name, value):
    page.locator("[data-test='ledger-survey-header-add']").click()
    rows = _header_name_fields(page)
    index = rows.count() - 1
    rows.nth(index).fill(name)
    _survey_field(
        page, f"data-test='ledger-survey-header-value-{index}'"
    ).fill(value)
    return index


def _pick_login_state(page, state_name):
    select = page.locator("[data-test='ledger-survey-login-state']")
    select.click()
    page.locator(
        ".el-select-dropdown:visible .el-select-dropdown__item:visible"
    ).filter(has_text=state_name).first.click()
    expect(select).to_contain_text(state_name)


def _dialog_geometry(page):
    return page.evaluate(
        """() => {
          const dialog = document.querySelector("[data-test='ledger-survey-dialog']");
          const body = dialog.querySelector('.el-dialog__body');
          const box = dialog.getBoundingClientRect();
          return {
            bodyScroll: body.scrollHeight,
            bodyClient: body.clientHeight,
            bodyOverflowX: body.scrollWidth - body.clientWidth,
            top: box.top,
            bottom: box.bottom,
            viewportHeight: window.innerHeight,
            viewportWidth: window.innerWidth,
          };
        }"""
    )


def test_survey_envelope_form_refuses_bad_input_and_fits_two_viewports(
    logged_in, collectors, envelope_fixture, survey_posts
):
    page = logged_in
    _watch_survey_posts(page, survey_posts)
    _open_survey_dialog(page, envelope_fixture)

    _pick_method(page, "POST")
    # A write verb carries a body editor; a read verb must not show one.
    expect(page.locator("[data-test='ledger-survey-body-json']")).to_be_visible()
    # The URL is the first gate on submit; fill it so the header and body
    # refusals below are the ones under test, not the empty-URL guard.
    _survey_field(page, "data-test='ledger-survey-url'").fill(CLOSED_PORT_URL)

    # Duplicate header names are refused in place and name the offending key.
    _add_header(page, "X-Trace", "abc123")
    _add_header(page, "X-Trace", "def456")
    page.locator("[data-test='ledger-survey-submit']").click()
    expect(page.locator(".el-message--warning").first).to_contain_text(
        "X-Trace"
    )
    expect(page.locator(DIALOG)).to_be_visible()
    assert survey_posts == [], f"duplicate-header submit leaked POSTs: {survey_posts}"

    page.locator("[data-test='ledger-survey-header-remove-1']").click()
    _survey_field(page, "data-test='ledger-survey-body-json'").fill("{oops")
    # Let the duplicate-header refusal retire first: Element Plus keeps a toast
    # on screen for seconds, and ".first" would still resolve to the previous
    # sentence instead of this submit's refusal.
    expect(page.locator(".el-message--warning")).to_have_count(0, timeout=15000)
    page.locator("[data-test='ledger-survey-submit']").click()
    expect(
        page.locator(".el-message--warning").filter(
            has_text="请求体"  # no-cjk-keep: rendered zh locale sentence is the assertion subject
        ).first
    ).to_be_visible(timeout=MOUNT_BUDGET_MS)
    expect(page.locator(DIALOG)).to_be_visible()
    assert survey_posts == [], f"invalid-json submit leaked POSTs: {survey_posts}"

    _survey_field(page, "data-test='ledger-survey-body-json'").fill(
        '{"probe":"envelope"}'
    )
    _pick_login_state(page, envelope_fixture["state_name"])

    for width, height in VIEWPORTS:
        page.set_viewport_size({"width": width, "height": height})
        page.wait_for_timeout(200)
        gauge = _dialog_geometry(page)
        assert gauge["bodyScroll"] <= gauge["bodyClient"] + 1, (
            f"phantom vertical scrollbar in the survey dialog at {width}x{height}: {gauge}"
        )
        assert gauge["bodyOverflowX"] <= 1, (
            f"horizontal overflow in the survey dialog at {width}x{height}: {gauge}"
        )
        assert gauge["top"] >= 8 and gauge["viewportHeight"] - gauge["bottom"] >= 8, (
            f"survey dialog must keep edge gaps on both sides at {width}x{height}: {gauge}"
        )

    page.locator("[data-test='ledger-survey-cancel']").click()
    expect(page.locator(DIALOG)).to_be_hidden()
    assert survey_posts == [], f"cancelled form leaked POSTs: {survey_posts}"

    assert_no_errors(collectors, "survey envelope form refusals")
    assert_no_browser_issues(
        collectors["browser_issues"], "survey envelope form refusals"
    )


def test_survey_envelope_dispatch_opens_tail_and_records_frozen_request(
    logged_in, collectors, envelope_fixture
):
    page = logged_in
    _open_survey_dialog(page, envelope_fixture)

    _pick_method(page, "POST")
    _survey_field(page, "data-test='ledger-survey-url'").fill(CLOSED_PORT_URL)
    _add_header(page, "X-Trace", "abc123")
    _survey_field(page, "data-test='ledger-survey-body-json'").fill(
        '{"probe":"envelope"}'
    )
    _pick_login_state(page, envelope_fixture["state_name"])

    page.locator("[data-test='ledger-survey-submit']").click()

    # The tail drawer opens before the dispatch ack lands (state visible from
    # the submit click on, no manual refresh anywhere in the journey).
    expect(page.locator(DIALOG)).to_be_hidden()
    tail = page.locator("[data-test='ledger-survey-tail']")
    expect(tail).to_be_visible(timeout=15000)

    project_id = envelope_fixture["project_id"]
    deadline = time.time() + 45
    row = None
    while time.time() < deadline:
        with psycopg2.connect(dsn()) as conn, conn.cursor() as cur:
            cur.execute(
                "SELECT request_method, request_envelope, login_state_name "
                "FROM tp_explore_session WHERE project_id = %s "
                "ORDER BY id DESC LIMIT 1",
                (project_id,),
            )
            row = cur.fetchone()
        if row is not None:
            break
        page.wait_for_timeout(500)
    assert row is not None, "survey session row was never written"
    method, envelope, login_state_name = row
    assert method == "POST", f"frozen method drifted: {method}"
    assert login_state_name == envelope_fixture["state_name"], (
        f"login state handle drifted: {login_state_name}"
    )
    envelope_text = json.dumps(envelope)
    assert "X-Trace" in envelope_text and "abc123" in envelope_text, (
        f"custom header missing from the frozen envelope: {envelope_text}"
    )
    assert "probe" in envelope_text and "envelope" in envelope_text, (
        f"json body missing from the frozen envelope: {envelope_text}"
    )

    # The tail window follows the process: at least one event row renders
    # (the closed-port target fails fast, so the frame arrives quickly).
    expect(page.locator("[data-test^='task-tail-row-']").first).to_be_visible(
        timeout=60000
    )

    assert_no_errors(collectors, "survey envelope dispatch")
    assert_no_browser_issues(
        collectors["browser_issues"], "survey envelope dispatch"
    )


def test_survey_probe_failure_offers_case_draft_and_files_one_card(
    logged_in, collectors, envelope_fixture
):
    """The try-one door on a failed survey request names the cause, offers the
    draft conversion, and files exactly one pending case-write card."""
    page = logged_in
    project_id = envelope_fixture["project_id"]

    def draft_count():
        with psycopg2.connect(dsn()) as conn, conn.cursor() as cur:
            cur.execute(
                "SELECT count(*) FROM tp_ai_chat_draft WHERE project_id = %s",
                (project_id,),
            )
            return cur.fetchone()[0]

    before = draft_count()

    _open_survey_dialog(page, envelope_fixture)
    _pick_method(page, "POST")
    _survey_field(page, "data-test='ledger-survey-url'").fill(CLOSED_PORT_URL)
    _survey_field(page, "data-test='ledger-survey-body-json'").fill(
        '{"probe":"draft"}'
    )
    _pick_login_state(page, envelope_fixture["state_name"])

    page.locator("[data-test='ledger-survey-submit']").click()
    expect(page.locator(DIALOG)).to_be_hidden()
    expect(page.locator("[data-test='ledger-survey-tail']")).to_be_visible(
        timeout=15000
    )

    probe = page.locator("[data-test='ledger-survey-probe-btn']")
    expect(probe).to_be_visible(timeout=30000)
    probe.click()

    expect(page.locator("[data-test='ledger-survey-probe-result']")).to_be_visible(
        timeout=30000
    )
    guidance = page.locator("[data-test='ledger-survey-probe-guidance']")
    expect(guidance).to_be_visible(timeout=15000)
    assert guidance.inner_text().strip(), "failed try left the guidance line empty"

    actions = page.locator("[data-test='ledger-survey-probe-draft-actions']")
    expect(actions).to_be_visible(timeout=15000)
    page.locator("[data-test='ledger-survey-probe-to-draft']").click()

    deadline = time.time() + 30
    after = before
    while time.time() < deadline and after == before:
        after = draft_count()
        page.wait_for_timeout(500)
    assert after == before + 1, (
        f"draft card not filed exactly once: before={before} after={after}"
    )

    assert_no_errors(collectors, "survey probe draft conversion")
    assert_no_browser_issues(
        collectors["browser_issues"], "survey probe draft conversion"
    )
