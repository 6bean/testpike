""" page-anchor help grounding, two live tracks (dock + standalone page).

The L3 window proved the server-side chain rides the asking page's anchor into
the provider position; this spec closes the browser-side half: from a business
page the dock surface, and from the standalone chat page its own domain anchor,
must both render the anchored help chapter as a named source card in the
answered turn.

Track A (dock over /llm-configs): the citation set must contain the asking
 page's own domain chapter title.
Track B (standalone /ai/chat): the anchored domain is the chat page's own
 help domain, so the citation set must contain that domain chapter title.

Provider-position stub wiring reuses the single-source helper from the ai-chat
page family (R40, no inline copy). Citations are hard-asserted per iron rule 5d
(no conditional wrapping that could blind the render). Each track owns one
scratch project so the shared session never leaks one track's sealed turn into
the other's assertions.
"""
import pytest
from chat_spectrum_support import DOCK, INPUT, send_unambiguous
from conftest import (
    BASE_URL,
    MOUNT_BUDGET_MS,
    assert_no_errors,
    click_after_mount,
    inject_token,
    pick_project_in_header,
    purge_project,
    seed_project,
    sql_query,
)
from playwright.sync_api import expect
from test_ai_chat_page import wire_chatstream_stub

pytestmark = [pytest.mark.timeout(300), pytest.mark.xdist_group("ai-chat-exec-switch")]

ASK = "这个页面是做什么的？"  # no-cjk-keep: the reported user question verbatim is the probe payload
LLM_CHAPTER = "大模型接入、密钥与用量治理"  # no-cjk-keep: zh help chapter title asserted by name
AI_CHAT_CHAPTER = "AI 对话：随时提问，全程可见"  # no-cjk-keep: zh help chapter title asserted by name


def _cite_titles(page):
    """Titles of every source card in the last assistant turn (hard, non-empty)."""
    turn = page.locator('[data-test="chat-msg"][data-role="assistant"]').last
    expect(turn.locator('[data-test="chat-dock-citations"]')).to_be_visible(timeout=15000)
    cards = turn.locator('[data-test^="chat-cite-"]')
    count = cards.count()
    assert count >= 1, "the anchored turn must render at least one source card"
    return [cards.nth(i).locator(".chat-cite-title").inner_text().strip() for i in range(count)]


def _wait_answered_turn(page):
    """Common tail: the run goes through the streaming door and seals."""
    expect(page.locator('[data-test="chat-dock-stop"]')).to_be_visible(timeout=60000)
    expect(page.locator('[data-test="chat-dock-stop"]')).to_have_count(0, timeout=180000)


def _open_dock_and_ask(page, url, project_name):
    """Track A shape: dock over a system page that never consumes the URL
    project deep link, so the header context must land first — the dock send
    door stays closed while the header reads "no project" (observed failure:
    Enter silently dropped with the placeholder asking to pick a project).
    """
    inject_token(page)
    page.goto(url, wait_until="domcontentloaded")
    pick_project_in_header(page, project_name)
    expect(page.locator('[data-test="ai-chat-fab"]')).to_be_visible(timeout=15000)
    click_after_mount(page.locator('[data-test="ai-chat-fab"]'))
    expect(page.locator(DOCK)).to_be_visible(timeout=MOUNT_BUDGET_MS)
    expect(page.locator(INPUT)).to_be_visible(timeout=MOUNT_BUDGET_MS)
    send_unambiguous(page, ASK)
    _wait_answered_turn(page)


def _ask_on_standalone_page(page, url):
    """Track B shape: the standalone chat page owns its composer; opening the
    dock on top of it would double-render the input door and every dock
    selector becomes a strict-mode collision (observed failure: chat-dock-input
    resolved to two textareas, page-side + dock-side).
    """
    inject_token(page)
    page.goto(url, wait_until="domcontentloaded")
    # 30s mount budget: this route lazy-imports the whole view chunk, and a
    # cold boot right behind a build/parallel-window burst measured >15s
    # (observed at 14:22; quiet-machine probe mounts in ~2.5s).
    expect(page.locator('[data-test="ai-chat-page"]')).to_be_visible(timeout=30000)
    expect(page.locator(INPUT)).to_be_visible(timeout=MOUNT_BUDGET_MS)
    send_unambiguous(page, ASK)
    _wait_answered_turn(page)


def test_dock_on_business_page_cites_page_domain_chapter(page, collectors, api_client, uniq):
    """Track A: the dock opened over /llm-configs cites that page's own domain chapter."""
    pname = f"页锚台{uniq}"  # no-cjk-keep: zh scratch project name feeds the header picker
    pid = seed_project(api_client, uniq, "PGANCHD", display_name=pname)
    stub = wire_chatstream_stub(pid, uniq)
    try:
        _open_dock_and_ask(page, f"{BASE_URL}/#/llm-configs?projectId={pid}", pname)
        titles = _cite_titles(page)
        assert any(LLM_CHAPTER in t for t in titles), (
            f"dock track lost the page-domain chapter: {titles}")
        assert_no_errors(collectors, "t803 dock page-anchor cites")
    finally:
        stub.terminate()
        sql_query(f"DELETE FROM tp_llm_config WHERE name LIKE '%-{uniq}'")
        purge_project(api_client, pid)


def test_standalone_chat_page_cites_own_domain_chapter(page, collectors, api_client, uniq):
    """Track B: the standalone chat page anchors on its own help domain chapter."""
    pid = seed_project(api_client, uniq, "PGANCHA")
    stub = wire_chatstream_stub(pid, uniq)
    try:
        _ask_on_standalone_page(page, f"{BASE_URL}/#/ai/chat?projectId={pid}")
        titles = _cite_titles(page)
        assert any(AI_CHAT_CHAPTER in t for t in titles), (
            f"standalone track lost the chat-page domain chapter: {titles}")
        assert_no_errors(collectors, "t803 standalone page-anchor cites")
    finally:
        stub.terminate()
        sql_query(f"DELETE FROM tp_llm_config WHERE name LIKE '%-{uniq}'")
        purge_project(api_client, pid)
