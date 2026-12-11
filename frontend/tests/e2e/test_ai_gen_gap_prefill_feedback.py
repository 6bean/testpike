"""One-click gap fill feedback E2E (real browser, real chain).

The case-gap handoff used to run fully synchronously: the button showed no
loading state, up to a page of textareas was created in a single render, and the
success toast named only the filled count while the uncovered total silently
stayed behind. This test pins the three acceptance points:

1. loading state plus a counted progress line within 100 ms of the click;
2. no long task above 200 ms while the rows land in frame chunks
   (PerformanceObserver sampling, real browser main thread);
3. the terminal receipt names both the filled count and the uncovered total,
   and the remainder stays reachable through the continue entry.

Fixture scale is above one server page (240 uncovered rows against a 200-row
page), so the capped-fill path is exercised by real data rather than by an empty
project. Real chain only: admin 8081 -> core; no mocking.

Parallel safety: the project and its requirements are created per test with a
unique suffix.
"""
import json
import os
import time

import httpx
import pytest
from conftest import (
    ADMIN_PASSWORD,
    ADMIN_USERNAME,
    API_BASE,
    BASE_URL,
    CHAT_WARM_BUDGET_MS,  # shared P16 lazy-route warm budget
    MOUNT_BUDGET_MS,  # shared mount/navigate wait budget
    api_login,
    assert_no_errors,
    click_after_mount,
)
from playwright.sync_api import expect

pytestmark = pytest.mark.timeout(900)

# Above the 200-row server page so the fill is capped and the remainder entry is
# part of the contract under test.
GAP_ROWS = 240
SERVER_PAGE = 200
REMAINDER = GAP_ROWS - SERVER_PAGE

# The click must show a visible change inside this budget; a full frame on a
# loaded page is ~16 ms, the rest is Vue's render tick.
FEEDBACK_BUDGET_MS = 100
# Single render of one frame chunk must stay below this; anything above means
# the rows are still landing in one blocking pass.
LONG_TASK_BUDGET_MS = 200

PROBE_JS = """
() => {
  const probe = window.__gapFillProbe = {
    clickedAt: null, progressAt: null, loadingAt: null,
    longTasks: [], messages: [], observerError: null,
  };
  try {
    new PerformanceObserver((list) => {
      for (const e of list.getEntries()) probe.longTasks.push(Math.round(e.duration));
    }).observe({entryTypes: ['longtask']});
  } catch (err) {
    probe.observerError = String(err);
  }
  const check = () => {
    const prog = document.querySelector('[data-test="ai-gen-gap-fill-progress"]');
    if (prog && probe.progressAt === null) probe.progressAt = performance.now();
    const btn = document.querySelector('[data-test="ai-gen-gap-fill"]');
    if (btn && btn.classList.contains('is-loading') && probe.loadingAt === null) {
      probe.loadingAt = performance.now();
    }
    for (const m of document.querySelectorAll('.el-message')) {
      const text = (m.textContent || '').trim();
      if (text && !probe.messages.includes(text)) probe.messages.push(text);
    }
  };
  window.__gapFillProbeCheck = check;
  const btn = document.querySelector('[data-test="ai-gen-gap-fill"]');
  if (btn) btn.addEventListener('click', () => { probe.clickedAt = performance.now(); }, true);
  new MutationObserver(check).observe(document.body, {
    childList: true, subtree: true, attributes: true, characterData: true,
  });
  return true;
}
"""


def _mk_project(api, uniq):
    name = f"GapFill_{uniq}"
    code = f"GAP{uniq[:6].upper()}"
    r = api.post("/projects", json={"name": name, "code": code})
    assert r.status_code == 200, f"project create http {r.status_code}: {r.text[:300]}"
    body = r.json()
    assert body.get("code") == "0", f"project create business failure: {body.get('msg')}"
    return body["data"], name


def _mk_requirements(api, pid, count):
    created = 0
    for idx in range(count):
        r = api.post(
            f"/projects/{pid}/requirements",
            json={
                "title": f"Gap fixture requirement {idx + 1}: sign-in recovers after a failed attempt",
                "acceptanceCriteria": f"After {idx + 1} failed attempts the account stays unlocked and the reason is shown",
            },
        )
        assert r.status_code == 200, f"requirement create http {r.status_code}: {r.text[:300]}"
        body = r.json()
        assert body.get("code") == "0", f"requirement create business failure: {body.get('msg')}"
        created += 1
    return created


def _uncovered_total(pid):
    token = api_login(ADMIN_USERNAME, ADMIN_PASSWORD)
    r = httpx.get(
        f"{API_BASE}/projects/{pid}/requirements/uncovered",
        params={"page": 1, "size": 1},
        headers={"Authorization": f"Bearer {token}"},
        timeout=15,
    )
    assert r.status_code == 200, f"uncovered read-back http {r.status_code}: {r.text[:300]}"
    body = r.json()
    assert body.get("code") == "0", f"uncovered read-back business failure: {body.get('msg')}"
    return body["data"]["total"]


def test_gap_prefill_shows_loading_progress_and_remainder(logged_in, api_client, collectors, uniq):
    page = logged_in
    pid, pname = _mk_project(api_client, uniq)
    _mk_requirements(api_client, pid, GAP_ROWS)
    total = _uncovered_total(pid)
    assert total == GAP_ROWS, f"fixture holds {total} uncovered rows, expected {GAP_ROWS}"

    # P16 lazy-route warm: the first visit to this route makes vite compile the
    # ai/generate chunks and it re-optimizes deps whenever the frontend tree was
    # edited, so a click measured right after a cold mount absorbs that window
    # (r1810 attribution of the 137/248 ms feedback reds). Warm the route once
    # without any measurement, then run the measured round on a warm page.
    route = f"{BASE_URL}/#/ai/generate?projectId={pid}"
    page.goto(route, wait_until="domcontentloaded")
    expect(page.locator('[data-test="ai-gen-gap-chip"]')).to_be_visible(
        timeout=CHAT_WARM_BUDGET_MS)

    page.goto(route, wait_until="domcontentloaded")
    page.reload(wait_until="domcontentloaded")
    # The header project segment is the single context channel; the page-level
    # ownership echo retired, so the landed context is read off the header switcher.
    ctx = page.locator('[data-test="project-ctx-select"]').first
    expect(ctx).to_be_visible(timeout=15_000)
    expect(ctx).to_contain_text(pname, timeout=15_000)

    chip = page.locator('[data-test="ai-gen-gap-chip"]')
    expect(chip).to_be_visible(timeout=15_000)
    expect(chip).to_contain_text(str(GAP_ROWS), timeout=15_000)

    page.evaluate(PROBE_JS)
    fill_btn = page.locator('[data-test="ai-gen-gap-fill"]')
    click_after_mount(fill_btn)

    # Terminal receipt: both numbers, and the remainder still reachable. The
    # continue entry only appears once the fill pass has settled.
    continue_btn = page.locator('[data-test="ai-gen-gap-continue"]')
    expect(continue_btn).to_be_visible(timeout=180_000)
    expect(continue_btn).to_contain_text(str(REMAINDER), timeout=MOUNT_BUDGET_MS)

    probe = page.evaluate("() => window.__gapFillProbe")
    # Numbers land on disk before any assertion so a failing run still reports
    # what the browser actually measured.
    with open(
        os.path.expanduser("~/.hermes/cache/scratch/gap-fill-probe.json"),
        "w",
        encoding="utf-8",
    ) as fh:
        json.dump(
            {
                "rows": GAP_ROWS,
                "filled": SERVER_PAGE,
                "remainder": REMAINDER,
                "clicked_at": probe["clickedAt"],
                "loading_at": probe["loadingAt"],
                "progress_at": probe["progressAt"],
                "long_tasks": probe["longTasks"],
                "messages": probe["messages"],
                "measured_at": time.strftime("%F %T"),
            },
            fh,
            ensure_ascii=False,
            indent=2,
        )
    assert probe["observerError"] is None, f"long task observer failed: {probe['observerError']}"
    assert probe["clickedAt"] is not None, "click listener never fired"

    # 1. visible feedback inside the budget
    assert probe["loadingAt"] is not None, "fill button never entered its loading state"
    assert probe["progressAt"] is not None, "counted progress line never rendered"
    loading_ms = probe["loadingAt"] - probe["clickedAt"]
    progress_ms = probe["progressAt"] - probe["clickedAt"]
    assert loading_ms <= FEEDBACK_BUDGET_MS, (
        f"button loading state arrived {loading_ms:.0f} ms after the click "
        f"(budget {FEEDBACK_BUDGET_MS} ms) - the click still reads as frozen"
    )
    assert progress_ms <= FEEDBACK_BUDGET_MS, (
        f"counted progress line arrived {progress_ms:.0f} ms after the click "
        f"(budget {FEEDBACK_BUDGET_MS} ms)"
    )

    # 2. no blocking render while the rows land
    blocking = [d for d in probe["longTasks"] if d > LONG_TASK_BUDGET_MS]
    assert not blocking, (
        f"main thread blocked for {blocking} ms during the fill "
        f"(budget {LONG_TASK_BUDGET_MS} ms) - rows are not landing in frame chunks"
    )

    # 3. terminal receipt names both counts
    messages = " | ".join(probe["messages"])
    assert str(SERVER_PAGE) in messages, (
        f"terminal receipt does not name the filled count {SERVER_PAGE}: {messages}"
    )
    assert str(GAP_ROWS) in messages, (
        f"terminal receipt does not name the uncovered total {GAP_ROWS}: {messages}"
    )

    # 4. the batch editor windows its rows: the list holds a full server page but
    #    only the viewport band is in the DOM, and the tail is still reachable.
    geometry = page.evaluate(
        """
        () => {
          const box = document.querySelector('[data-test="ai-gen-batch-scroll"]');
          const inputs = box.querySelectorAll('[data-test^="ai-gen-batch-input-"]');
          const countLine = document.querySelector('[data-test="ai-gen-batch-count"]');
          const firstRow = inputs.length ? inputs[0].closest('.batch-row') : null;
          return {
            dom: inputs.length,
            client: box.clientHeight,
            scroll: box.scrollHeight,
            rowHeight: firstRow ? firstRow.getBoundingClientRect().height : 0,
            countText: (countLine ? countLine.textContent : '').trim(),
            lastIndex: inputs.length
              ? Number(inputs[inputs.length - 1].getAttribute('data-test').split('-').pop())
              : -1,
          };
        }
        """
    )
    with open(
        os.path.expanduser("~/.hermes/cache/scratch/gap-fill-geometry.json"),
        "w",
        encoding="utf-8",
    ) as fh:
        json.dump(geometry, fh, ensure_ascii=False, indent=2)

    assert str(SERVER_PAGE) in geometry["countText"], (
        f"count line does not report the {SERVER_PAGE} filled rows: {geometry['countText']}"
    )
    assert geometry["rowHeight"] > 0, f"row geometry unreadable: {geometry}"
    visible_rows = max(1, -(-geometry["client"] // int(geometry["rowHeight"])))
    assert geometry["dom"] <= 2 * visible_rows + 2, (
        f"{geometry['dom']} rows in the DOM against {visible_rows} visible - "
        f"the batch list is not windowed ({geometry})"
    )
    assert geometry["scroll"] > geometry["client"] * 2, (
        f"scroll box height {geometry['scroll']} does not cover the full list "
        f"({geometry['client']} visible) - the spacers are missing"
    )

    page.evaluate(
        """
        () => {
          const box = document.querySelector('[data-test="ai-gen-batch-scroll"]');
          box.scrollTop = box.scrollHeight;
        }
        """
    )
    expect(page.locator(f'[data-test="ai-gen-batch-input-{SERVER_PAGE - 1}"]')).to_be_visible(
        timeout=15_000
    )

    assert_no_errors(collectors, "one-click gap fill feedback")
