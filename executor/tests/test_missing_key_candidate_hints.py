"""Missing-reference rejections name the closest existing keys (executor layer).

One fixture per named domain (ENV / DATA / VAR / global / SESSION): a typo
key plus a near-miss existing key. With production wiring the rejection
keeps the original sentence byte-identical and appends the ranked
candidates (edit distance ascending, ties lexicographic, capped by the
dispatched payload key refSuggestMaxCandidates, shipped default 3) plus the
literal UI entry path in the dispatched locale. Default wiring (no
suggest) stays byte-identical so the golden equivalence spectrum is intact.
"""
import unittest

from driver import ref_suggest
from driver.env_resolver import (
    DataKeyMissingError,
    EnvPlaceholderError,
    GlobalVarUndefinedError,
    SessionArtifactMissingError,
    VarUndefinedError,
)
from driver.reference_resolver import resolve_reference_envelope


def _envelope(steps, env_vars=None, data_vars=None, vars_pool=None,
              session=None, **carriers):
    env = {
        "steps": steps,
        "envVars": dict(env_vars or {}),
        "dataVars": dict(data_vars or {}),
        "vars": dict(vars_pool or {}),
        "aliases": {},
        "engine": {"baseUrl": "https://target.example"},
    }
    if session is not None:
        env["_sessionArtifacts"] = dict(session)
    env.update(carriers)
    return env


def _raised(fn, *args, **kwargs):
    try:
        fn(*args, **kwargs)
    except ValueError as exc:
        return exc
    raise AssertionError("expected a rejection, got none")


class CandidateRanking(unittest.TestCase):
    """The ranking kernel: edit distance asc, ties lexicographic, cap."""

    def test_closest_key_first(self):
        ranked = ref_suggest.rank_candidates(
            "tokenA", {"secret": None, "token": None, "tokn": None}, 3)
        self.assertEqual(ranked, ["token", "tokn", "secret"])

    def test_cap_and_zero_disables(self):
        pool = {"a1": None, "a2": None, "ab": None, "xyz": None}
        self.assertEqual(
            len(ref_suggest.rank_candidates("a", pool, 2)), 2)
        self.assertEqual(ref_suggest.rank_candidates("a", pool, 0), [])

    def test_identical_key_never_suggested(self):
        self.assertEqual(
            ref_suggest.rank_candidates("same", {"same": None, "sami": None},
                                        3), ["sami"])


class OptionParsing(unittest.TestCase):
    """Cap/locale ride the dispatched payload; bad or absent falls back."""

    def test_absent_carriers_use_shipped_defaults(self):
        opts = ref_suggest.options_from({"steps": []})
        self.assertEqual(opts["limit"], ref_suggest.DEFAULT_LIMIT)
        self.assertEqual(opts["locale"], "zh")

    def test_carrier_override_and_guards(self):
        opts = ref_suggest.options_from(
            {"refSuggestMaxCandidates": "5", "refSuggestLocale": "en-US"})
        self.assertEqual(opts["limit"], 5)
        self.assertEqual(opts["locale"], "en")
        bad = ref_suggest.options_from({"refSuggestMaxCandidates": "abc"})
        self.assertEqual(bad["limit"], ref_suggest.DEFAULT_LIMIT)
        neg = ref_suggest.options_from({"refSuggestMaxCandidates": -2})
        self.assertEqual(neg["limit"], ref_suggest.DEFAULT_LIMIT)


class DomainHintFixtures(unittest.TestCase):
    """One missing-key fixture per named domain, candidates consistent."""

    def _resolve(self, envelope, **over):
        kwargs = {"suggest": True}
        kwargs.update(over)
        return resolve_reference_envelope(envelope, **kwargs)

    def _assert_hint(self, exc, base_cls, missing_key, domain,
                     expected_candidate, entry_path):
        base = str(base_cls([missing_key]))
        self.assertTrue(str(exc).startswith(base),
                        "original sentence must stay byte-identical")
        self.assertIn(expected_candidate, str(exc))
        self.assertIn(entry_path, str(exc))

    def test_env_missing_key_names_closest_and_path(self):
        env = _envelope([{"url": "{{ENV:tokenA}}/api"}],
                        env_vars={"token": "t", "secret": "s"})
        exc = _raised(self._resolve, env)
        self.assertIsInstance(exc, EnvPlaceholderError)
        self._assert_hint(exc, EnvPlaceholderError, "tokenA", "env",
                          "token",
                          ref_suggest.entry_path("env", "zh"))

    def test_data_missing_key_names_closest_and_path(self):
        env = _envelope([{"value": "{{DATA:ACCONT}}"}],
                        data_vars={"ACCOUNT": "u1"})
        exc = _raised(self._resolve, env)
        self.assertIsInstance(exc, DataKeyMissingError)
        self._assert_hint(exc, DataKeyMissingError, "ACCONT", "data",
                          "ACCOUNT", ref_suggest.entry_path("data", "zh"))

    def test_var_missing_key_names_closest_and_path(self):
        env = _envelope([{"id": "{{VAR:userIdd}}"}],
                        vars_pool={"userId": 42, "order": 7})
        exc = _raised(self._resolve, env)
        self.assertIsInstance(exc, VarUndefinedError)
        self._assert_hint(exc, VarUndefinedError, "userIdd", "var",
                          "userId", ref_suggest.entry_path("var", "zh"))

    def test_global_missing_key_matches_prefixed_store(self):
        env = _envelope([{"g": "{{global.tenantt}}"}],
                        vars_pool={"global.tenant": "t"})
        exc = _raised(self._resolve, env)
        self.assertIsInstance(exc, GlobalVarUndefinedError)
        self._assert_hint(exc, GlobalVarUndefinedError, "tenantt", "global",
                          "tenant", ref_suggest.entry_path("global", "zh"))

    def test_session_missing_key_names_closest_and_path(self):
        env = _envelope([{"token": "{{SESSION:jwtt}}"}], session={"jwt": "a"})
        exc = _raised(self._resolve, env)
        self.assertIsInstance(exc, SessionArtifactMissingError)
        self._assert_hint(exc, SessionArtifactMissingError, "jwtt", "session",
                          "jwt", ref_suggest.entry_path("session", "zh"))


class WiringContract(unittest.TestCase):
    """Default off keeps the golden spectrum; carriers never leak."""

    def test_default_call_stays_byte_identical(self):
        env = _envelope([{"url": "{{ENV:tokenA}}/api"}],
                        env_vars={"token": "t"})
        exc = _raised(resolve_reference_envelope, env)
        self.assertEqual(str(exc), str(EnvPlaceholderError(["tokenA"])))

    def test_carrier_keys_never_reach_the_resolved_tree(self):
        env = _envelope([{"url": "https://ok/api"}],
                        refSuggestMaxCandidates=2, refSuggestLocale="en")
        out, _events = resolve_reference_envelope(env, suggest=True)
        self.assertNotIn("refSuggestMaxCandidates", out)
        self.assertNotIn("refSuggestLocale", out)

    def test_english_locale_when_dispatched(self):
        env = _envelope([{"url": "{{ENV:tokenA}}/api"}],
                        env_vars={"token": "t"},
                        refSuggestLocale="en")
        exc = _raised(self._enhance, env)
        self.assertIn(ref_suggest.entry_path("env", "en"), str(exc))
        self.assertNotIn(ref_suggest.entry_path("env", "zh"), str(exc))

    def _enhance(self, envelope):
        return resolve_reference_envelope(envelope, suggest=True)

    def test_limit_carrier_caps_candidates(self):
        env = _envelope([{"url": "{{ENV:tokenB}}/api"}],
                        env_vars={"tokenA": "t", "zzzz": "u"},
                        refSuggestMaxCandidates=1)
        exc = _raised(self._enhance, env)
        self.assertIn("tokenA", str(exc))
        self.assertNotIn("zzzz", str(exc))

    def test_empty_existing_set_still_points_entry_path(self):
        env = _envelope([{"value": "{{DATA:ghost}}"}])
        exc = _raised(self._enhance, env)
        self.assertIn(ref_suggest.entry_path("data", "zh"), str(exc))


if __name__ == "__main__":
    unittest.main()
