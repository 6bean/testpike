"""Device-journey honest guidance E2E (real browser + real admin chain, no mocks).

Covers the factory-profile gap: the reserve-device quick journey has no device
supply on a fresh install, so the card must stop the user from staring at a dead
0/2 step (three-element guidance: named reason + literal menu path + a working
auto-count way out), and bringing a device into observable supply through the
guided path must move the count without any page reload.

Supply definition (observed-health rework): the dashboard probe counts
rows only (UNKNOWN decay ghosts and QUARANTINED seats never satisfy the
journey), so a wall registration alone is NOT supply — the row only counts once
an executor heartbeat observes it (the heartbeat channel matches the serial onto
the registered row, keeps its own identity, and flips it GREEN with a fresh
last_seen via the single recordProbeResult source).

Assertions (strict-testing §3 five checks):
1. the guide reads its state from the same UI source the dashboard probe uses:
   list(projectId) = project-owned rows UNION shared-seat rows (R34 design),
   narrowed to the observed-health supply the probe counts, so the honest
   contract is a branch, never an ambient assumption —
   zero observable supply: guide block present with all three elements, step
   marked "device required" (never fake-done), even when raw unobserved rows
   exist;
   any observable supply: guide retired, step honestly done (strict §5d: an
   "absent is legal" state must be asserted, not silently skipped);
2. first-visit overlay: the reserve-device entry carries the static hardware
   prerequisite tag;
3. guided way out is a true path in both branches: Device Wall -> register
   dialog -> save via the literal buttons the guidance names, then the real
   executor-heartbeat observation channel; on the zero branch the SPA return
   right after registration still shows the guide (register alone never fakes
   supply), and only the heartbeat-observed return retires it with the step
   done; on the supplied branch registration grows the raw list by exactly one
   unobserved row while the observable supply stays put until the same
   heartbeat moves it by one;
4. teardown deletes the created device through the same API mirror;
5. network/console/Issues zero tolerance throughout (collectors + assert_no_errors).
"""
import os
import uuid

import httpx
import pytest
from conftest import BASE_URL, MOUNT_BUDGET_MS, assert_no_errors, click_after_mount
from playwright.sync_api import expect

pytestmark = pytest.mark.timeout(300)

UNSEEN_STATES = ("UNKNOWN", "QUARANTINED")


def _ok(resp, what):
    assert resp.status_code == 200, f"{what} HTTP {resp.status_code}: {resp.text[:200]}"
    body = resp.json()
    assert body.get("code") == "0", f"{what} business failure: {body.get('msg')}"
    return body["data"]


def _available(rows):
    """The supply the dashboard probe counts: heartbeat-observed rows only."""
    return [r for r in rows if r.get("healthState") not in UNSEEN_STATES]


def _probe_project_id(api_client):
    me = _ok(api_client.get("/users/me"), "读取当前用户")
    projects = me.get("projects") or []
    assert projects, "account has no visible project to pin the journey probe"
    return projects[0]["projectId"]


def _sweep_own_prefix_rows(api_client, pid):
    """Setup sweep: reclaim only this spectrum's own GUIDE- prefix rows.

    A dead window between registration and teardown can leave a row behind;
    the entry re-reads the visible list and deletes exactly its own prefix.
    Rows of any other owner (baseline factory data, shared seats another
    chain enumerated) stay untouched — R93 guard."""
    rows = _ok(api_client.get("/appauto/devices", params={"projectId": pid}),
               "read device list for own-prefix sweep")
    for row in rows:
        if str(row.get("serial", "")).startswith("GUIDE-"):
            _ok(api_client.delete(f"/appauto/devices/{row['id']}"), "sweep own-prefix device rows")


def _heartbeat_observe(serial, project_id):
    """Move the row into observable supply through the real ingestion channel.

    Registers a throwaway executor on the interface plane and sends one
    heartbeat whose devices list carries the serial (protocol shape docs/03:
    {serial, state, deviceType, adbAddress?, model?, platform, hostOs,
    creatable} + deviceProjectScope). The serial matches the registered row
    through the ON CONFLICT identity, so the row keeps its own labels (no
    source:auto marker) and the decay channel never demotes a manually
    registered seat; the throwaway executor row itself ages out to offline
    via the resident scan like any silent runner."""
    api_base = os.environ.get("TP_API_BASE", "http://localhost:8082")
    ex_name = f"E2E-GUIDE-EXEC-{uuid.uuid4().hex[:8]}"
    reg = httpx.post(f"{api_base}/internal/executors/register", json={
        "name": ex_name, "groupIds": "1", "envIds": "10", "endTypes": "app",
        "browsers": "", "capacity": 1, "version": "1.0.0", "runningTasks": 0,
    }, timeout=15)
    assert reg.json().get("code") == "0", f"executor registration failed: {reg.text[:200]}"
    executor_id = reg.json()["data"]["executorId"]
    hb = httpx.post(f"{api_base}/internal/executors/heartbeat?executorId={executor_id}", json={
        "runningTasks": 0,
        "deviceProjectScope": str(project_id),
        "devices": [{
            "serial": serial, "state": "device", "deviceType": "EMULATOR",
            "adbAddress": None, "model": "guide-observed", "platform": "android",
            "hostOs": "linux", "creatable": True,
        }],
    }, timeout=15)
    assert hb.status_code == 200, f"heartbeat failed: {hb.text[:200]}"


def _register_via_guided_dialog(page, pid0, uniq):
    """Walk the literal way out the guidance names (Device Wall -> register)."""
    page.goto(f"{BASE_URL}/#/appauto/devices?projectId={pid0}", wait_until="domcontentloaded")
    expect(page.locator('[data-test="device-wall-page"]')).to_be_visible(timeout=15000)
    click_after_mount(page.locator('[data-test="device-wall-create-btn"]'))
    dialog = page.locator('[data-test="device-wall-dialog"]')
    expect(dialog).to_be_visible()
    dialog.locator('[data-test="device-wall-form-name"]').fill(f"指路验证机{uniq[:6]}")  # no-cjk-keep: fixture name rendered in the device wall
    dialog.locator('[data-test="device-wall-form-serial"]').fill(f"GUIDE-{uniq[:10]}")
    dialog.locator('[data-test="device-wall-form-type"]').click()
    page.locator('.el-select-dropdown:visible .el-select-dropdown__item', has_text="模拟器").first.click()  # no-cjk-keep: selects the zh option literal rendered by the type dropdown
    dialog.locator('[data-test="device-wall-dialog-save"]').click()
    expect(page.locator('.el-message--success')).to_be_visible(timeout=MOUNT_BUDGET_MS)


def test_device_journey_guidance_and_true_path_count_move(page, collectors, api_client, uniq):
    """Guidance state tracks the observable supply; the way out moves it."""
    pid0 = _probe_project_id(api_client)
    _sweep_own_prefix_rows(api_client, pid0)

    # Precondition comes from the same source the dashboard probe counts:
    # list(projectId) = project-owned UNION shared-seat rows (R34 design)
    # narrowed to heartbeat-observed rows (observed-health supply definition), so on a
    # machine whose only visible rows are decayed ghosts the honest guidance
    # state is still "device required" — asserted as an explicit branch
    # (strict §5d), never a silently skipped block and never a mutated
    # ambient row.
    devices_before = _ok(api_client.get("/appauto/devices", params={"projectId": pid0}),
                         "读取设备清单")
    supply_before = len(_available(devices_before))
    zero_supply = supply_before == 0

    _inject_admin_session(page)
    _goto_dashboard(page)
    card = page.locator('[data-test="journey-card-reserve-device"]')
    guide = card.locator('[data-test="journey-device-guide"]')
    step_done_tag = '[data-test="journey-step-reserve-device-devices"].step-done'
    step_need_tag = '[data-test="journey-step-need-device-reserve-device-devices"]'

    if not zero_supply:
        # Supplied branch: an observed seat is in supply -> guidance honestly
        # retired, device step honestly done (never the reverse fake pair).
        expect(guide).to_have_count(0, timeout=MOUNT_BUDGET_MS)
        expect(page.locator(step_done_tag)).to_be_visible(timeout=MOUNT_BUDGET_MS)
        assert page.locator(step_need_tag).count() == 0
        _register_via_guided_dialog(page, pid0, uniq)
        dev_rows = _ok(api_client.get("/appauto/devices", params={"projectId": pid0}),
                       "read device list after registration")
        assert len(dev_rows) == len(devices_before) + 1, \
            "registration did not land exactly one new visible row"
        created = next(r for r in dev_rows if str(r.get("serial", "")) == f"GUIDE-{uniq[:10]}")
        assert created["healthState"] == "UNKNOWN", \
            "a freshly registered seat must not be counted as observed supply"
        assert len(_available(dev_rows)) == supply_before, \
            "registration alone moved the observable supply before any heartbeat"
        try:
            _heartbeat_observe(f"GUIDE-{uniq[:10]}", pid0)
            dev_rows = _ok(api_client.get("/appauto/devices", params={"projectId": pid0}),
                           "read device list after heartbeat observation")
            assert len(_available(dev_rows)) == supply_before + 1, \
                "the heartbeat observation did not move the observable supply"
            page.locator('[data-test="menu-dashboard"]').first.click()
            expect(page.locator('[data-test="journey-cards-row"]')).to_be_visible(timeout=15000)
            expect(page.locator(step_done_tag)).to_be_visible(timeout=MOUNT_BUDGET_MS)
            assert page.locator(step_need_tag).count() == 0
        finally:
            _ok(api_client.delete(f"/appauto/devices/{created['id']}"), "delete the guided verification device")
        assert_no_errors(collectors)
        return

    # Zero-supply branch (factory profile, ghost rows allowed): guide present
    # with all three elements.
    expect(guide).to_be_visible(timeout=MOUNT_BUDGET_MS)
    # Element 1: the summary toggle names what is missing (never a bare 0/2 stare).
    toggle = card.locator('[data-test="journey-device-guide-toggle-reserve-device"]')
    expect(toggle).to_contain_text("当前项目未接入移动设备")  # no-cjk-keep: asserts zh UI copy literal
    # The route panel is collapsed behind the toggle; open it before reading
    # the literals (vision remediation B2 contract change).
    toggle.click()
    detail = guide.locator('[data-test="journey-device-guide-detail-reserve-device"]')
    expect(detail).to_be_visible()
    # Element 2: the path line carries the literal menu names of the real route.
    path_line = guide.locator(".guide-path").inner_text()
    for literal in ("APP 自动化", "设备墙", "注册设备"):
        assert literal in path_line, f"guidance path missing literal menu name {literal}: {path_line}"
    # Element 3: the way-out line must not push manual work onto the user.
    way_out = guide.locator(".guide-ayout").inner_text()
    assert "自动更新" in way_out
    # Honest step tag: device required, never rendered as done.
    step = page.locator(step_need_tag)
    expect(step).to_be_visible()
    assert page.locator(step_done_tag).count() == 0

    # ---- the guided way out is walkable: Device Wall -> Register Device ----
    _register_via_guided_dialog(page, pid0, uniq)

    dev_rows = _ok(api_client.get("/appauto/devices", params={"projectId": pid0}), "read device list after registration")
    assert len(dev_rows) == len(devices_before) + 1, "registration did not land exactly one device"
    dev_id = next(r["id"] for r in dev_rows if str(r.get("serial", "")) == f"GUIDE-{uniq[:10]}")
    try:
        # ---- SPA return right after registration: an unobserved row never
        # fakes supply — the guide stays with its honest reason (observed health).
        page.locator('[data-test="menu-dashboard"]').first.click()
        expect(page.locator('[data-test="journey-cards-row"]')).to_be_visible(timeout=15000)
        expect(card.locator('[data-test="journey-device-guide"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(page.locator(step_need_tag)).to_be_visible()
        assert page.locator(step_done_tag).count() == 0

        # ---- the real observation channel moves the count without reload ----
        _heartbeat_observe(f"GUIDE-{uniq[:10]}", pid0)
        # Leave and re-enter the dashboard route: a same-route menu click is a
        # no-op, and the journey probe only re-fires when the view remounts.
        page.goto(f"{BASE_URL}/#/appauto/devices?projectId={pid0}", wait_until="domcontentloaded")
        expect(page.locator('[data-test="device-wall-page"]')).to_be_visible(timeout=15000)
        page.locator('[data-test="menu-dashboard"]').first.click()
        expect(page.locator('[data-test="journey-cards-row"]')).to_be_visible(timeout=15000)
        guide_after = page.locator('[data-test="journey-card-reserve-device"] [data-test="journey-device-guide"]')
        expect(guide_after).to_have_count(0, timeout=MOUNT_BUDGET_MS)
        expect(page.locator(step_done_tag)).to_be_visible(timeout=5000)
        assert page.locator(step_need_tag).count() == 0
    finally:
        _ok(api_client.delete(f"/appauto/devices/{dev_id}"), "delete the guided verification device")

    assert_no_errors(collectors)


def _goto_dashboard(page):
    page.goto(f"{BASE_URL}/#/dashboard", wait_until="domcontentloaded")
    expect(page.locator('[data-test="journey-cards-row"]')).to_be_visible(timeout=15000)


def _inject_admin_session(page, *, keep_first_visit: bool = False):
    """Real admin login + token injection (conftest logged_in chronology).

    Land on the app origin first — localStorage is origin-bound, evaluating on
    about:blank raises SecurityError. keep_first_visit retires the dismissed
    flag *before* DashboardView mounts (the overlay decides on onMounted);
    the default marks the journey overlay as seen so it never overlays clicks."""
    from conftest import ADMIN_PASSWORD, api_login
    token = api_login("admin", ADMIN_PASSWORD)
    page.goto(f"{BASE_URL}/#/login", wait_until="domcontentloaded")
    if keep_first_visit:
        page.evaluate("""() => {
          localStorage.setItem('tp_access_token', '__TP_TOKEN__');
          localStorage.removeItem('tp_onboarding_dismissed');
        }""".replace("__TP_TOKEN__", token))
    else:
        page.evaluate("""() => {
          localStorage.setItem('tp_access_token', '__TP_TOKEN__');
          localStorage.setItem('tp_onboarding_dismissed', '1');
        }""".replace("__TP_TOKEN__", token))
    return token


def test_first_visit_overlay_marks_device_prerequisite(page, collectors):
    """First-visit overlay: reserve-device entry carries the static hardware tag."""
    _inject_admin_session(page, keep_first_visit=True)
    page.goto(f"{BASE_URL}/#/dashboard", wait_until="domcontentloaded")
    overlay = page.locator('[data-test="onboarding-overlay"]')
    expect(overlay).to_be_visible(timeout=15000)
    expect(overlay.locator('[data-test="onboarding-need-device-reserve-device"]')).to_be_visible()
    assert overlay.locator('[data-test^="onboarding-need-device-"]').count() == 1, \
        "the hardware tag belongs to the device journey only"
    click_after_mount(overlay.locator('[data-test="onboarding-dismiss"]'))
    page.wait_for_timeout(400)
    assert_no_errors(collectors)
