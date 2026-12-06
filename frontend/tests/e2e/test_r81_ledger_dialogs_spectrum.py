# -*- coding: utf-8 -*-
""" repayment door: R81 zero-phantom-scrollbar geometry gauge wired to
every dialog of the page element library (WebElementLedgerView).

Form is the single-source gauge from dialog_geom.py (R40 — the measurement
was proved once by test_r81_phantom_dialog_scrollbar.py and repaid on the
login-state doors; this suite only consumes it, no second gauge).

Doors exercised on the real chain (vite dev -> admin 8081 -> core Feign
-> PostgreSQL) with a throwaway project deep-linked through the URL
segment (R30):
 1. create door — ledger-create-dialog
 2. survey door — ledger-survey-dialog (open/close only, no submit)
 3. census door — ledger-census-dialog (read-only census result)
 4. anchors door — ledger-anchors-dialog (row action in an expanded
 page group; dense variant
 allowed to reach the cap
 but must keep its footer)
Three zero-tolerance checks ride every journey: 4xx/5xx, console
error/warning, browser Issues.
"""
import uuid

import psycopg2
import pytest
from conftest import BASE_URL, assert_no_errors, MOUNT_BUDGET_MS
from dialog_geom import assert_dialog_zero_phantom_scrollbar
from playwright.sync_api import expect
from web_element_ledger_kit import (dsn, expand_group, group_row, inner_rows,
                                    purge_ledger_fixture)

pytestmark = pytest.mark.timeout(300)

PAGE_URL = "https://shop.example.com/demo/page0"
PAGE_KEY = "/demo/page0"
ROW_COUNT = 5  # one group is enough to reach a row-level anchors door


@pytest.fixture()
def small_ledger():
    """Throwaway project + 5 candidate rows under one page key.

    Direct inserts follow the ledger page precedent (no bulk write API by
    design); rows are purged by captured id and the project row is removed
    in the finalizer (R37: factory baseline projects untouched).
    """
    suffix = uuid.uuid4().hex[:8]
    ids = []
    with psycopg2.connect(dsn()) as conn, conn.cursor() as cur:
        cur.execute(
            "INSERT INTO tp_project (name, code, created_by) "
            "VALUES (%s, %s, 1) RETURNING id",
            (f"e2e-r81we-{suffix}", f"e2e-r81we-{suffix}"),
        )
        project_id = cur.fetchone()[0]
        for i in range(ROW_COUNT):
            cur.execute(
                "INSERT INTO tp_web_element (project_id, name, page_key, anchors, state) "
                "VALUES (%s, %s, %s, %s::jsonb, %s) RETURNING id",
                (
                    project_id,
                    f"elem_{suffix}_{i:02d}",
                    PAGE_KEY,
                    '[{"type":"css","value":"#r81-'
                    + str(i)
                    + '","strength":0.9,"note":""}]',
                    0,
                ),
            )
            ids.append(cur.fetchone()[0])
        conn.commit()
    yield {"project_id": project_id, "ids": ids}
    purge_ledger_fixture(project_id, ids)


def _open_page(page, project_id):
    page.goto(
        f"{BASE_URL}/#/web-elements?projectId={project_id}",
        wait_until="domcontentloaded",
    )
    expect(page.locator("[data-test='web-element-ledger-page']")).to_be_visible(
        timeout=MOUNT_BUDGET_MS
    )


def _measure_and_close(page, dialog_sel, close_sel=None):
    assert_dialog_zero_phantom_scrollbar(page, dialog_sel)
    if close_sel:
        page.locator(close_sel).click()
    else:
        page.keyboard.press("Escape")
    expect(page.locator(dialog_sel)).not_to_be_visible(timeout=MOUNT_BUDGET_MS)


def test_r81_ledger_page_dialog_spectrum(logged_in, collectors, small_ledger):
    page = logged_in
    _open_page(page, small_ledger["project_id"])

    # --- door 1: create dialog (ProjectOwnerEcho + 3-field form)
    page.locator("[data-test='ledger-create-btn']").click()
    expect(page.locator("[data-test='ledger-create-dialog']")).to_be_visible(
        timeout=MOUNT_BUDGET_MS
    )
    _measure_and_close(
        page,
        "[data-test='ledger-create-dialog']",
        "[data-test='ledger-create-cancel']",
    )

    # --- door 2: survey dialog (opened only; the survey itself is a long
    # async run owned by other specs, this door proves its own geometry)
    page.locator("[data-test='ledger-survey-btn']").click()
    expect(page.locator("[data-test='ledger-survey-dialog']")).to_be_visible(
        timeout=MOUNT_BUDGET_MS
    )
    _measure_and_close(
        page,
        "[data-test='ledger-survey-dialog']",
        "[data-test='ledger-survey-cancel']",
    )

    # --- door 3: census dialog (read-only count result on the md tier)
    page.locator("[data-test='ledger-census-ledger-btn']").click()
    expect(page.locator("[data-test='ledger-census-dialog']")).to_be_visible(
        timeout=MOUNT_BUDGET_MS
    )
    expect(page.locator("[data-test='ledger-census-counts']")).to_be_visible(
        timeout=MOUNT_BUDGET_MS
    )
    _measure_and_close(
        page,
        "[data-test='ledger-census-dialog']",
        "[data-test='ledger-census-close']",
    )

    # --- door 4: anchors dialog over a real row inside an expanded group
    expect(group_row(page, PAGE_KEY)).to_be_visible(timeout=MOUNT_BUDGET_MS)
    expand_group(page, PAGE_KEY)
    expect(inner_rows(page, PAGE_KEY)).to_have_count(ROW_COUNT, timeout=MOUNT_BUDGET_MS)
    inner_rows(page, PAGE_KEY).first.locator(
        "[data-test='ledger-edit-anchors']"
    ).click()
    expect(page.locator("[data-test='ledger-anchors-dialog']")).to_be_visible(
        timeout=MOUNT_BUDGET_MS
    )
    # The anchors door swaps md/lg by density; both shapes must keep the
    # R81 invariant (below-cap: no scroll no gutter; at-cap: footer shown).
    _measure_and_close(page, "[data-test='ledger-anchors-dialog']")

    assert_no_errors(collectors)
