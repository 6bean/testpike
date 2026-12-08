# -*- coding: utf-8 -*-
""" repayment door: R81 zero-phantom-scrollbar gauge on the app-automation
door family (packages, credentials, devices + onboard wizard, elements,
engine center, popup rules, reservation calendar).

Form is the single-source gauge from dialog_geom.py through the shared R81
preamble r81_doors_shared (R40 — import block and the navigation race guard
live there, not here). Real chain only: preview build -> admin 8081 -> core
Feign -> PostgreSQL. Door-wise zero writes: every door is opened, measured,
then dismissed with Escape, so no credential, element, engine config,
popup-rule learning task or reservation row is ever created.
The only writes are throwaway rows seeded through the API (a project, one
package row and one device row; project deletion cascades plus explicit
fixture deletes, R37 baseline intact).

Doors exercised:
 1. app package create — package-create-dialog (escape, never saved);
 2. credential create — credential-dialog (secret never typed);
 3. device create — device-wall-dialog (escape);
 4. onboard wizard — onboard-wizard dialog on the device wall page
 (800px step dialog, closed on step one);
 5. element create — element-form-dialog (escape);
 6. engine support — engine-support-drawer (720px, empty-support
 branch must not reserve a scroll gutter);
 7. engine manage — engine-manage-drawer over a baseline engine
 (factory seed holds 8 rows; drawer opened, no
 save click);
 8. platform manage — platform-manage-drawer over a baseline platform
 row (9 rows seeded, read-only visit);
 9. popup rule learn — popup-rule-learn-dialog (task list is a read,
 submit never pressed);
 10. reservation create — reservation-create-dialog (escape, no slot is
 booked);
 11. package upload — row-form door: package-upload-dialog over a
 seeded package row (target echo asserted, file
 never picked, cancel closes);
 12. reservation booking — row-form door: reservation-create-dialog with a
 seeded device row so the device select holds a
 real option (picked, then escape, nothing
 booked).

Three zero-tolerance checks ride every journey: 4xx/5xx, console
error/warning, browser Issues (assert_no_errors bundles all three).
"""
from conftest import MOUNT_BUDGET_MS  # shared mount visibility budget defined in conftest
from r81_doors_shared import (  # noqa: F401  (single-source preamble)
    assert_dialog_zero_phantom_scrollbar,
    assert_no_errors,
    dismiss_door as _dismiss,
    expect,
    open_page as _open_page,
    pytestmark,
)


def _mk_project(api_client, uniq, tag):
    r = api_client.post("/projects", json={
        "name": f"R81 appauto {tag} {uniq[:6]}", "code": f"R81{tag}{uniq[:6]}"})
    assert r.json().get("code") == "0", f"project seed failed: {r.text[:300]}"
    d = r.json()["data"]
    return d["id"] if isinstance(d, dict) else d


def _drop_project(api_client, pid):
    if pid:
        api_client.delete(f"/projects/{pid}")


def _mk_package(api_client, pid, uniq):
    r = api_client.post("/appauto/packages", json={
        "projectId": pid,
        "name": f"R81 upload {uniq[:6]}",
        "packageName": f"com.r81.fixture{uniq[:8]}",
    })
    assert r.json().get("code") == "0", f"package seed failed: {r.text[:300]}"
    d = r.json()["data"]
    return d["id"] if isinstance(d, dict) else d


def _mk_device(api_client, pid, uniq):
    r = api_client.post("/appauto/devices", json={
        "projectId": pid,
        "name": f"R81 fixture {uniq[:6]}",
        "serial": f"r81-{uniq[:10]}",
        "deviceType": "ADB",
        "adbAddress": "127.0.0.1:5555",
        "labels": ["r81-fixture"],
    })
    assert r.json().get("code") == "0", f"device seed failed: {r.text[:300]}"
    d = r.json()["data"]
    return d["id"] if isinstance(d, dict) else d


def test_r81_package_credential_doors(logged_in, collectors, api_client, uniq):
    page = logged_in
    pid = None
    try:
        pid = _mk_project(api_client, uniq, "PC")
        _open_page(page, f"appauto/packages?projectId={pid}", "app-package-page")

        # door 1: package create dialog (escape before any file pick)
        btn = page.locator("[data-test='package-create-btn']")
        expect(btn).to_be_enabled(timeout=MOUNT_BUDGET_MS)
        btn.click()
        dlg = "[data-test='package-create-dialog']"
        expect(page.locator(dlg)).to_be_visible(timeout=MOUNT_BUDGET_MS)
        assert_dialog_zero_phantom_scrollbar(page, dlg)
        _dismiss(page, dlg)

        # door 2: credential create dialog (secret field never typed)
        _open_page(page, f"appauto/credentials?projectId={pid}",
                   "credential-filter-bar")
        btn = page.locator("[data-test='credential-create-btn']")
        expect(btn).to_be_enabled(timeout=MOUNT_BUDGET_MS)
        btn.click()
        dlg = "[data-test='credential-dialog']"
        expect(page.locator(dlg)).to_be_visible(timeout=MOUNT_BUDGET_MS)
        assert_dialog_zero_phantom_scrollbar(page, dlg)
        _dismiss(page, dlg)

        assert_no_errors(collectors)
    finally:
        _drop_project(api_client, pid)


def test_r81_device_wall_doors(logged_in, collectors, api_client, uniq):
    page = logged_in
    pid = None
    try:
        pid = _mk_project(api_client, uniq, "DW")
        _open_page(page, f"appauto/devices?projectId={pid}", "device-wall-filter-bar")

        # door 3: device register dialog (escape, nothing registered)
        btn = page.locator("[data-test='device-wall-create-btn']")
        expect(btn).to_be_enabled(timeout=MOUNT_BUDGET_MS)
        btn.click()
        dlg = "[data-test='device-wall-dialog']"
        expect(page.locator(dlg)).to_be_visible(timeout=MOUNT_BUDGET_MS)
        assert_dialog_zero_phantom_scrollbar(page, dlg)
        _dismiss(page, dlg)

        # door 4: onboard wizard dialog (closed on the first step)
        btn = page.locator("[data-test='device-wall-onboard-btn']")
        expect(btn).to_be_enabled(timeout=MOUNT_BUDGET_MS)
        btn.click()
        wiz = "[data-test='onboard-wizard']"
        expect(page.locator(wiz)).to_be_visible(timeout=MOUNT_BUDGET_MS)
        assert_dialog_zero_phantom_scrollbar(page, wiz)
        _dismiss(page, wiz)

        assert_no_errors(collectors)
    finally:
        _drop_project(api_client, pid)


def test_r81_element_engine_doors(logged_in, collectors, api_client, uniq):
    page = logged_in
    pid = None
    try:
        pid = _mk_project(api_client, uniq, "EE")
        _open_page(page, f"appauto/elements?projectId={pid}", "element-library-page")

        # door 5: element define dialog (escape, no locator saved)
        btn = page.locator("[data-test='element-create-btn']")
        expect(btn).to_be_enabled(timeout=MOUNT_BUDGET_MS)
        btn.click()
        dlg = "[data-test='element-form-dialog']"
        expect(page.locator(dlg)).to_be_visible(timeout=MOUNT_BUDGET_MS)
        assert_dialog_zero_phantom_scrollbar(page, dlg)
        _dismiss(page, dlg)

        _open_page(page, "appauto/engines", "engine-center-page")

        # door 6: engine support drawer (720px; empty branch still no gutter)
        page.locator("[data-test='engine-support-btn']").click()
        drawer = "[data-test='engine-support-drawer']"
        expect(page.locator(drawer)).to_be_visible(timeout=MOUNT_BUDGET_MS)
        assert_dialog_zero_phantom_scrollbar(page, drawer)
        _dismiss(page, drawer)

        # door 7: engine manage drawer over a baseline engine card
        manage = page.locator("[data-test='engine-manage-btn']").first
        expect(manage).to_be_visible(timeout=MOUNT_BUDGET_MS)
        manage.click()
        drawer = "[data-test='engine-manage-drawer']"
        expect(page.locator(drawer)).to_be_visible(timeout=MOUNT_BUDGET_MS)
        assert_dialog_zero_phantom_scrollbar(page, drawer)
        _dismiss(page, drawer)

        # door 8: platform manage drawer over a baseline platform row
        prow = page.locator("[data-test='platform-manage-btn']").first
        expect(prow).to_be_visible(timeout=MOUNT_BUDGET_MS)
        prow.click()
        drawer = "[data-test='platform-manage-drawer']"
        expect(page.locator(drawer)).to_be_visible(timeout=MOUNT_BUDGET_MS)
        assert_dialog_zero_phantom_scrollbar(page, drawer)
        _dismiss(page, drawer)

        assert_no_errors(collectors)
    finally:
        _drop_project(api_client, pid)


def test_r81_popup_reservation_doors(logged_in, collectors, api_client, uniq):
    page = logged_in
    pid = None
    try:
        pid = _mk_project(api_client, uniq, "PR")
        _open_page(page, f"appauto/popup-rules?projectId={pid}", "popup-rule-page")

        # door 9: learn dialog (task list read only, submit never pressed)
        btn = page.locator("[data-test='popup-rule-learn-btn']")
        expect(btn).to_be_enabled(timeout=MOUNT_BUDGET_MS)
        btn.click()
        dlg = "[data-test='popup-rule-learn-dialog']"
        expect(page.locator(dlg)).to_be_visible(timeout=MOUNT_BUDGET_MS)
        assert_dialog_zero_phantom_scrollbar(page, dlg)
        _dismiss(page, dlg)

        _open_page(page, f"appauto/reservations?projectId={pid}",
                   "reservation-calendar-page")

        # door 10: reservation create dialog (escape, no slot booked)
        btn = page.locator("[data-test='reservation-create-btn']")
        expect(btn).to_be_enabled(timeout=MOUNT_BUDGET_MS)
        btn.click()
        dlg = "[data-test='reservation-create-dialog']"
        expect(page.locator(dlg)).to_be_visible(timeout=MOUNT_BUDGET_MS)
        assert_dialog_zero_phantom_scrollbar(page, dlg)
        _dismiss(page, dlg)

        assert_no_errors(collectors)
    finally:
        _drop_project(api_client, pid)


def test_r81_package_upload_door(logged_in, collectors, api_client, uniq):
    page = logged_in
    pid = None
    try:
        pid = _mk_project(api_client, uniq, "PU")
        _mk_package(api_client, pid, uniq)
        _open_page(page, f"appauto/packages?projectId={pid}", "app-package-page")

        # door 11 (row form): the upload door is only reachable over a real
        # package row; the seeded row must be listed before the dialog opens.
        row = page.locator("[data-test='package-package-name']").first
        expect(row).to_be_visible(timeout=MOUNT_BUDGET_MS)
        page.locator("[data-test='package-upload-btn']").first.click()
        dlg = "[data-test='package-upload-dialog']"
        expect(page.locator(dlg)).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(page.locator("[data-test='package-upload-target']")).to_contain_text(
            uniq[:6])
        assert_dialog_zero_phantom_scrollbar(page, dlg)
        # cancel button, not Escape: the file is never picked and no upload
        # request is issued.
        page.locator("[data-test='package-upload-cancel']").click()
        expect(page.locator(dlg)).not_to_be_visible(timeout=MOUNT_BUDGET_MS)

        assert_no_errors(collectors)
    finally:
        _drop_project(api_client, pid)


def test_r81_reservation_booking_door(logged_in, collectors, api_client, uniq):
    page = logged_in
    pid = None
    did = None
    try:
        pid = _mk_project(api_client, uniq, "RB")
        did = _mk_device(api_client, pid, uniq)
        _open_page(page, f"appauto/reservations?projectId={pid}",
                   "reservation-calendar-page")

        # door 12 (row form): lanes are device-driven, so with the seeded
        # device row the calendar shell renders and the booking dialog's
        # device select holds a real option instead of an empty list.
        expect(page.locator("[data-test='reservation-calendar-shell']")
               ).to_be_visible(timeout=MOUNT_BUDGET_MS)
        btn = page.locator("[data-test='reservation-create-btn']")
        expect(btn).to_be_enabled(timeout=MOUNT_BUDGET_MS)
        btn.click()
        dlg = "[data-test='reservation-create-dialog']"
        expect(page.locator(dlg)).to_be_visible(timeout=MOUNT_BUDGET_MS)
        page.locator("[data-test='reservation-form-device']").click()
        # Keyboard path instead of popper mouse picking: the EP popper copy
        # resolved hidden in the live run (stale detached node), while the
        # combobox keeps full keyboard semantics on the focused select.
        # ArrowDown highlights the single seeded option, Enter commits it.
        page.keyboard.press("ArrowDown")
        page.keyboard.press("Enter")
        expect(page.locator("[data-test='reservation-form-device']")).to_contain_text(
            uniq[:6], timeout=MOUNT_BUDGET_MS)
        assert_dialog_zero_phantom_scrollbar(page, dlg)
        # Cancel button, not Escape: with focus held on the device select,
        # the first Escape is consumed by the dropdown layer (verified live).
        page.locator("[data-test='reservation-create-cancel']").click()
        expect(page.locator(dlg)).not_to_be_visible(timeout=MOUNT_BUDGET_MS)

        assert_no_errors(collectors)
    finally:
        if did:
            api_client.delete(f"/appauto/devices/{did}")
        _drop_project(api_client, pid)
