"""Ledger contract for the executor mirror of the reference namespace.

The executor kernel and dispatch table mirror the tracked ledger
tools/reference_namespace_ledger.json. This test is the in-process guard:
changing a constant here without updating the ledger (or vice versa) fails
the executor test family, even when the static suite is not run.
"""
import json
import pathlib
import unittest

from driver import reference_resolver
from driver import env_resolver

LEDGER_PATH = (pathlib.Path(__file__).resolve().parents[2]
               / "tools" / "reference_namespace_ledger.json")


def _ledger():
    with open(LEDGER_PATH, encoding="utf-8") as handle:
        return json.load(handle)


class ReferenceNamespaceLedgerTest(unittest.TestCase):

    def setUp(self):
        self.assertTrue(LEDGER_PATH.is_file(),
                        "tracked ledger missing: " + str(LEDGER_PATH))
        self.ledger = _ledger()

    def test_mock_functions_match_ledger_in_order(self):
        self.assertEqual(list(self.ledger["mock_functions"]),
                         list(env_resolver.MOCK_FUNCTIONS))

    def test_alias_reserved_heads_match_ledger(self):
        self.assertEqual(set(self.ledger["reserved_role_names"]),
                         set(env_resolver._ALIAS_RESERVED_HEADS))

    def test_stage_stop_keys_match_ledger_in_walk_order(self):
        self.assertEqual(list(self.ledger["stage_stop_keys"]),
                         list(reference_resolver._STAGE_STOP.keys()))

    def test_retired_namespace_has_no_kernel_head(self):
        for retired in self.ledger["retired_families"]:
            self.assertNotIn(retired, set(env_resolver._ALIAS_RESERVED_HEADS))
            self.assertNotIn(retired, set(self.ledger["reserved_role_names"]))


if __name__ == "__main__":
    unittest.main()
