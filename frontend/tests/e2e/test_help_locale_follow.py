"""Help content follows the UI language immediately .

Seed a synthetic English-only help domain through SQL (fixture-created rows,
domain-scoped cleanup, factory zh rows untouched), then judge the real render:
after switching the top-bar language the "?" drawer serves the English track
(title + body) and after switching back the English probe disappears from the
Chinese index. Completion-by-AI is not on this road: the seeded domain is
fully covered in en, so the read hits storage directly and the assertion is
deterministic without any LLM hop.
"""
from playwright.sync_api import expect

from conftest import BASE_URL, assert_no_errors, sql_query
from conftest import key_after_mount


PROBE_DOMAIN = "ZLOCPROBE"
PROBE_TITLE_EN = "Locale probe chapter one"
PROBE_BODY_MARK = "probe-english-body-marker"
PROBE_TITLE_ZH_ABSENT = "Locale probe"


def _seed_en_chapters(marker: str) -> None:
    sql_query(
        "INSERT INTO tp_help_doc (domain_code, title, body_md, sort_no, version, lang) VALUES "
        f"('{PROBE_DOMAIN}', '{PROBE_TITLE_EN}', '## {PROBE_TITLE_EN}\\n\\n{PROBE_BODY_MARK}-{marker} "
        "answers what the English track serves.', 1, 'vprobe', 'en'), "
        f"('{PROBE_DOMAIN}', 'Locale probe chapter two', 'second english chapter "
        f"{PROBE_BODY_MARK}-second-{marker}', 2, 'vprobe', 'en')"
    )


def _cleanup() -> None:
    sql_query(f"DELETE FROM tp_help_doc WHERE domain_code = '{PROBE_DOMAIN}'")


def _open_drawer(page):
    page.locator('[data-test="header-help-btn"]').first.click()
    drawer = page.locator('[data-test="help-drawer"]')
    expect(drawer).to_be_visible(timeout=8000)
    return drawer


def _switch_language(page, option: str) -> None:
    page.locator('[data-test="lang-switch"]').click()
    page.locator(f'[data-test="lang-option-{option}"]').click()
    page.wait_for_timeout(400)


def test_help_locale_switch_follows_tracks(logged_in, collectors, uniq):
    page = logged_in
    _seed_en_chapters(uniq)
    try:
        page.goto(f"{BASE_URL}/#/dashboard", wait_until="domcontentloaded")

        # Chinese track: the English-only probe domain is absent.
        drawer = _open_drawer(page)
        expect(drawer.locator('[data-test="help-doc-item"]').first).to_be_visible(timeout=8000)
        expect(drawer.locator(f'[data-test="help-doc-item"]:has-text("{PROBE_TITLE_ZH_ABSENT}")')
               ).to_have_count(0, timeout=4000)
        key_after_mount(page, drawer.locator('[data-test="help-doc-item"]').first, "Escape")
        page.wait_for_timeout(400)

        # English track: the same door now lists and renders the English rows.
        _switch_language(page, "en")
        drawer = _open_drawer(page)
        probe = drawer.locator(f'[data-test="help-doc-item"]:has-text("{PROBE_TITLE_EN}")')
        expect(probe.first).to_be_visible(timeout=8000)
        probe.first.click()
        expect(drawer.locator('.help-doc-title')).to_contain_text(PROBE_TITLE_EN, timeout=8000)
        expect(drawer.locator('.help-body')).to_contain_text(PROBE_BODY_MARK, timeout=8000)

        # Back to Chinese: the probe leaves the index again (cache was dropped
        # and the door re-read with lang=zh).
        page.keyboard.press("Escape")
        page.wait_for_timeout(400)
        _switch_language(page, "zh")
        drawer = _open_drawer(page)
        expect(drawer.locator('[data-test="help-doc-item"]').first).to_be_visible(timeout=8000)
        expect(drawer.locator(f'[data-test="help-doc-item"]:has-text("{PROBE_TITLE_ZH_ABSENT}")')
               ).to_have_count(0, timeout=4000)

        assert_no_errors(collectors, "help bilingual switch follows tracks")
    finally:
        _cleanup()
