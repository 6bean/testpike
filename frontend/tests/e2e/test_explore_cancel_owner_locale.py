"""Explore owner-door refusal: wire contract + zh session screen posture.

The admin bridge answers 403 (code 40301) with a stable ``message_key`` when a
tester deletes another user's exploration session, so the frontend resolver can
render the localized sentence. This spec pins three live facts observed through
the real stack:

1. the non-creator DELETE reaches the guard and carries the message key
   (the English ``msg`` is only the fallback for un-keyed consumers);
2. the list page honestly hides the cancel door from a non-creator in a zh
   session, so the raw English fallback can never reach the screen by clicking;
3. the owner still sees the door on their own row.

Part of the owner-door bilingual refusal regression family (R83
content-language split): the backend keeps an English fallback sentence, the
frontend resolver renders the localized one from the wire key.
"""
import httpx
from playwright.sync_api import expect

from conftest import (
    API_BASE,
    BASE_URL,
    TESTER_PASSWORD,
    add_member,
    api_login_pair,
    assert_no_errors,
    inject_user_token,
    pick_project_in_header,
    seed_project,
    sql_query,
)
from issues_monitor import assert_no_browser_issues

OWNER_KEY = "admin.exploreCancelNeedsOwner"


def _tester_client(username: str) -> httpx.Client:
    token, refresh = api_login_pair(username, TESTER_PASSWORD)
    return httpx.Client(
        base_url=API_BASE,
        timeout=15,
        headers={"Authorization": f"Bearer {token}"},
    )


def _cleanup(pid: int, sid: int | None) -> None:
    if sid is not None:
        sql_query(f"DELETE FROM tp_explore_step WHERE session_id = {sid}")
        sql_query(f"DELETE FROM tp_explore_session WHERE id = {sid}")
    sql_query(f"DELETE FROM tp_credential WHERE project_id = {pid}")
    sql_query(f"DELETE FROM tp_user_project WHERE project_id = {pid}")
    sql_query(f"DELETE FROM tp_project WHERE id = {pid}")


def test_explore_cancel_owner_locale(logged_in, api_client, collectors, uniq):
    page = logged_in
    project_name = f"探索属主门{uniq[:8]}"  # no-cjk-keep: user-visible display name carried by the header picker
    pid = seed_project(api_client, uniq, "ECL", display_name=project_name)
    user_a = f"t{uniq[:6]}aowner"
    user_b = f"t{uniq[:6]}bother"
    uid_a, _ = mk_tester_named(api_client, user_a)
    uid_b, _ = mk_tester_named(api_client, user_b)
    add_member(api_client, pid, uid_a)
    add_member(api_client, pid, uid_b)
    sid = None
    try:
        with _tester_client(user_a) as ca, _tester_client(user_b) as cb:
            r = ca.post("/explore/sessions", json={
                "projectId": pid,
                "goalText": "open the local cart page and confirm the title",
                "startUrl": f"{BASE_URL}/e2e-cart",
                "confirm": True,
            })
            assert r.status_code == 200 and r.json().get("code") == "0", r.text[:300]
            sid = r.json()["data"]["session"]["id"]

            # 1) the non-creator wire contract: 403 + stable message key
            r = cb.delete(f"/explore/sessions/{sid}")
            assert r.status_code == 403, f"expected 403, got {r.status_code}: {r.text[:200]}"
            body = r.json()
            assert body.get("code") == "40301", body
            assert body.get("message_key") == OWNER_KEY, (
                f"refusal must carry the locale key so the zh UI renders Chinese: {body}"
            )
            assert (body.get("msg") or "").startswith("Only the creator"), (
                f"legacy fallback sentence must stay for un-keyed consumers: {body}"
            )

            # 2) zh session on screen: the door is honestly absent for a non-creator
            inject_user_token(page, user_b, TESTER_PASSWORD)
            pick_project_in_header(page, project_name)
            page.goto(f"{BASE_URL}/#/explore", wait_until="domcontentloaded")
            expect(page.locator('[data-test="explore-list-page"]')).to_be_visible(timeout=15000)
            expect(page.locator(f'[data-test="explore-open-{sid}"]')).to_be_visible(timeout=15000)
            assert page.locator(f'[data-test="explore-cancel-{sid}"]').count() == 0, (
                "a non-creator must never be offered the cancel door: the English "
                "backend fallback could then reach the screen instead of zh copy"
            )

            # 3) the owner sees the door on the same row (the split is by ownership)
            inject_user_token(page, user_a, TESTER_PASSWORD)
            pick_project_in_header(page, project_name)
            page.goto(f"{BASE_URL}/#/explore", wait_until="domcontentloaded")
            expect(page.locator('[data-test="explore-list-page"]')).to_be_visible(timeout=15000)
            expect(page.locator(f'[data-test="explore-cancel-{sid}"]')).to_be_visible(timeout=15000)

        assert_no_errors(collectors, "explore owner-door locale")
        assert_no_browser_issues(collectors["browser_issues"], "explore owner-door locale")
    finally:
        _cleanup(pid, sid)


def mk_tester_named(api, username: str):
    """Create a disabled-list tester with a caller-chosen unique name."""
    r = api.post("/users", json={
        "username": username, "password": TESTER_PASSWORD, "displayName": username,
        "email": f"{username}@test.local", "phone": "", "role": 1,
    })
    assert r.status_code == 200 and r.json().get("code") == "0", f"tester create failed: {r.text[:300]}"
    return r.json()["data"], username
