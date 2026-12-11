"""Acceptance journey for the adaptive multi-round generation mode.

The AI generate page accepts a seed scenario and a coverage criterion, then runs
several draft/probe rounds through the real chain (admin -> core -> ai-service).
This journey proves the user-visible contract: the mode switch renders the
adaptive form with the server-owned round cap, the submit button starts the
run, the progress card renders immediately and its elapsed counter advances
while the rounds are in flight, and the terminal card names the stop reason in
plain words next to the per-round transcript.

One run burns real model calls, so the journey fires exactly once and never
retries; a red run must be triaged from the artifact, not re-fired blindly.
"""

import time

import pytest
from playwright.sync_api import expect

from conftest import (
    click_after_mount,
    MOUNT_BUDGET_MS,
    assert_no_errors,
    BASE_URL,
)

pytestmark = pytest.mark.timeout(900)

# Plain-word stop reasons rendered by the adaptive result card.
STOP_TEXTS = (
    "覆盖已完成",
    "连续两轮没有新增覆盖",
    "已到达轮次上限",
    "本批成本已达上限",
)

SEED_SCENARIO = (
    "Verify the admin health endpoint: GET /actuator/health must answer HTTP 200 "
    "and the body must report status UP."
)
ACCEPTANCE_CRITERIA = "the health endpoint answers HTTP 200; the body reports status UP"


def _mk_project(api, uniq):
    name = f"自适应多轮项目_{uniq}"
    code = f"AD{uniq[:6].upper()}"
    r = api.post("/projects", json={"name": name, "code": code})
    assert r.status_code == 200, f"project create failed: {r.status_code} {r.text[:300]}"
    body = r.json()
    assert body.get("code") == "0", f"project create refused: {body.get('msg')}"
    # The create endpoint answers with the new id directly.
    pid = body["data"]
    assert isinstance(pid, int), f"unexpected project payload: {pid!r}"
    return pid


def _elapsed_seconds(page) -> int:
    text = page.locator('[data-test="ai-gen-adaptive-elapsed"]').inner_text()
    digits = "".join(ch for ch in text if ch.isdigit())
    assert digits, f"elapsed counter has no number: {text!r}"
    return int(digits)


def test_adaptive_mode_progress_and_terminal_card(logged_in, api_client, collectors, uniq):
    page = logged_in
    pid = _mk_project(api_client, uniq)

    page.goto(f"{BASE_URL}/#/ai/generate?projectId={pid}", wait_until="domcontentloaded")
    page.reload(wait_until="domcontentloaded")
    expect(page.locator('[data-test="ai-gen-form"]')).to_be_visible(timeout=15000)

    # Mode switch renders the adaptive form; the round cap is read-only server state.
    click_after_mount(page.locator('[data-test="ai-gen-mode"]').get_by_text("自适应多轮生成").first)  # no-cjk-keep: rendered Chinese UI text is the selector target
    form = page.locator('[data-test="ai-gen-adaptive-form"]')
    expect(form).to_be_visible(timeout=MOUNT_BUDGET_MS)
    expect(page.locator('[data-test="ai-gen-adaptive-max-rounds"]')).to_be_visible()
    cap_text = page.locator('[data-test="ai-gen-adaptive-max-rounds"]').inner_text()
    assert any(ch.isdigit() for ch in cap_text), f"round cap not shown: {cap_text!r}"

    # Element Plus puts the data-test attribute on the inner field, so scope by
    # the adaptive form and address its two textareas in order (seed, criteria).
    boxes = page.locator('[data-test="ai-gen-adaptive-form"] textarea')
    expect(boxes).to_have_count(2, timeout=MOUNT_BUDGET_MS)
    boxes.nth(0).fill(SEED_SCENARIO)
    boxes.nth(1).fill(ACCEPTANCE_CRITERIA)
    submit = page.locator('[data-test="ai-gen-adaptive-submit"]')
    expect(submit).to_be_enabled(timeout=5000)

    t_click = time.monotonic()
    submit.click()

    # The progress card is a local render: it must appear while the rounds run.
    card = page.locator('[data-test="ai-gen-adaptive-progress"]')
    expect(card).to_be_visible(timeout=8000)
    assert time.monotonic() - t_click < 8, "progress card did not render promptly"

    # R62/R67: the run's frames land on an anchor task row and ride the shared
    # tail drawer — visible while the blocking call is still in flight, not
    # only after it returns.
    drawer = card.locator('[data-test="task-tail-drawer"]')
    expect(drawer).to_be_visible(timeout=60000)
    expect(drawer.locator('[data-windowed-row]').first).to_be_visible(timeout=180000)

    # Elapsed counter advances once per second while rounds are in flight.
    first_elapsed = _elapsed_seconds(page)
    page.wait_for_timeout(4000)
    second_elapsed = _elapsed_seconds(page)
    assert second_elapsed > first_elapsed, (
        f"elapsed counter stalled: {first_elapsed} -> {second_elapsed}"
    )

    # Terminal card: plain-word stop reason, rounds summary and a non-empty transcript.
    stop_tag = page.locator('[data-test="ai-gen-adaptive-stop-reason"]')
    expect(stop_tag).to_be_visible(timeout=600_000)
    stop_text = stop_tag.inner_text()
    assert any(token in stop_text for token in STOP_TEXTS), (
        f"stop reason is not a plain-word verdict: {stop_text!r}"
    )
    expect(page.locator('[data-test="ai-gen-adaptive-summary"]')).to_be_visible()
    transcript = page.locator('[data-test="ai-gen-adaptive-transcript"]').inner_text()
    assert transcript.strip(), "per-round transcript is empty"

    # Progress card leaves the running face once the terminal card lands.
    expect(card.locator('[data-test="ai-gen-adaptive-elapsed"]')).to_have_count(0)

    # A settled run keeps its frames readable on the same drawer (R67 revisit):
    # replay title, frames still listed — never a blank box, never a second
    # event channel.
    expect(drawer).to_be_visible()
    expect(drawer.locator('[data-windowed-row]').first).to_be_visible()

    assert_no_errors(collectors, "adaptive multi-round mode")
