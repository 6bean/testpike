"""Joint-extraction conflict adoption journey (document sets, live, no mocks).

Covers the whole user path that the joint set pipeline shipped:
  1. three markdown documents uploaded for real, grouped into one document
     set through the batch bar;
  2. the joint-extract entry button gates honestly (disabled below two
     same-set selections, enabled at three) and one double click fires
     exactly one POST /ai/doc-sets/{id}/extract;
  3. the real extraction round (LLM + deterministic JointConsistencyScanner,
     no stub) books at least two conflict cards for the two titles carrying
     different bounded values, and the ambiguity tag lands on the vague
     wording row;
  4. adoption is one click per face: the first click submits and the gate
     keeps every later click from reaching the server (request count stays
     1), the card then shows the adopted marker and drops its buttons;
  5. the three zero-tolerance monitors over the whole journey (HTTP 4xx/5xx,
     console errors/warnings, browser Issues panel).

Fixtures are project-scoped scratch data purged in finally (R37: shipped
tables are never truncated here).
"""

import time

from conftest import (
    ADMIN_PASSWORD,
    api_login,
    assert_no_errors,
    inject_user_token,
)
from conftest import (
    MOUNT_BUDGET_MS,
    click_after_mount,
)  # shared mount/navigate wait budget
from doc_page_fixtures import (
    DOC_PAGE,
    ensure_all_rows_selected,
    keyword_rows,
    purge_project_documents,
    select_all_rows,
    table_rows,
    upload_doc,
    wait_success_toast,
)
from issues_monitor import assert_no_browser_issues
from playwright.sync_api import expect
from test_f2_extraction import make_project, sql

SETUP_TIMEOUT_S = 120   # parsing of three small documents
EXTRACT_TIMEOUT_S = 480  # one real LLM round over three sliver chunks


def _wait_docs_parsed(doc_ids, want_status="1"):
    deadline = time.monotonic() + SETUP_TIMEOUT_S
    while time.monotonic() < deadline:
        rows = [sql(f"SELECT status FROM tp_document WHERE id={i}").strip()
                for i in doc_ids]
        if all(r == want_status for r in rows):
            return
        if any(r == "5" for r in rows):
            raise AssertionError(f"fixture document failed to parse: {rows}")
        time.sleep(3)
    raise AssertionError(
        f"documents {doc_ids} not all status={want_status} within {SETUP_TIMEOUT_S}s")


def _wait_doc_extracted(doc_id):
    deadline = time.monotonic() + EXTRACT_TIMEOUT_S
    while time.monotonic() < deadline:
        status = sql(f"SELECT status FROM tp_document WHERE id={doc_id}").strip()
        if status == "4":
            return
        if status == "5":
            raise AssertionError(
                f"joint extraction failed for primary document {doc_id} (status=5); "
                "check the ai-service log for the real reason")
        time.sleep(5)
    raise AssertionError(
        f"primary document {doc_id} still not extracted within {EXTRACT_TIMEOUT_S}s")


def test_joint_extract_conflict_adoption_journey(page, collectors, api_client, uniq):
    pid = None
    doc_ids = {}
    extract_requests = []
    resolve_requests = []
    try:
        pid = make_project(api_client, uniq, "JE")
        token = api_login("admin", ADMIN_PASSWORD)

        # Two documents share both requirement titles with conflicting bounded
        # values (scanner WORD_FIRST_BOUND pairs, deterministic cards); the
        # third carries only untestable wording (ambiguity family).
        doc_a = (
            f"# 订单服务规范甲{uniq}\n\n"
            "## 订单支付超时\n\n订单支付超时：不超过 15 分钟。\n\n"
            "## 退款处理时限\n\n退款处理时限：不超过 7 天。\n"
        )
        doc_b = (
            f"# 订单服务规范乙{uniq}\n\n"
            "## 订单支付超时\n\n订单支付超时：不超过 45 分钟。\n\n"
            "## 退款处理时限\n\n退款处理时限：不超过 30 天。\n"
        )
        doc_c = (
            f"# 客服服务规范丙{uniq}\n\n"
            "## 客服响应时效\n\n客服应尽快回复咨询，处理尽量及时。\n"
        )
        for tag, name, body in (
            ("A", f"e2e-jeA-{uniq}.md", doc_a),
            ("B", f"e2e-jeB-{uniq}.md", doc_b),
            ("C", f"e2e-jeC-{uniq}.md", doc_c),
        ):
            doc_ids[tag] = upload_doc(token, pid, name, body)["id"]
        _wait_docs_parsed(list(doc_ids.values()))

        inject_user_token(page, "admin", ADMIN_PASSWORD)
        page.goto(f"{DOC_PAGE}&projectId={pid}", wait_until="domcontentloaded")
        page.reload(wait_until="domcontentloaded")
        expect(page.locator('[data-test="doc-list-page"]')).to_be_visible(timeout=15000)

        # -- stage 1 (grouping): all three fixture rows into one brand-new set.
        keyword_rows(page, uniq)
        expect(table_rows(page)).to_have_count(3, timeout=15000)
        select_all_rows(page)
        click_after_mount(page.locator('[data-test="doc-set-assign-btn"]'))
        dialog = page.locator('[data-test="doc-assign-dialog"]')
        expect(dialog).to_be_visible(timeout=5000)
        set_name = f"E2E联合集{uniq}"
        dialog.locator('[data-test="doc-assign-newname"]').fill(set_name)
        dialog.locator('[data-test="doc-assign-confirm"]').click()
        wait_success_toast(page)
        expect(page.locator('[data-test="doc-set-tag"]')).to_have_count(3, timeout=15000)

        # -- stage 2 (entry gating): one selected row keeps the joint-extract
        # door disabled; two or more rows of the same set open it.
        keyword_rows(page, f"e2e-jeA-{uniq}")
        expect(table_rows(page)).to_have_count(1, timeout=15000)
        select_all_rows(page)
        joint = page.locator('[data-test="doc-set-joint-extract-btn"]')
        expect(joint).to_be_disabled()
        keyword_rows(page, uniq)
        expect(table_rows(page)).to_have_count(3, timeout=15000)
        page.locator('[data-test="doc-table"] tbody tr').first.locator(
            "td.el-table-column--selection .el-checkbox").click()
        second = page.locator('[data-test="doc-table"] tbody tr').nth(1).locator(
            "td.el-table-column--selection .el-checkbox")
        expect(second).to_be_visible()  # batch bar already open, row checkboxes are
        second.click()  # the door opens at >=2 same-set rows; el-table clears
        # the selection when the filter changes, so the single earlier row-A
        # tick did not survive the re-filter and one more click is required.
        joint_box = page.locator('[data-test="doc-set-batch-bar"]')
        expect(joint_box.locator('[data-test="doc-set-joint-extract-btn"]')).to_be_enabled(
            timeout=5000)

        # -- stage 3 (launch): select every same-set row, double click fires
        # exactly one dispatch and opens the preview on the primary document.
        page.on("request", lambda r: extract_requests.append(r.url)
                if "/ai/doc-sets/" in r.url and r.method == "POST"
                and r.url.endswith("/extract") else None)
        page.on("request", lambda r: resolve_requests.append(r.url)
                if "resolve-conflict" in r.url and r.method == "POST" else None)

        # A preserved selection may already cover all rows after the stage-2
        # ticks, so a blind header click would clear it (the joint door then
        # vanishes with the batch bar); ensure-all tolerates both states.
        ensure_all_rows_selected(page)
        joint = page.locator('[data-test="doc-set-batch-bar"] '
                             '[data-test="doc-set-joint-extract-btn"]')
        expect(joint).to_be_enabled(timeout=5000)
        joint.click()
        try:
            joint.click(timeout=2000)
            double_blocked = False
        except Exception:
            double_blocked = True  # gate disabled the button: second click never lands
        assert len(extract_requests) == 1, (
            f"joint-extract dispatch fired {len(extract_requests)} times: "
            f"{extract_requests}")
        wait_success_toast(page)
        preview = page.locator('[data-test="extract-dialog"]')
        expect(preview).to_be_visible(timeout=MOUNT_BUDGET_MS)

        # -- stage 4 (real round): the primary document is the lowest-id
        # member (document A); the LLM+scanner pass must book the conflicts.
        _wait_doc_extracted(doc_ids["A"])
        cards = preview.locator('[data-test="extract-conflict-card"]')
        expect(cards.first).to_be_visible(timeout=60000)
        assert cards.count() >= 2, (
            f"expected at least two booked conflict cards, got {cards.count()}")
        expect(preview.locator('[data-test="extract-ambiguity-tag"]').first).to_be_visible()

        # -- stage 5 (one-click adoption): first click submits and rewrites
        # every row carrying that title; the gate keeps later clicks from the
        # server; the card then shows the closed marker with no buttons.
        adopt = cards.first.locator('[data-test="extract-conflict-adopt"]')
        assert adopt.count() >= 2, (
            f"a booked conflict card must offer one adopt per face, got {adopt.count()}")
        adopt.first.click()
        try:
            adopt.first.click(timeout=2000)
        except Exception:
            pass  # disabled mid-flight or already closed: either way it must not POST
        assert len(resolve_requests) == 1, (
            f"conflict adoption fired {len(resolve_requests)} requests: "
            f"{resolve_requests}")
        expect(preview.locator('[data-test="extract-conflict-adopted"]').first).to_be_visible(
            timeout=15000)
        # The adopted title's rows across both documents now carry the chosen
        # expression (server rewrite), and the card shows no adopt buttons.
        assert cards.first.locator('[data-test="extract-conflict-adopt"]').count() == 0, (
            "an adopted card must not keep adopt buttons")

        # -- three zero-tolerance monitors over the whole journey
        assert_no_errors(collectors, "joint extract conflict adoption journey")
        assert_no_browser_issues(collectors["browser_issues"],
                                 "joint extract conflict adoption journey")
    finally:
        if pid:
            r = api_client.get(f"/ai/doc-sets?projectId={pid}&page=1&size=200")
            for s in (r.json().get("data") or {}).get("list", []):
                api_client.delete(f"/ai/doc-sets/{s['id']}")
            purge_project_documents(api_client, pid)
