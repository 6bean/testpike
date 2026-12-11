"""Rendered geometry of the request-body explanation blocks on the login-state ledger.

User report: the placeholder explanation under the request-body template was
squeezed into a narrow centred column, a few characters per line. The
stylesheet now stretches the block to the card width and left-aligns the hint,
so the hint paragraph must span the container and its line boxes must be wider
than eight characters. The same document then re-applies the old squeeze rule
as a negative control and asserts the measurement turns red - a geometry
assertion that cannot fail is worthless.

Both surfaces appear on one page: the immediate-test card (probe body) and the
keep-alive card (keep-alive body). Each measurement is taken from the real
browser box model, never from stylesheet text.
"""
import pytest
from playwright.sync_api import expect

from conftest import (
    BASE_URL,
    assert_no_errors,
    seed_project,
    MOUNT_BUDGET_MS,
    click_after_mount,
)
from issues_monitor import assert_no_browser_issues

MIN_SPAN_RATIO = 0.9
MIN_LINE_CHARS = 8


def _measure(page, hint_selector: str) -> dict:
    """Box model of the hint paragraph, its container and its first line box."""
    return page.evaluate(
        """(sel) => {
            const hint = document.querySelector(sel);
            if (!hint) { return {missing: true, sel}; }
            const container = hint.parentElement;
            const cs = getComputedStyle(hint);
            const range = document.createRange();
            range.selectNodeContents(hint);
            const lines = Array.from(range.getClientRects())
                .filter((r) => r.width > 0 && r.height > 0);
            const hintW = hint.getBoundingClientRect().width;
            const containerW = container.getBoundingClientRect().width;
            return {
                missing: false,
                hintWidth: hintW,
                containerWidth: containerW,
                spanRatio: containerW > 0 ? hintW / containerW : 0,
                firstLineWidth: lines.length ? lines[0].width : 0,
                lineCount: lines.length,
                fontSize: parseFloat(cs.fontSize) || 0,
                textAlign: cs.textAlign,
                text: (hint.textContent || '').trim(),
            };
        }""",
        hint_selector,
    )


def _assert_spans(geo: dict, label: str) -> None:
    assert not geo["missing"], f"{label}: hint paragraph missing from the rendered dialog"
    assert geo["containerWidth"] > 0, f"{label}: container has no width: {geo}"
    assert geo["spanRatio"] >= MIN_SPAN_RATIO, (
        f"{label}: hint spans {geo['spanRatio']:.2f} of the container "
        f"({geo['hintWidth']:.1f}/{geo['containerWidth']:.1f}px), below {MIN_SPAN_RATIO}"
    )
    assert geo["firstLineWidth"] > MIN_LINE_CHARS * geo["fontSize"], (
        f"{label}: first line box {geo['firstLineWidth']:.1f}px is narrower than "
        f"{MIN_LINE_CHARS} characters at {geo['fontSize']}px"
    )
    assert geo["textAlign"] in ("left", "start"), (
        f"{label}: hint is {geo['textAlign']}-aligned, expected left"
    )


def _apply_squeeze(page) -> None:
    page.evaluate(
        """() => {
            const st = document.createElement('style');
            st.id = 'tp-geometry-negative-control';
            st.textContent = '.probe-body-wrap{align-items:center !important}'
                + '.probe-body-hint{width:fit-content !important;text-align:center !important}';
            document.head.appendChild(st);
        }"""
    )


def _drop_squeeze(page) -> None:
    page.evaluate(
        """() => {
            const st = document.getElementById('tp-geometry-negative-control');
            if (st) { st.remove(); }
        }"""
    )


def _pick_post(page, select_selector: str) -> None:
    page.locator(select_selector).click()
    option = page.locator('.el-select-dropdown__item:visible', has_text='POST').first
    expect(option).to_be_visible(timeout=MOUNT_BUDGET_MS)
    option.click()


@pytest.mark.timeout(300)
def test_request_body_hint_spans_full_width(logged_in, collectors, api_client, uniq):
    page = logged_in
    pid = seed_project(api_client, uniq, "GEOM", display_name=f"布局量测{uniq}")  # no-cjk-keep: user-visible sample name asserted as rendered
    state_name = f"geom-{uniq}"
    created = api_client.post("/session-states", json={
        "projectId": pid,
        "stateName": state_name,
        "kind": "token",
        "credKey": f"geom_{uniq[:6]}",
        "secret": f"geom-secret-{uniq}",
        "accountLabel": f"geom-{uniq}",
    })
    assert created.status_code == 200 and created.json().get("code") == "0", created.text[:300]
    state_id = created.json()["data"]
    try:
        page.goto(f"{BASE_URL}/#/login-states?projectId={pid}", wait_until="domcontentloaded")
        expect(page.locator('[data-test="login-state-page"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
        expect(page.locator('[data-test="login-state-table"] .el-table__row')).to_have_count(1, timeout=MOUNT_BUDGET_MS)

        # --- immediate-test card: the body block appears once the verb leaves GET.
        click_after_mount(page.locator('[data-test="login-state-probe-btn"]').first)
        probe_dialog = page.locator('[data-test="login-state-probe-dialog"]')
        expect(probe_dialog).to_be_visible(timeout=15000)
        _pick_post(page, '[data-test="login-state-probe-method"]')
        expect(page.locator('[data-test="login-state-probe-body-wrap"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
        probe_geo = _measure(page, '[data-test="login-state-probe-body-hint"]')
        _assert_spans(probe_geo, "probe body hint")
        assert '占位符' in probe_geo["text"], f"probe hint wording drifted: {probe_geo['text'][:80]}"  # no-cjk-keep: user-visible hint asserted as rendered

        # Negative control inside the same document: the old squeeze rule must
        # turn this very measurement red, otherwise the assertion proves nothing.
        _apply_squeeze(page)
        squeezed = _measure(page, '[data-test="login-state-probe-body-hint"]')
        assert squeezed["spanRatio"] < MIN_SPAN_RATIO, (
            f"negative control failed: squeezed hint still spans {squeezed['spanRatio']:.2f}"
        )
        _drop_squeeze(page)
        expect(probe_dialog).to_be_visible(timeout=5000)
        probe_dialog.locator(".el-dialog__headerbtn").click()
        expect(probe_dialog).to_be_hidden(timeout=MOUNT_BUDGET_MS)

        # --- keep-alive card: same shared block, long hint only on non-GET verbs.
        page.locator('[data-test="login-state-keepalive-btn"]').first.click()
        ka_dialog = page.locator('[data-test="login-state-keepalive-dialog"]')
        expect(ka_dialog).to_be_visible(timeout=15000)
        _pick_post(page, '[data-test="login-state-keepalive-method"]')
        expect(page.locator('[data-test="login-state-keepalive-side-effect"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)
        ka_geo = _measure(page, '[data-test="login-state-keepalive-body-hint"]')
        _assert_spans(ka_geo, "keep-alive body hint")
        assert '占位符' in ka_geo["text"], f"keep-alive hint wording drifted: {ka_geo['text'][:80]}"  # no-cjk-keep: user-visible hint asserted as rendered
        _apply_squeeze(page)
        ka_squeezed = _measure(page, '[data-test="login-state-keepalive-body-hint"]')
        assert ka_squeezed["spanRatio"] < MIN_SPAN_RATIO, (
            f"negative control failed: squeezed keep-alive hint spans {ka_squeezed['spanRatio']:.2f}"
        )
        _drop_squeeze(page)

        assert_no_errors(collectors, "login-state request-body geometry")
        assert_no_browser_issues(collectors["browser_issues"], "login-state request-body geometry")
    finally:
        api_client.delete(f"/session-states/{state_id}")
