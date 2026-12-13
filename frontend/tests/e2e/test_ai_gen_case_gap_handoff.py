"""-③ case-gap handoff E2E at worst-case scale (browser + real backend, no mocks).

Spectrum: a throwaway project carrying 32 requirements with zero covering cases
-> the AiGenerateView gap chip reports the server-computed count -> one click
hands the rows into the batch entry (mode flips, every row filled) -> a second
chip click refreshes the count after one more requirement is added.
All render assertions are hard (rule 5d: no count>0 conditional wrappers).
The throwaway project is purged afterwards; factory demo projects untouched.
"""
import pathlib
import re

import pytest
from playwright.sync_api import expect

from conftest import (
    MOUNT_BUDGET_MS,
    BASE_URL,
    assert_no_errors,
    assert_no_browser_issues,
    slot_psql,
)

# One browser session, 33 sequential requirement POSTs + a 32-row batch render,
# plus the linkage spec's batch-settle wait (TP_E2E_GEN_SETTLE_MS budget):
# stay inside a generous per-file ceiling, no module-wide blind sleeps.
pytestmark = pytest.mark.timeout(900)

SHOT_DIR = pathlib.Path(__file__).parent / "artifacts" / "ai-gen-gap"
SHOT_DIR.mkdir(parents=True, exist_ok=True)

REQ_COUNT = 32


def _mk_project_with_gap(api, uniq, count):
    """Create a throwaway project and `count` uncovered requirements via real API."""
    r = api.post("/projects", json={"name": f"GapE2E_{uniq}", "code": f"GE{uniq[:6]}"})
    assert r.status_code == 200, f"project create http={r.status_code} {r.text[:200]}"
    body = r.json()
    assert body.get("success") is True, f"project create body={body}"
    pid = body["data"]
    for i in range(count):
        rr = api.post(f"/projects/{pid}/requirements", json={
            "title": f"缺口需求点-{i}-{uniq}",
            "acceptanceCriteria": "给定前置条件时系统按验收标准响应",
            "chapter": None,
        })
        assert rr.status_code == 200 and rr.json().get("success") is True, \
            f"requirement create http={rr.status_code} {rr.text[:200]}"
    return pid


def _open_ai_gen_for_project(page, pid, force_document: bool = True):
    """Deep-link lands the project id (URL priority of the header context).

    First visits keep goto+reload (the document-load posture of the deep-link
    contract). Revisits ride a route swap instead: while a submitted batch
    keeps tails open on the dev origin, a same-hash document reload stalls
    past 60s and can even reload the swapped-out route (r1973 windows); the
    swap unmounts the view, so the mount-time gap fetch runs again honestly.
    """
    url = f"{BASE_URL}/#/ai/generate?projectId={pid}"
    page.goto(url, wait_until="domcontentloaded", timeout=60000)
    if force_document:
        page.reload(wait_until="domcontentloaded", timeout=60000)
    expect(page.locator('[data-test="ai-gen-form"]')).to_be_visible(timeout=30000)


def _reopen_ai_gen_for_project(page, pid):
    """Force a fresh document (P16 posture: about:blank -> target) so the
    view's mount-time gap fetch really re-runs; a hash-only swap can leave the
    page mounted and the chip reading its previous number."""
    page.goto("about:blank")
    page.goto(f"{BASE_URL}/#/ai/generate?projectId={pid}",
              wait_until="domcontentloaded", timeout=60000)
    expect(page.locator('[data-test="ai-gen-form"]')).to_be_visible(timeout=30000)


def _purge_throwaway(api, pid):
    """Physically remove a throwaway fixture project.

    The project is non-empty by design, and the product purge door refuses a
    force-less delete (measured 11-08: three GapE2E projects survived every
    run because the old call ignored the refusal). The assert keeps any future
    leak loud instead of silent.
    """
    r = api.delete(f"/projects/{pid}/purge?force=true")
    assert r.status_code == 200, f"purge failed http={r.status_code} {r.text[:200]}"


def test_gap_chip_reports_count_and_one_click_fills_batch(logged_in, api_client, collectors, uniq):
    page = logged_in
    pid = _mk_project_with_gap(api_client, uniq, REQ_COUNT)
    try:
        _open_ai_gen_for_project(page, pid)

        # 1. chip visible with the server-computed count at worst-case scale
        chip = page.locator('[data-test="ai-gen-gap-chip"]')
        expect(chip).to_be_visible(timeout=15000)
        expect(chip).to_contain_text(str(REQ_COUNT), timeout=15000)

        # 2. one click hands the rows into the batch entry
        page.locator('[data-test="ai-gen-gap-fill"]').click()
        expect(page.locator('[data-test="ai-gen-batch-form"]')).to_be_visible()
        # The batch editor renders rows through the repo-wide windowed list
        # (AiGenerateView batch-rows-scroll): the mounted DOM holds only the
        # visible window, so the hand-off verdict is read off the logical
        # counter line (same source as the chip), not the mounted length.
        count_line = page.locator('[data-test="ai-gen-batch-count"]')
        expect(count_line).to_contain_text(re.compile(rf"{REQ_COUNT}/\d+"), timeout=MOUNT_BUDGET_MS)
        # newest-first contract: row 0 carries the latest requirement, the last
        # row the first one created (server ORDER BY id DESC — pinned here so a
        # sort regression turns red instead of silently reordering the batch).
        # to_have_value reads the live value property (to_contain_text sees the
        # empty textContent of a <textarea> — measured twice this window).
        first = page.locator('[data-test="ai-gen-batch-input-0"]')
        expect(first).to_have_value(
            re.compile(rf"^缺口需求点-{REQ_COUNT - 1}-{uniq}\n验收标准："), timeout=MOUNT_BUDGET_MS)  # no-cjk-keep: rendered Chinese UI text is the assertion target
        last = page.locator(f'[data-test="ai-gen-batch-input-{REQ_COUNT - 1}"]')
        # The tail row lives past the mounted window: scroll the row list to
        # its end so the window mounts it, then pin the value there.
        page.locator('[data-test="ai-gen-batch-scroll"]').evaluate(
            "el => { el.scrollTop = el.scrollHeight; }")
        expect(last).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(last).to_have_value(f"缺口需求点-0-{uniq}\n验收标准：给定前置条件时系统按验收标准响应")  # no-cjk-keep: rendered Chinese UI text is the assertion target
        # count footer reflects the filled rows (hard assertion, not toast-only)
        expect(page.locator('[data-test="ai-gen-batch-count"]')).to_contain_text(str(REQ_COUNT))

        # 3. evidence frame for the vision round (full page, filled state)
        page.screenshot(path=str(SHOT_DIR / "filled-batch.png"), full_page=True)

        # 4. adding one more requirement refreshes the chip on the next visit
        rr = api_client.post(f"/projects/{pid}/requirements", json={
            "title": f"缺口需求点-33-{uniq}",
            "acceptanceCriteria": None,
            "chapter": None,
        })
        assert rr.status_code == 200 and rr.json().get("success") is True
        _open_ai_gen_for_project(page, pid)
        chip2 = page.locator('[data-test="ai-gen-gap-chip"]')
        expect(chip2).to_contain_text(str(REQ_COUNT + 1), timeout=15000)

        assert_no_browser_issues(collectors["browser_issues"], "case-gap handoff")
        assert_no_errors(collectors, "case-gap handoff")
    finally:
        _purge_throwaway(api_client, pid)


def test_no_chip_when_project_fully_covered(logged_in, api_client, collectors, uniq):
    """A project whose single requirement has a live case shows no chip at all
    (hard two-branch posture: absent is asserted, not silently skipped)."""
    page = logged_in
    pid = _mk_project_with_gap(api_client, uniq, 1)
    try:
        # cover the requirement through the real case API (no generation run)
        reqs = api_client.get(f"/projects/{pid}/requirements")
        body = reqs.json().get("data") or {}
        recs = body.get("list") or []
        assert len(recs) == 1, f"requirement prep failed: {body}"
        cr = api_client.post("/cases", json={
            "title": f"覆盖用例-{uniq}",
            "projectId": pid,
        })
        assert cr.status_code == 200 and cr.json().get("success") is True, \
            f"case create http={cr.status_code} {cr.text[:200]}"
        case_id = cr.json()["data"] if not isinstance(cr.json()["data"], dict) \
            else cr.json()["data"].get("id") or cr.json()["data"].get("caseId")
        assert case_id, f"case create returned no id: {cr.text[:200]}"
        lr = api_client.post(f"/requirements/{recs[0]['id']}/cases", json={"caseIds": [case_id]})
        assert lr.status_code == 200 and lr.json().get("success") is True, \
            f"link case to requirement http={lr.status_code} {lr.text[:200]}"

        _open_ai_gen_for_project(page, pid)
        chip = page.locator('[data-test="ai-gen-gap-chip"]')
        expect(chip).to_have_count(0, timeout=15000)

        assert_no_browser_issues(collectors["browser_issues"], "case-gap no-chip")
        assert_no_errors(collectors, "case-gap no-chip")
    finally:
        _purge_throwaway(api_client, pid)


def test_link_tag_and_requirement_id_survive_browser_submit(logged_in, api_client, collectors, uniq):
    """ residual spectrum (browser submit, not the API-level gate twin).

 A gap-filled batch carries the per-row link chip, the submitted rows
 persist their requirement ids through the real admin -> core chain (read
 back from the slot database), and covering one requirement with a real
 case decrements the server-computed gap chip. Generation success itself
 depends on the LLM channel and is NOT asserted here (honest scope: the
 linkage contract lives at submit/persist time, the channel availability is
 reported separately).
 """
    page = logged_in
    psql = slot_psql()
    n = 3
    pid = _mk_project_with_gap(api_client, uniq, n)
    try:
        _open_ai_gen_for_project(page, pid)
        body = api_client.get(f"/projects/{pid}/requirements").json().get("data") or {}
        recs = body.get("list") or []
        assert len(recs) == n, f"requirement prep failed: {body}"
        ids_desc = sorted((int(r["id"]) for r in recs), reverse=True)

        # 1. every filled row shows its own link chip with the true id (newest-first)
        page.locator('[data-test="ai-gen-gap-fill"]').click()
        expect(page.locator('[data-test="ai-gen-batch-form"]')).to_be_visible()
        for idx, rid in enumerate(ids_desc):
            tag = page.locator(f'[data-test="ai-gen-batch-link-{idx}"]')
            expect(tag).to_be_visible(timeout=MOUNT_BUDGET_MS)
            expect(tag).to_have_text(f"已关联需求点 #{rid}")

        # 2. submit through the browser. Batch submit first auto-enumerates the
        # five scenario types (rows arrive one by one), so the cost-confirmation
        # gate opens late by design — wait it in like the sibling spectra, then
        # click its confirm button (visible -> click -> hidden).
        page.locator('[data-test="ai-gen-batch-submit"]').click()
        cost_gate = page.locator(".el-message-box")
        expect(cost_gate).to_be_visible(timeout=120000)
        cost_gate.locator(".el-message-box__btns button").filter(
            has_text="确认生成").first.click()  # no-cjk-keep: rendered Chinese button label is the click target
        expect(cost_gate).to_be_hidden(timeout=MOUNT_BUDGET_MS)
        expect(page.get_by_text("批量生成任务已提交", exact=False)).to_be_visible(timeout=MOUNT_BUDGET_MS)  # no-cjk-keep: rendered Chinese UI text is the assertion target

        # 3. read back: the newest batch of this project persisted all ids.
        # Scenario expansion (WT batch) writes one tp_ai_task row per selected
        # scenario, so the linkage contract is the DISTINCT requirement-id set
        # surviving the browser submit — never a literal row count.
        batch_id = int(psql(
            f"SELECT id FROM tp_ai_batch WHERE project_id={pid} ORDER BY id DESC LIMIT 1"))
        assert batch_id, "batch row not found after browser submit"
        stored = sorted({int(v) for v in psql(
            f"SELECT requirement_id FROM tp_ai_task WHERE batch_id={batch_id} "
            "AND requirement_id IS NOT NULL").splitlines() if v}, reverse=True)
        assert stored == ids_desc, \
            f"browser submit lost linkage: persisted {stored}, expected {ids_desc}"

        # 4. coverage decrements the gap chip, without coupling to the
        # generation queue: the manual case link must have removed its own
        # requirement (hard), and the rendered chip number is bracketed by the
        # same-source uncovered endpoint read before and after the navigation
        # (coverage is monotone — the set can only shrink, never grow). A
        # literal n-1 would race the generator, and waiting for a full drain
        # hangs behind the 800s channel-timeout floor (r1973 windows).
        cr = api_client.post("/cases", json={"title": f"联动覆盖用例-{uniq}", "projectId": pid})
        assert cr.status_code == 200 and cr.json().get("success") is True, \
            f"case create http={cr.status_code} {cr.text[:200]}"
        data = cr.json()["data"]
        case_id = data if not isinstance(data, dict) else (data.get("id") or data.get("caseId"))
        assert case_id, f"case create returned no id: {cr.text[:200]}"
        lr = api_client.post(f"/requirements/{ids_desc[0]}/cases", json={"caseIds": [case_id]})
        assert lr.status_code == 200 and lr.json().get("success") is True, \
            f"link case http={lr.status_code} {lr.text[:200]}"

        def _uncovered_snapshot():
            pass
            body_u = api_client.get(
                f"/projects/{pid}/requirements/uncovered?page=1&size=200").json().get("data") or {}
            ids = {int(r["id"]) for r in body_u.get("list") or []}
            return int(body_u.get("total") or len(ids)), ids

        total_before, uncovered_ids = _uncovered_snapshot()
        assert ids_desc[0] not in uncovered_ids, \
            f"manual coverage did not decrement its requirement: {sorted(uncovered_ids)}"
        _reopen_ai_gen_for_project(page, pid)
        chip = page.locator('[data-test="ai-gen-gap-chip"]')
        if total_before == 0:
            expect(chip).to_have_count(0, timeout=15000)
        else:
            expect(chip).to_be_visible(timeout=15000)
            m = re.search(r"\d+", chip.inner_text())
            assert m, f"chip number unreadable: {chip.inner_text()!r}"
            shown = int(m.group(0))
            total_after, _ = _uncovered_snapshot()
            assert total_after <= shown <= total_before, \
                f"chip {shown} drifted off the same-source bracket [{total_after},{total_before}]"

        assert_no_browser_issues(collectors["browser_issues"], "linkage submit")
        assert_no_errors(collectors, "linkage submit")
    finally:
        _purge_throwaway(api_client, pid)
