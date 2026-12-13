"""Bidirectional fixture for the xdist worker clamp.

The directory sits in pytest.ini ``norecursedirs``, so the normal suite never
collects it. scripts/e2e_worker_clamp_selftest.py runs it on purpose: every
case appends the worker id that executed it to ``TP_E2E_CLAMP_LEDGER`` and
holds it briefly, so the distinct-id count after the session equals the
number of workers xdist really froze (the printed clamp line alone proved
nothing and lied in the field twice).

No Chromium starts here: the cases only sleep, which keeps the proof about
the worker count itself rather than about machine slots.
"""
import os
import time

import pytest

CASE_COUNT = 12
HOLD_S = 0.6


@pytest.mark.parametrize("case", range(CASE_COUNT))
def test_record_executing_worker(case):
    ledger = os.environ.get("TP_E2E_CLAMP_LEDGER", "").strip()
    assert ledger, ("the clamp selftest must export TP_E2E_CLAMP_LEDGER; "
                    "run scripts/e2e_worker_clamp_selftest.py instead of "
                    "this file directly")
    worker = os.environ.get("PYTEST_XDIST_WORKER", "main")
    with open(ledger, "a", encoding="utf-8") as fh:
        fh.write(f"{worker}\n")
    time.sleep(HOLD_S)
