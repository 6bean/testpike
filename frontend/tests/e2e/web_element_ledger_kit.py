"""Shared kit for the page element library E2E specs (worst-scale ledger
page + survey panel). Single source for the installed-env DSN reader, the
fixture purge and the group/inner row locators, per the shared-logic rule.
"""
import os

import psycopg2
from playwright.sync_api import expect
from conftest import MOUNT_BUDGET_MS  # shared mount/navigate wait budget

REPO_ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__),
                                         "..", "..", ".."))
# Demo page shared by the ledger specs; one literal keeps the seeded group
# key and the fixture page address from drifting apart between suites.
DEMO_PAGE_URL = "https://shop.example.com/demo/page0"
DEMO_PAGE_KEY = "/demo/page0"
PAGES_TABLE = "[data-test='ledger-pages-table']"
# Only outer (group) rows carry the expand toggle; inner element tables have
# no expand column, so this selector counts groups and never their contents.
OUTER_ROW = PAGES_TABLE + " tr.el-table__row:has(.el-table__expand-icon)"


def dsn():
    env = {}
    with open(os.path.join(REPO_ROOT, ".env")) as fh:
        for line in fh:
            line = line.strip()
            if line and not line.startswith("#") and "=" in line:
                k, v = line.split("=", 1)
                env[k.strip()] = v.strip().strip('"')
    url = env["DB_URL"].replace("jdbc:postgresql://", "").replace("jdbc:", "")
    return f"postgresql://{env['DB_USERNAME']}:{env['DB_PASSWORD']}@{url}"


def purge_ledger_fixture(project_id, ids):
    """Remove the fixture project and its element rows by owned id set."""
    with psycopg2.connect(dsn()) as conn, conn.cursor() as cur:
        cur.execute("DELETE FROM tp_web_element WHERE id = ANY(%s)", (ids,))
        cur.execute("DELETE FROM tp_project WHERE id = %s", (project_id,))
        conn.commit()


def seed_page_element(project_suffix, anchors_json, page_key=DEMO_PAGE_KEY):
    """Create a throwaway project holding one page group with one anchored
    element and return (project_id, element_id). Callers purge both by id."""
    with psycopg2.connect(dsn()) as conn, conn.cursor() as cur:
        cur.execute(
            "INSERT INTO tp_project (name, code, created_by) "
            "VALUES (%s, %s, 1) RETURNING id",
            (project_suffix, project_suffix),
        )
        inserted = cur.fetchone()
        assert inserted is not None
        project_id = inserted[0]
        cur.execute(
            "INSERT INTO tp_web_element (project_id, name, page_key, anchors, state) "
            "VALUES (%s, %s, %s, %s::jsonb, %s) RETURNING id",
            (project_id, f"elem_{project_suffix}_00", page_key, anchors_json, 0),
        )
        inserted = cur.fetchone()
        assert inserted is not None
        element_id = inserted[0]
        conn.commit()
    return project_id, element_id


def group_row(page, page_key):
    return page.locator(OUTER_ROW, has_text=page_key).first


def expand_group(page, page_key):
    """Toggle the group expansion exactly once (re-clicking would collapse
    it again, which is how the panel spec originally raced the refetch)."""
    icon = group_row(page, page_key).locator(".el-table__expand-icon")
    if "expand-icon--expanded" not in (icon.get_attribute("class") or ""):
        icon.click()


def create_profile_via_ui(page, profile_name, start_url):
    """Single source (R40) for creating a site profile through the drawer
    form: opens the create form, fills name and start address, saves and
    waits for the ledger row, returning that row locator."""
    page.locator("[data-test='profile-create-btn']").click()
    form = page.locator("[data-test='profile-form']")
    expect(form).to_be_visible()
    form.locator("[data-test='profile-field-name']").fill(profile_name)
    form.locator("[data-test='profile-field-start-url']").fill(start_url)
    form.locator("[data-test='profile-save-btn']").click()
    row = page.locator("[data-test='profile-table'] tr.el-table__row",
                       has_text=profile_name).first
    expect(row).to_be_visible(timeout=MOUNT_BUDGET_MS)
    return row


def inner_rows(page, page_key):
    return page.locator(f"[data-test='ledger-elements-{page_key}'] tr.el-table__row")
