"""Traffic-material import door journey.

Covers: the api-inventory filter-bar door lands the shared SpecImportWizard on
the material tab; R71 file-pick feedback (echo name / remove reset /
whole-container drop with hover highlight / no browser file navigation);
deterministic HAR parsing into the preview; selection apply; and the silent
list re-read after the wizard closes (no manual refresh).
"""

import json
import re

import pytest
from conftest import (MOUNT_BUDGET_MS, 
    ADMIN_PASSWORD,
    BASE_URL,
    assert_no_errors,
    inject_user_token,
    pick_project_in_header,
    sql_query,
)
from conftest import click_after_mount
from playwright.sync_api import expect

pytestmark = pytest.mark.timeout(300)


def _api_ok(r):
    assert r.status_code == 200 and str(r.json().get("code")) == "0", f"API failed: {r.text[:300]}"
    return r.json()["data"]


def _har(uniq: str) -> str:
    def entry(method, url, status, body=None):
        item = {
            "request": {
                "method": method, "url": url,
                "headers": [{"name": "Accept", "value": "application/json"}],
                "queryString": [],
            },
            "response": {"status": status, "content": {"mimeType": "application/json", "text": "{}"}},
        }
        if body is not None:
            item["request"]["postData"] = {"mimeType": "application/json", "text": body}
        return item
    return json.dumps({
        "log": {
            "version": "1.2",
            "creator": {"name": "e2e-traffic-capture", "version": "1.0"},
            "entries": [
                entry("GET", f"https://shop.example.com/accounts/{uniq}", 200),
                entry("POST", "https://shop.example.com/orders", 201, '{"qty": 1}'),
            ],
        }
    })


def _dispatch_drag(page, selector: str | None, kind: str, file_name: str, text: str):
    """Dispatch a real bubbling DragEvent carrying a Files DataTransfer.

    Playwright's locator.dispatch_event would pass the handle as the event
    init dict, producing an event without dataTransfer; the guard listens on
    window in capture phase, so only a properly constructed DragEvent
    exercises it. The drop target is the whole container or the body when
    selector is None.
    """
    page.evaluate(
        """([sel, type, name, body]) => {
            const dt = new DataTransfer();
            dt.items.add(new File([body], name, { type: 'application/json' }));
            const el = sel ? document.querySelector(sel) : document.body;
            el.dispatchEvent(new DragEvent(type, {
                bubbles: true, cancelable: true, composed: true, dataTransfer: dt,
            }));
        }""",
        [selector, kind, file_name, text],
    )


R81_MEASURE = """() => {
  const dlg = document.querySelector('[data-test="spec-import-dialog"]').closest('.el-dialog');
  const cap = parseFloat(getComputedStyle(dlg).maxHeight) || Infinity;
  const dlgAtCap = dlg.getBoundingClientRect().height >= cap - 1;
  const hits = [];
  dlg.querySelectorAll('*').forEach((el) => {
    const cs = getComputedStyle(el);
    if (!['auto', 'scroll'].includes(cs.overflowY)) return;
    const over = el.scrollHeight - el.clientHeight;
    const gutter = el.offsetWidth - el.clientWidth;
    if (over <= 0 && gutter <= 0) return;
    const own = parseFloat(cs.maxHeight) || Infinity;
    hits.push({ cls: (el.className + '').toString().slice(0, 80), over, gutter,
                atOwnCap: el.clientHeight >= own - 2 });
  });
  return { dlgAtCap, hits };
}"""


def _assert_r81_no_phantom_scroll(page):
    """Below the dialog height cap no inner container may show overflow or a
    reserved scrollbar gutter; the cap branch itself is covered by the site
    gate test_r81_phantom_dialog_scrollbar. The probe is self-checked with a
    deliberately spilling element so a green run can never be a silent no-op."""
    probe = page.evaluate(R81_MEASURE)
    try:
        page.evaluate("""() => {
          const body = document.querySelector('[data-test="spec-import-dialog"]')
            .closest('.el-dialog').querySelector('.el-dialog__body');
          const f = document.createElement('div');
          f.id = 'r81-self-probe';
          f.className = 'r81-self-probe';
          f.style.cssText = 'overflow-y:auto;max-height:40px;height:40px';
          f.innerHTML = '<div style="height:300px"></div>';
          body.appendChild(f);
        }""")
        caught = page.evaluate(R81_MEASURE)
        hits = [h for h in caught["hits"] if h["cls"] == "r81-self-probe"]
        assert hits, "R81 probe is blind: injected spillover was not detected"
    finally:
        page.evaluate("""() => {
          const f = document.getElementById('r81-self-probe');
          if (f) f.remove();
        }""")
    offenders = [h for h in probe["hits"]
                 if not (probe["dlgAtCap"] or h["atOwnCap"])]
    assert not offenders, (
        f"phantom scrollbar below the height cap: {offenders}"
    )


def test_material_import_journey(page, collectors, api_client, uniq, tmp_path):
    project_name = f"MAT{uniq[:8]}"
    pid = _api_ok(api_client.post("/projects", json={"name": project_name, "code": f"M{uniq[:7]}"}))
    material_name = f"mat{uniq[:8]}"
    har_text = _har(uniq)
    try:
        inject_user_token(page, "admin", ADMIN_PASSWORD)
        page.goto(f"{BASE_URL}/#/api-inventory", wait_until="domcontentloaded")
        page.reload(wait_until="domcontentloaded")
        expect(page.locator('[data-test="api-inventory-page"]')).to_be_visible(timeout=15000)
        pick_project_in_header(page, project_name)

        door = page.locator('[data-test="api-inventory-material-btn"]')
        expect(door).to_be_visible(timeout=MOUNT_BUDGET_MS)
        click_after_mount(door)
        dialog = page.locator('[data-test="spec-import-dialog"]')
        expect(dialog).to_be_visible(timeout=5000)
        # R81: the material tab with a couple of fields must not carry any
        # vertical scrollbar while the dialog sits below its height cap
        page.wait_for_timeout(400)
        _assert_r81_no_phantom_scroll(page)

        # the door lands directly on the material tab: its drop container is
        # the visible panel content without any extra click
        drop = dialog.locator('[data-test="spec-import-material-drop"]')
        expect(drop).to_be_visible(timeout=5000)
        har_path = tmp_path / f"{material_name}.har"
        har_path.write_text(har_text, encoding="utf-8")
        echo = dialog.locator('[data-test="spec-import-material-echo"]')

        # R71-1: picking a file echoes name + size instantly
        dialog.locator('[data-test="spec-import-material-input"]').set_input_files(str(har_path))
        expect(echo).to_contain_text(f"{material_name}.har", timeout=5000)
        assert "B" in (echo.inner_text() or "")

        # R71-2: remove resets the echo and hides the reset affordance
        dialog.locator('[data-test="spec-import-material-remove"]').click()
        expect(echo).not_to_be_visible(timeout=5000)
        expect(dialog.locator('[data-test="spec-import-material-remove"]')).not_to_be_visible(timeout=5000)

        # R71-3/4: hovering the whole container highlights it and dropping
        # onto the container (not a tiny inner target) re-selects the file
        _dispatch_drag(page, '[data-test="spec-import-material-drop"]',
                       "dragover", f"{material_name}.har", har_text)
        expect(drop).to_have_class(re.compile(r"si-drop--hover"), timeout=3000)
        _dispatch_drag(page, '[data-test="spec-import-material-drop"]',
                       "drop", f"{material_name}.har", har_text)
        expect(echo).to_contain_text(f"{material_name}.har", timeout=5000)
        expect(drop).not_to_have_class(re.compile(r"si-drop--hover"), timeout=3000)

        # R71-5: a stray drop on the page body never navigates the tab away
        before_url = page.url
        _dispatch_drag(page, None, "drop", "stray.txt", "x")
        page.wait_for_timeout(300)
        assert page.url == before_url, "browser file navigation was not prevented"

        # deterministic parse through the shared wizard (no second parser)
        dialog.locator('[data-test="spec-import-doc-name"]').fill(material_name)
        dialog.locator('[data-test="spec-import-parse-btn"]').click()
        expect(dialog.locator('[data-test="spec-import-detected"]')).to_be_visible(timeout=30000)
        cards = dialog.locator('[data-test="spec-import-card"]')
        expect(cards).to_have_count(2, timeout=15000)

        # keep POST only, then apply
        get_card = cards.filter(has_text="GET").first
        get_card.locator('[data-test^="spec-import-check-"]').first.click()
        expect(dialog.locator('[data-test="spec-import-stat"]')).to_contain_text("1", timeout=5000)
        dialog.locator('[data-test="spec-import-apply-btn"]').click()
        # the door auto-collapses on the imported event and re-reads the
        # ledger itself: no close click, no manual refresh (R62/R71 design)
        expect(dialog).not_to_be_visible(timeout=MOUNT_BUDGET_MS)

        # silent re-read: the new spec shows in the inventory filter select
        # with no manual reload of the page
        spec_filter = page.locator('[data-test="api-inventory-filter-spec"]')
        expect(spec_filter).to_be_visible(timeout=MOUNT_BUDGET_MS)
        spec_filter.click()
        option = page.locator(
            ".el-select-dropdown:visible .el-select-dropdown__item:visible"
        ).filter(has_text=material_name).first
        expect(option).to_be_visible(timeout=MOUNT_BUDGET_MS)
        page.keyboard.press("Escape")

        cnt = sql_query(
            f"SELECT count(*) FROM tp_api_spec WHERE project_id = {pid} AND name = '{material_name}'")
        assert cnt == "1", f"spec ledger row missing: {cnt}"

        assert_no_errors(collectors, "material import journey")
    finally:
        sql_query(f"DELETE FROM tp_api_spec_preview WHERE project_id = {pid}")
        sql_query(f"DELETE FROM tp_api_spec WHERE project_id = {pid}")
        api_client.delete(f"/projects/{pid}")
        api_client.delete(f"/projects/{pid}/purge?force=true")
