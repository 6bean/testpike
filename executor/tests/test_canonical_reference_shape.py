"""Canonical reference shape contract for the single-pass resolver.

New artefacts emit the colon uppercase form ``RUN:key`` / ``GLOBAL:key``.
The legacy dot forms ``RUN.key`` / ``global.key`` stay parseable forever
(compatibility layer lives on the resolve side only, production sides emit
canonical). Both shapes must resolve byte-identically against the same
variable store, and missing keys must keep the fail-closed behaviour.
"""
import unittest

from driver.env_resolver import (
    GlobalVarUndefinedError,
    VarStore,
    VarUndefinedError,
    resolve_global,
    resolve_vars,
    substitute_global,
    substitute_vars,
)


class CanonicalColonShapeResolves(unittest.TestCase):
    def test_run_colon_resolves_like_dot_form(self):
        store = VarStore({"total": "42"})
        dot = substitute_vars("sum={{RUN.total}}", store, {})
        colon = substitute_vars("sum={{RUN:total}}", store, {})
        self.assertEqual("sum=42", dot)
        self.assertEqual(dot, colon)

    def test_global_colon_resolves_prefixed_then_bare(self):
        store = VarStore({"global.site": "shop"})
        dot_missing = {}
        colon_missing = {}
        dot = substitute_global("host={{global.site}}", store, dot_missing)
        colon = substitute_global("host={{GLOBAL:site}}", store, colon_missing)
        self.assertEqual("host=shop", colon)
        self.assertEqual(dot, colon)
        self.assertEqual({}, dot_missing)
        self.assertEqual({}, colon_missing)
        bare_store = VarStore({"region": "east"})
        self.assertEqual(
            "region=east",
            substitute_global("region={{GLOBAL:region}}", bare_store, {}),
        )

    def test_mixed_forms_in_one_string_resolve_together(self):
        store = VarStore({"total": "42", "global.site": "shop"})
        missing = {}
        out = substitute_vars(
            "{{RUN:total}}/{{RUN.total}}", store, missing)
        self.assertEqual("42/42", out)
        self.assertEqual({}, missing)
        out = substitute_global(
            "{{GLOBAL:site}}/{{global.site}}", store, missing)
        self.assertEqual("shop/shop", out)
        self.assertEqual({}, missing)


class LegacyDotShapeStaysParseable(unittest.TestCase):
    """Replay zero drift: dot forms resolve exactly as before the change."""

    def test_dot_run_still_resolves_and_reports_missing(self):
        store = VarStore({"total": "42"})
        self.assertEqual("42", substitute_vars("{{RUN.total}}", store, {}))
        missing = {}
        self.assertEqual("{{RUN.absent}}", substitute_vars("{{RUN.absent}}", store, missing))
        self.assertIn("absent", missing)

    def test_dot_global_still_resolves_and_reports_missing(self):
        store = VarStore({"global.k": "v"})
        self.assertEqual("v", substitute_global("{{global.k}}", store, {}))
        missing = {}
        substitute_global("{{global.gone}}", store, missing)
        self.assertIn("gone", missing)


class FailClosedSemanticsPreserved(unittest.TestCase):
    def test_run_colon_missing_raises_var_undefined(self):
        store = VarStore({"other": "1"})
        with self.assertRaises(VarUndefinedError):
            resolve_vars({"v": "{{RUN:absent}}"}, store)

    def test_global_colon_missing_raises_global_undefined(self):
        store = VarStore({"other": "1"})
        with self.assertRaises(GlobalVarUndefinedError):
            resolve_global({"v": "{{GLOBAL:absent}}"}, store)

    def test_alias_preference_applies_to_colon_run(self):
        store = VarStore({"real": "value1"}, alias_map={"shown": "real"})
        self.assertEqual(
            "value1", substitute_vars("{{RUN:shown}}", store, {}))


if __name__ == "__main__":
    unittest.main()
