"""Document-set management spectrum: drawer at worst scale + upload door.

Four drawer contracts over the real UI and the live database —
1. the paginated directory renders name / note / doc-count / updated time;
2. rename (with the shared note field) lands on screen after a silent reload;
3. "view docs" drives the page's existing set-filter channel (no second
   fetch source) and the URL keeps the page state;
4. delete answers the confirmation naming the member count, the set leaves
   the directory and its documents fall back to the ungrouped pool
   (tp_document.set_id nulled, asserted through the real list endpoint).

Plus the upload-set door (user report 11-28):
5. the dialog refuses to submit without a bundle, the guidance row names
   both repair entries, and "+ create" mints one inline then auto-selects;
6. set-less API uploads (legacy callers) fold into exactly ONE project
   default bundle, reused — not duplicated — across consecutive uploads.
"""

import os
import tempfile

from conftest import (
    ADMIN_PASSWORD,
    MOUNT_BUDGET_MS,
    api_login,
    assert_no_errors,
    click_after_mount,
    inject_user_token,
)
from dialog_geom import gauge_dialog
from doc_page_fixtures import (
    DOC_PAGE,
    clear_set_filter,
    keyword_rows,
    purge_project_documents,
    table_rows,
    upload_doc,
    wait_success_toast,
)
from issues_monitor import assert_no_browser_issues
from playwright.sync_api import expect

PADDING_SETS = 29
# Directory total = 2 working sets + 29 padding + 1 default bundle: the three
# set-less API uploads of this journey fold into the project's single default
# bundle (resolve-or-create gate, product design proven by the backfill test),
# so 32 rows cross the page-size boundary.
TOTAL_SETS = PADDING_SETS + 3


def _row_named(page, name):
    drawer = page.locator('[data-test="doc-set-manage-drawer"]')
    rows = drawer.locator('[data-test="doc-set-row"]')
    for i in range(rows.count()):
        if rows.nth(i).locator('[data-test="doc-set-row-name"]').inner_text() == name:
            return rows.nth(i)
    raise AssertionError(f"set {name!r} missing from the current drawer page")


def test_docset_manager_drawer_spectrum(page, collectors, api_client, uniq):
    """Drawer directory + rename + view-filter + delete-to-pool journeys."""
    pid = None
    main_name = f"E2E抽屉主集{uniq}"
    main_renamed = f"E2E抽屉主集改名{uniq}"
    doomed_name = f"E2E抽屉待删集{uniq}"
    try:
        r = api_client.post(
            "/projects", json={"name": f"E2E抽屉{uniq}", "code": f"DR{uniq[:8]}"}
        )
        assert r.json().get("code") == "0", f"create project failed: {r.text[:300]}"
        pid = r.json()["data"]

        token = api_login("admin", ADMIN_PASSWORD)
        docs = {}
        for tag in ("A1", "A2", "B1"):
            body = (
                f"# drawer {tag} {uniq}\n\n"
                "Unique token drawer-"
                f"{tag}-{uniq}. Section one: inventory sync runs nightly "
                "with a 30 minute retry window.\n\n## Section two\n\n"
                "Stock alerts go to the on-call operator.\n"
            )
            docs[tag] = upload_doc(token, pid, f"e2e-drw-{tag}-{uniq}.md", body, "REFERENCE")

        # Two working sets through the real bridge, plus 29 empty ones so the
        # directory crosses the page boundary.
        def create_set(name, note):
            rr = api_client.post(
                "/ai/doc-sets", params={"projectId": pid, "name": name, "note": note}
            )
            assert rr.json().get("code") == "0", f"create set {name}: {rr.text[:200]}"
            return rr.json()["data"]["id"]

        main_id = create_set(main_name, "初始备注")
        doomed_id = create_set(doomed_name, "删前备注")
        for i in range(PADDING_SETS):
            create_set(f"E2E填充集{i:02d}{uniq}", None)
        for sid, keys in ((main_id, ("A1", "A2")), (doomed_id, ("B1",))):
            ra = api_client.post(
                f"/ai/doc-sets/{sid}/assign", json=[docs[k]["id"] for k in keys]
            )
            assert ra.json().get("code") == "0", f"assign {sid}: {ra.text[:200]}"

        inject_user_token(page, "admin", ADMIN_PASSWORD)
        page.goto(f"{DOC_PAGE}&projectId={pid}", wait_until="domcontentloaded")
        page.reload(wait_until="domcontentloaded")
        expect(page.locator('[data-test="doc-list-page"]')).to_be_visible(timeout=15000)

        # -- contract 1: entry + paginated directory (32 sets, page size 20)
        click_after_mount(page.locator('[data-test="doc-set-manage-btn"]'))
        drawer = page.locator('[data-test="doc-set-manage-drawer"]')
        expect(drawer).to_be_visible(timeout=5000)
        rows = drawer.locator('[data-test="doc-set-row"]')
        expect(rows).to_have_count(20, timeout=MOUNT_BUDGET_MS)
        pager = drawer.locator('[data-test="doc-set-pager"]')
        expect(pager).to_contain_text(str(TOTAL_SETS))
        row = _row_named(page, main_name)
        assert "初始备注" in row.locator('[data-test="doc-set-row-note"]').inner_text()
        assert "2" in row.inner_text(), f"doc count column missing: {row.inner_text()!r}"
        expect(row.locator('[data-test="doc-set-row-updated"]')).not_to_be_empty()
        drawer.locator(".el-pagination .el-pager li").nth(1).click()
        expect(rows).to_have_count(TOTAL_SETS - 20, timeout=MOUNT_BUDGET_MS)
        drawer.locator(".el-pagination .el-pager li").nth(0).click()
        expect(rows).to_have_count(20, timeout=MOUNT_BUDGET_MS)

        # -- contract 2: rename + note lands on screen (fresh read, silent reload)
        _row_named(page, main_name).locator('[data-test="doc-set-rename-btn"]').click()
        edit = page.locator('[data-test="doc-set-edit-dialog"]')
        expect(edit).to_be_visible(timeout=5000)
        gauge_dialog(page, '[data-test="doc-set-edit-dialog"]', "doc-set-edit-dialog")
        name_input = edit.locator('[data-test="doc-set-edit-name"] input')
        note_input = edit.locator('[data-test="doc-set-edit-note"] textarea')
        expect(name_input).to_have_value(main_name)  # prefilled from getDocSet
        save = edit.locator('[data-test="doc-set-edit-save"]')
        expect(save).to_be_disabled()  # R28: nothing changed, no write to make
        name_input.fill(main_renamed)
        note_input.fill("改名后备注")
        save.click()
        wait_success_toast(page)
        expect(edit).to_be_hidden(timeout=15000)
        moved = _row_named(page, main_renamed)
        assert "改名后备注" in moved.locator('[data-test="doc-set-row-note"]').inner_text()

        # -- contract 3: "view docs" filters the list through the one channel
        _row_named(page, main_renamed).locator('[data-test="doc-set-view-btn"]').click()
        expect(drawer).to_be_hidden(timeout=5000)
        expect(table_rows(page)).to_have_count(2, timeout=15000)
        assert f"setId={main_id}" in page.url, f"view did not reach the filter/URL: {page.url}"
        expect(page.locator('[data-test="doc-set-tag"]')).to_have_count(2)

        # -- contract 4: delete confirms with the member count, docs back to pool
        page.locator('[data-test="doc-set-manage-btn"]').click()
        expect(drawer).to_be_visible(timeout=5000)
        _row_named(page, doomed_name).locator('[data-test="doc-set-delete-btn"]').click()
        box = page.locator(".el-message-box")
        expect(box).to_be_visible(timeout=5000)
        text = box.inner_text()
        assert doomed_name in text and "1" in text and "不会被删除" in text, (
            f"confirm sentence lost name/count/keep-docs clause: {text!r}"
        )
        box.locator(".el-message-box__btns .el-button--primary").click()
        wait_success_toast(page)
        # the directory re-reads itself silently (R62: no manual refresh);
        # wait on the row leaving instead of racing the async reload
        doomed_rows = drawer.locator('[data-test="doc-set-row-name"]').filter(
            has_text=doomed_name
        )
        expect(doomed_rows).to_have_count(0, timeout=15000)
        expect(pager).to_contain_text(str(TOTAL_SETS - 1))
        page.locator('[data-test="doc-set-manage-close"], .el-drawer__close-btn').first.click()

        clear_set_filter(page)
        keyword_rows(page, f"e2e-drw-B1-{uniq}")
        expect(table_rows(page)).to_have_count(1, timeout=15000)
        expect(page.locator('[data-test="doc-set-none"]')).to_have_count(1)

        # Live-DB readback through the real list endpoint: set_id nulled, and
        # the pool count for the vanished set is zero.
        rl = api_client.get(
            "/ai/documents", params={"projectId": pid, "page": 1, "size": 100}
        )
        listed = (rl.json().get("data") or {}).get("list", [])
        b1 = [d for d in listed if str(d["name"]).startswith(f"e2e-drw-B1-{uniq}")]
        assert b1 and b1[0].get("setId") is None, f"doc never returned to pool: {b1}"
        rs = api_client.get(
            "/ai/doc-sets", params={"projectId": pid, "page": 1, "size": 200}
        )
        still = [s for s in (rs.json().get("data") or {}).get("list", []) if s["id"] == doomed_id]
        assert not still, "deleted set still resolvable on the server"

        assert_no_errors(collectors, "docset manager drawer spectrum")
        assert_no_browser_issues(collectors["browser_issues"], "docset manager drawer spectrum")
    finally:
        if pid:
            r = api_client.get(f"/ai/doc-sets?projectId={pid}&page=1&size=200")
            for s in (r.json().get("data") or {}).get("list", []):
                api_client.delete(f"/ai/doc-sets/{s['id']}")
            purge_project_documents(api_client, pid)


def test_docset_upload_required_and_inline_create(page, collectors, api_client, uniq):
    """Upload dialog: bundle required, inline create is the one detour.

    With no bundle chosen the submit stays disabled and the guidance row
    names both repair entries (pick / create); "+ create" mints a bundle
    through the real API and auto-selects it, unlocking submit in one
    click; the document then lands on that bundle (row badge + server
    readback) and a project whose user always chose explicitly never
    gains a hidden default bundle.
    """
    pid = None
    set_name = f"E2E-upr-set-{uniq}"
    doc_name = f"e2e-upr-{uniq}.md"
    try:
        r = api_client.post(
            "/projects", json={"name": f"E2E-upload-door-{uniq}", "code": f"UG{uniq[:8]}"}
        )
        assert r.json().get("code") == "0", f"create project failed: {r.text[:300]}"
        pid = r.json()["data"]

        inject_user_token(page, "admin", ADMIN_PASSWORD)
        page.goto(f"{DOC_PAGE}&projectId={pid}", wait_until="domcontentloaded")
        page.reload(wait_until="domcontentloaded")
        expect(page.locator('[data-test="doc-list-page"]')).to_be_visible(timeout=15000)

        with tempfile.TemporaryDirectory() as tmp:
            path = os.path.join(tmp, doc_name)
            with open(path, "w", encoding="utf-8") as f:
                f.write(f"# upload door {uniq}\n\nOrder auto-close after 15 minutes.\n")
            click_after_mount(page.locator('[data-test="doc-upload-btn"]').first)
            dialog = page.locator('[data-test="file-upload-dialog"]')
            expect(dialog).to_be_visible(timeout=5000)

            # guidance row is on screen before anything was picked
            hint = dialog.locator('[data-test="file-upload-hint"]')
            expect(hint).to_be_visible(timeout=5000)
            # promised-action door (S-19): the selector the close-out row
            # promises is the very control this journey drives
            expect(dialog.locator('[data-test="doc-upload-set-select"]')).to_be_visible()
            expect(dialog.locator('[data-test="doc-upload-set-required-mark"]')).to_be_visible()
            assert "文档集" in hint.inner_text(), (  # no-cjk-keep: zh locale literal under assertion
                f"guidance lost the bundle wording: {hint.inner_text()!r}"
            )
            submit = dialog.locator('[data-test="file-upload-submit"]')
            expect(submit).to_be_disabled()

            # picking a file alone must not unlock the door
            dialog.locator(".el-upload__input").set_input_files(path)
            expect(dialog.locator('[data-test="file-upload-selected"]')).to_be_visible()
            expect(submit).to_be_disabled()

            # inline create: prompt -> confirm -> bundle auto-selected, submit live
            dialog.locator('[data-test="doc-upload-set-create"]').click()
            box = page.locator(".el-message-box")
            expect(box).to_be_visible(timeout=5000)
            box.locator(".el-message-box__input input").fill(set_name)
            box.locator(".el-message-box__btns .el-button--primary").click()
            expect(box).to_be_hidden(timeout=5000)
            expect(submit).to_be_enabled(timeout=MOUNT_BUDGET_MS)

            submit.click()
            expect(dialog).to_be_hidden(timeout=30000)

        # By design the upload lands the user straight on the new row's
        # extraction entry (requirement-doc auto-open): assert the door opens,
        # then close it so the list journeys below run unobstructed. Nothing
        # is extracted here — that still needs one explicit click inside.
        extract = page.locator('[data-test="extract-dialog"]')
        expect(extract).to_be_visible(timeout=MOUNT_BUDGET_MS)
        page.locator('[data-test="extract-close-btn"]').click()
        expect(extract).to_be_hidden(timeout=MOUNT_BUDGET_MS)

        keyword_rows(page, f"e2e-upr-{uniq}")
        expect(table_rows(page)).to_have_count(1, timeout=15000)
        expect(page.locator('[data-test="doc-set-tag"]')).to_have_count(1)

        rl = api_client.get("/ai/documents", params={"projectId": pid, "page": 1, "size": 50})
        listed = (rl.json().get("data") or {}).get("list", [])
        # Server display names drop the file extension (stripExtension in the
        # upload service), so the readback matches on the extension-less stem.
        stem = doc_name[:-3] if doc_name.endswith(".md") else doc_name
        doc = [d for d in listed if str(d["name"]).startswith(stem)]
        assert doc and doc[0].get("setId"), f"uploaded doc missing or set-less: {doc}"
        rs = api_client.get("/ai/doc-sets", params={"projectId": pid, "page": 1, "size": 50})
        sets = (rs.json().get("data") or {}).get("list", [])
        names = [s["name"] for s in sets]
        assert set_name in names, f"inline bundle not on server: {names}"
        assert len(sets) == 1, f"explicit-choice project gained extra bundles: {names}"
        assert doc[0]["setId"] == [s["id"] for s in sets if s["name"] == set_name][0], (
            "document landed on another bundle"
        )

        assert_no_errors(collectors, "docset upload required + inline create")
        assert_no_browser_issues(
            collectors["browser_issues"], "docset upload required + inline create"
        )
    finally:
        if pid:
            r = api_client.get(f"/ai/doc-sets?projectId={pid}&page=1&size=200")
            for s in (r.json().get("data") or {}).get("list", []):
                api_client.delete(f"/ai/doc-sets/{s['id']}")
            purge_project_documents(api_client, pid)


def test_docset_default_bundle_backfill_on_setless_upload(api_client, uniq):
    """Server-side attribution gate: set-less uploads fold into ONE default.

    Legacy callers (contract import wizard, MCP tools, scripts) still POST
    without setId; the core door resolve-or-creates the project default
    bundle (default-set marker column with a partial unique index) instead of silently losing
    attribution. Two consecutive set-less uploads must share the same
    default row — never mint twins.
    """
    pid = None
    try:
        r = api_client.post(
            "/projects", json={"name": f"E2E-default-{uniq}", "code": f"DF{uniq[:8]}"}
        )
        assert r.json().get("code") == "0", f"create project failed: {r.text[:300]}"
        pid = r.json()["data"]
        token = api_login("admin", ADMIN_PASSWORD)

        d1 = upload_doc(
            token, pid, f"e2e-def-a-{uniq}.md",
            f"# default a {uniq}\n\nNightly inventory sync job.\n", "REFERENCE",
        )
        d2 = upload_doc(
            token, pid, f"e2e-def-b-{uniq}.md",
            f"# default b {uniq}\n\nStock alerts reach the on-call operator.\n", "REFERENCE",
        )

        rl = api_client.get("/ai/documents", params={"projectId": pid, "page": 1, "size": 50})
        listed = {d["id"]: d for d in (rl.json().get("data") or {}).get("list", [])}
        s1 = (listed.get(d1["id"]) or {}).get("setId")
        s2 = (listed.get(d2["id"]) or {}).get("setId")
        assert s1 and s2, f"set-less docs lost attribution: {s1!r} {s2!r}"
        assert s1 == s2, f"two set-less uploads minted two defaults: {s1} vs {s2}"

        rs = api_client.get("/ai/doc-sets", params={"projectId": pid, "page": 1, "size": 50})
        sets = (rs.json().get("data") or {}).get("list", [])
        assert len(sets) == 1, f"project gained more than one bundle: {[s['name'] for s in sets]}"
        assert sets[0]["name"] == "默认文档集", (  # no-cjk-keep: seed value single-source (default bundle name)
            f"default bundle name drifted: {sets[0]['name']!r}"
        )

        # members are readable through the page's own set-filter channel
        # (the one endpoint the UI consumes, no second fetch source)
        rf = api_client.get(
            "/ai/documents",
            params={"projectId": pid, "setId": sets[0]["id"], "page": 1, "size": 50},
        )
        assert rf.json().get("code") == "0", f"set-filtered list failed: {rf.text[:200]}"
        members = (rf.json().get("data") or {}).get("list", [])
        assert {d["id"] for d in members} >= {d1["id"], d2["id"]}, (
            f"members of the default bundle wrong: {[d['name'] for d in members]}"
        )
    finally:
        if pid:
            r = api_client.get(f"/ai/doc-sets?projectId={pid}&page=1&size=200")
            for s in (r.json().get("data") or {}).get("list", []):
                api_client.delete(f"/ai/doc-sets/{s['id']}")
            purge_project_documents(api_client, pid)
