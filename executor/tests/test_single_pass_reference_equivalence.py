"""Golden-spectrum equivalence harness for the single-pass reference resolver.

Oracle (legacy): the current nine-function pipeline, replayed here in exactly
the order api_runner drives it: ENV placeholders, DATA, pool credential
leftover gate, VAR/RUN, global, alias, auth credential leftover gate, gen,
session. The oracle builds directly on the legacy functions so a refactor of
the production call sites cannot silently move the bar.

Candidate (new): driver.reference_resolver -- one full-tree traversal plus a
namespace dispatch table. Ordering defenses (alias reserved heads, the
credential leftover scan before gen, the independent mock domain, the strict
namespace order that makes injected late-namespace text stay literal) are
encoded as table structure instead of call order.

Package bar (design ruling): every one of the 14 reference forms across the
4 branch shapes (legal / missing key / nested cascade / loop body) must be
byte-identical between oracle and candidate, error texts included; the
traversal-count anchor pins 7 -> 1. Capture mode (TP_GOLDEN_CAPTURE=1)
prints the golden table produced by real legacy runs so it can be embedded.
"""
import copy
import hashlib
import json
import os
import unittest

from driver.env_resolver import leftover_cred_ref_keys, leftover_cred_refs
from driver import env_resolver
from driver.env_resolver import (
    VarStore,
    resolve_alias,
    resolve_data,
    resolve_gen,
    resolve_global,
    resolve_mock,
    resolve_placeholders,
    resolve_session,
    resolve_url_template,
    resolve_vars,
)

CAPTURE = os.environ.get("TP_GOLDEN_CAPTURE") == "1"

CRED_GATE_MESSAGE = "credential leftover gate tripped"


def _canonical(payload):
    return json.dumps(payload, ensure_ascii=False, sort_keys=True,
                      separators=(",", ":"))


def _sha(text):
    return hashlib.sha256(text.encode("utf-8")).hexdigest()[:16]


class SinglePassEquivalence(unittest.TestCase):
    """Pins determinism first: fresh seeds become a shared counter and the
    clock becomes a fixed instant. Both pipelines consume the same patched
    helpers inside one test, so the patch cannot bias the comparison."""

    def setUp(self):
        self._old_seed = env_resolver.new_random_seed
        self._old_time = env_resolver.date_time
        self._pin_randomness()

        def _restore():
            env_resolver.new_random_seed = self._old_seed
            env_resolver.date_time = self._old_time

        self.addCleanup(_restore)

    def _pin_randomness(self):
        counter = iter(range(1000, 10000000, 7))
        env_resolver.new_random_seed = lambda: next(counter)
        env_resolver.date_time = lambda pattern=None: (
            "2026-12-06 18:30:00" if pattern is None else pattern)


# ---------------------------------------------------------------- corpus
# Fourteen reference forms x four branch shapes. The corpus deliberately pins
# the ASYMMETRY of the legacy order: a placeholder injected by an earlier
# namespace into a later namespace's token does NOT resolve (DATA runs before
# VAR), while an earlier token holding a later namespace reference DOES (ENV
# runs before DATA). Those directions are the exact semantics the dispatch
# table must reproduce without re-walking the tree.

def _envelope(steps, auth=None, env_vars=None, data_vars=None,
              vars_pool=None, aliases=None, session=None):
    env = {
        "steps": steps,
        "envVars": dict(env_vars or {}),
        "dataVars": dict(data_vars or {}),
        "vars": dict(vars_pool or {}),
        "aliases": dict(aliases or {}),
        "engine": {"baseUrl": "https://target.example"},
    }
    if auth is not None:
        env["auth"] = auth
    if session is not None:
        env["_sessionArtifacts"] = dict(session)
    return env


MOCK_REQUEST = {
    "path_vars": {"id": "42"},
    "query": {"tag": ["a", "b", "c"]},
    "headers": {"X-K": "hv"},
    "body_json": json.dumps({"data": {"name": "neo"}}),
}


def _cases():
    c = {}

    def chain(form, branch, env):
        c[form + "-" + branch] = ("chain", env)

    def url(form, branch, env):
        c[form + "-" + branch] = ("url", env)

    def mock(form, branch, node):
        c[form + "-" + branch] = ("mock", node)

    # 1 ENV {{ENV:key}}
    chain("env", "legal", _envelope([{"url": "{{ENV:HOST}}/api"}],
                                    env_vars={"HOST": "api.internal"}))
    chain("env", "missing", _envelope([{"url": "{{ENV:ABSENT}}"}]))
    chain("env", "nested", _envelope([{"url": "{{ENV:HOST}}"}],
                                     env_vars={"HOST": "{{DATA:DOMAIN}}"},
                                     data_vars={"DOMAIN": "x.test"}))
    chain("env", "loopvar", _envelope(
        [{"action": "loop", "count": 2,
          "steps": [{"url": "{{ENV:BASE}}/{{item.id}}"}]}],
        env_vars={"BASE": "svc"}))

    # 2 DATA {{DATA:key}}
    chain("data", "legal", _envelope([{"value": "{{DATA:ACCOUNT}}"}],
                                     data_vars={"ACCOUNT": "u1"}))
    chain("data", "missing", _envelope([{"value": "{{DATA:GONE}}"}]))
    chain("data", "nested", _envelope([{"value": "{{DATA:A}}"}],
                                      data_vars={"A": "{{ENV:B}}"}))
    chain("data", "loopvar", _envelope(
        [{"action": "loop", "count": 2,
          "steps": [{"value": "{{DATA:A}}-{{item.k}}"}]}],
        data_vars={"A": "p"}))

    # 3 VAR {{VAR:name}}
    chain("var", "legal", _envelope([{"id": "{{VAR:userId}}"}],
                                    vars_pool={"userId": 42}))
    chain("var", "missing", _envelope([{"id": "{{VAR:nope}}"}]))
    chain("var", "nested", _envelope([{"id": "{{VAR:a}}"}],
                                     vars_pool={"a": "{{VAR:b}}", "b": 9}))
    chain("var", "loopvar", _envelope(
        [{"action": "loop", "count": 2, "steps": [{"id": "{{VAR:i}}"}]}],
        vars_pool={"i": 1}))

    # 4 RUN {{RUN.name}} (synonym store lookup, plain key)
    chain("run", "legal", _envelope([{"h": "{{RUN.trace}}"}],
                                    vars_pool={"trace": "t-9"}))
    chain("run", "missing", _envelope([{"h": "{{RUN.ghost}}"}]))
    chain("run", "nested", _envelope([{"h": "{{RUN.a}}"}],
                                     vars_pool={"a": "{{DATA:d}}"},
                                     data_vars={"d": "v"}))
    chain("run", "loopvar", _envelope(
        [{"action": "loop", "count": 2,
          "steps": [{"h": "{{RUN.n}}-{{item.x}}"}]}], vars_pool={"n": 3}))

    # 5 global {{global.key}}
    chain("global", "legal", _envelope([{"g": "{{global.tenant}}"}],
                                       vars_pool={"global.tenant": "cn"}))
    chain("global", "missing", _envelope([{"g": "{{global.absent}}"}]))
    chain("global", "nested", _envelope([{"g": "{{global.k}}"}],
                                        vars_pool={"global.k": "{{DATA:p}"},
                                        data_vars={"p": "q"}))
    chain("global", "loopvar", _envelope(
        [{"action": "loop", "count": 2, "steps": [{"g": "{{global.k}}"}]}],
        vars_pool={"global.k": "z"}))

    # 6 SESSION {{SESSION:key}}
    chain("session", "legal", _envelope([{"token": "{{SESSION:jwt}}"}],
                                        session={"jwt": "abc"}))
    chain("session", "missing", _envelope([{"token": "{{SESSION:gone}}"}],
                                          session={}))
    chain("session", "nested", _envelope([{"token": "{{SESSION:a}}"}],
                                         session={"a": "{{DATA:t}"},
                                         data_vars={"t": "k"}))
    chain("session", "loopvar", _envelope(
        [{"action": "loop", "count": 2, "steps": [{"token": "{{SESSION:a}}"}]}],
        session={"a": "s"}))

    # 7 CRED {{CRED:key}} (auth leftover gate; body literals are not gated)
    chain("cred", "legal", _envelope([{"x": 1}], auth={"token": "injected"}))
    chain("cred", "missing", _envelope([{"x": 1}],
                                       auth={"token": "{{CRED:sk-live}}"}))
    chain("cred", "nested", _envelope([{"x": "{{CRED:sk-in-body}}"}]))
    chain("cred", "loopvar", _envelope(
        [{"action": "loop", "count": 1,
          "steps": [{"auth": {"h": "{{CRED:sk-loop}}"}}]}],
        auth={"k": "fine"}))

    # 8 PACK {{PACK:...}} retired namespace: the envelope tail gate
    # refuses every surviving token (industry packs were never opened)
    chain("pack", "legal", _envelope([{"p": "{{PACK:cn.example/sms}}"}]))
    chain("pack", "missing", _envelope([{"p": "{{PACK:whatever}}"}]))
    chain("pack", "nested", _envelope([{"p": "{{PACK:a/b}}-{{ENV:E}}"}],
                                      env_vars={"E": "1"}))
    chain("pack", "loopvar", _envelope(
        [{"action": "loop", "count": 2,
          "steps": [{"p": "{{PACK:a/b}}"}]}]))

    # 9 alias-dot {{order.id}} through the alias map
    chain("alias", "legal", _envelope([{"u": "{{order.id}}"}],
                                      vars_pool={"step3.id": 77},
                                      aliases={"order": "step3"}))
    chain("alias", "missing", _envelope([{"u": "{{order.absent}}"}]))
    chain("alias", "nested", _envelope([{"u": "{{order.id}}"}],
                                       vars_pool={"step3.id": "{{DATA:deep}"},
                                       aliases={"order": "step3"},
                                       data_vars={"deep": "dv"}))
    chain("alias", "loopvar", _envelope(
        [{"action": "loop", "count": 2, "steps": [{"u": "{{order.id}}"}]}],
        vars_pool={"step3.id": "v"}, aliases={"order": "step3"}))

    # 10 roles-dot scoped reference (head is an ordinary alias candidate)
    chain("roles", "legal", _envelope([{"r": "{{roles.admin}}"}],
                                      vars_pool={"roles.admin": "root"}))
    chain("roles", "missing", _envelope([{"r": "{{roles.guest}}"}]))
    chain("roles", "nested", _envelope([{"r": "{{roles.admin}}"}],
                                       vars_pool={"roles.admin": "{{ENV:U}"},
                                       env_vars={"U": "uu"}))
    chain("roles", "loopvar", _envelope(
        [{"action": "loop", "count": 2, "steps": [{"r": "{{roles.admin}}"}]}],
        vars_pool={"roles.admin": "a"}))

    # 11 @cred/ literal trips the pool leftover gate BEFORE consumption
    chain("atcred", "legal", _envelope([{"v": "{{VAR:k}}"}],
                                       vars_pool={"k": "plain"}))
    chain("atcred", "missing", _envelope([{"v": 1}],
                                         vars_pool={"k": "@cred/db-pw"}))
    chain("atcred", "nested", _envelope([{"v": "{{VAR:k}}"}],
                                        vars_pool={"k": "{{VAR:j}}",
                                                   "j": "@cred/inline"}))
    chain("atcred", "loopvar", _envelope(
        [{"action": "loop", "count": 2, "steps": [{"v": "{{VAR:k}}"}]}],
        vars_pool={"k": "safe"}))

    # 12 gen ${gen.fn(...)} (deterministic hash plus the seeded random family)
    chain("gen", "legal", _envelope([{"n": "${gen.md5(text=abc)}"}]))
    chain("gen", "missing", _envelope([{"n": "${gen.unknownFn(a=1)}"}]))
    chain("gen", "nested", _envelope(
        [{"n": "{{ENV:T}}"}],
        env_vars={"T": "${gen.md5(text={{DATA:z}})}"}, data_vars={"z": "vv"}))
    chain("gen", "loopvar", _envelope(
        [{"action": "loop", "count": 2, "steps": [{"n": "${gen.phone()}"}]}]))

    # 13 mock domain (served-request rendering, independent pipeline)
    mock("mock", "legal", {"q": "{{mock.query.tag}}"})
    mock("mock", "missing", {"q": "{{mock.header.X-Missing}}"})
    mock("mock", "nested", {"q": "{{mock.pathVar.id}}|${gen.md5(text=x)}"})
    mock("mock", "loopvar", {"steps": [{"a": "{{mock.cycle('tag',2)}}"
                                        }, {"b": "{{mock.cycle('tag',2)}}"
                                            }, {"c": "{{mock.now}}"}]})

    # 14 url template (relative form joins the base url exactly once)
    url("urltpl", "legal", _envelope([{"u": "/api/{{ENV:VER}}"}],
                                     env_vars={"VER": "v2"}))
    url("urltpl", "missing", _envelope([{"u": "/api/{{ENV:MISS}}"}]))
    url("urltpl", "nested", _envelope([{"u": "{{ENV:FULL}}"}],
                                      env_vars={"FULL": "https://a.example/x"}))
    url("urltpl", "loopvar", _envelope(
        [{"action": "loop", "count": 2, "steps": [{"u": "/l/{{item.i}}"}]}]))
    return c


# ---------------------------------------------------------------- legacy replay

def legacy_chain(envelope, session_consumed=True):
    env = copy.deepcopy(envelope)
    seed_events = []
    env_base = str((env.get("engine") or {}).get("baseUrl") or "") or None
    env_vars = dict(env.get("envVars") or {})
    env = resolve_placeholders(env, env_vars, env_base)
    data_vars = dict(env.pop("dataVars", None) or {})
    env = resolve_data(env, data_vars)
    pool_leftover = leftover_cred_ref_keys(env.get("vars") or {})
    if pool_leftover:
        raise ValueError(CRED_GATE_MESSAGE + ":pool:"
                         + ",".join(sorted(set(pool_leftover))))
    store = VarStore(dict(env.get("vars") or {}),
                     alias_map=dict(env.pop("aliases", None) or {}))
    env.pop("vars", None)
    env = resolve_vars(env, store)
    env = resolve_global(env, store)
    env = resolve_alias(env, store)
    leftover = leftover_cred_refs(env.get("auth"))
    if leftover:
        raise ValueError(CRED_GATE_MESSAGE + ":auth:"
                         + ",".join(sorted(set(leftover))))
    env = resolve_gen(env, seed_events)
    if session_consumed:
        env = resolve_session(env, dict(envelope.get("_sessionArtifacts") or {}))
    env.pop("_sessionArtifacts", None)
    env_resolver.assert_pack_namespace_retired(env)
    return env, seed_events


def legacy_signature(entry):
    mode = entry[0]
    if mode == "mock":
        events = []
        try:
            out = resolve_mock(entry[1], MOCK_REQUEST, events)
            return "ok:" + _canonical([out, events])
        except Exception as exc:  # noqa: BLE001 - signature IS the contract
            return "err:" + type(exc).__name__ + ":" + str(exc)
    env = entry[1]
    if mode == "url":
        try:
            return "ok:" + resolve_url_template(
                env["steps"][0]["u"], dict(env["envVars"]),
                env["engine"]["baseUrl"])
        except Exception as exc:  # noqa: BLE001
            return "err:" + type(exc).__name__ + ":" + str(exc)
    try:
        out, events = legacy_chain(env)
        return "ok:" + _canonical([out, events])
    except Exception as exc:  # noqa: BLE001
        return "err:" + type(exc).__name__ + ":" + str(exc)


# ---------------------------------------------------------------- candidate replay

def candidate_signature(entry):
    from driver import reference_resolver
    mode = entry[0]
    try:
        if mode == "mock":
            events = []
            out = reference_resolver.render_mock_template(
                entry[1], MOCK_REQUEST, events)
            return "ok:" + _canonical([out, events])
        env = entry[1]
        if mode == "url":
            return "ok:" + reference_resolver.resolve_url(
                env["steps"][0]["u"], dict(env["envVars"]),
                env["engine"]["baseUrl"])
        out, events = reference_resolver.resolve_reference_envelope(env)
        return "ok:" + _canonical([out, events])
    except Exception as exc:  # noqa: BLE001
        return "err:" + type(exc).__name__ + ":" + str(exc)


class SinglePassReferenceEquivalence(SinglePassEquivalence):
    def test_pack_family_is_rejected_by_both_pipelines(self):
        """Retirement contract: a surviving {{PACK:...}} token aborts the run
        on BOTH pipelines with a refusal that names the offending tokens and
        points at the ENV/DATA/VAR replacement, while every other family
        keeps resolving normally."""
        from driver import reference_resolver
        for name, entry in sorted(_cases().items()):
            if not name.startswith("pack-"):
                continue
            env = entry[1]
            for label, fn in (
                    ("candidate", lambda: reference_resolver
                     .resolve_reference_envelope(copy.deepcopy(env))),
                    ("oracle", lambda: legacy_chain(copy.deepcopy(env)))):
                try:
                    fn()
                except env_resolver.PackReferenceRetiredError as exc:
                    self.assertIn("{{PACK:", str(exc), name + " " + label)
                    self.assertIn("ENV/DATA/VAR", str(exc),
                                  name + " " + label)
                else:
                    self.fail("%s %s: PACK token must be refused"
                              % (name, label))
        control = _cases()["env-legal"][1]
        out, _ = reference_resolver.resolve_reference_envelope(
            copy.deepcopy(control))
        self.assertIn("api.internal", json.dumps(out, ensure_ascii=False))

    def test_golden_lock_pins_legacy_bytes(self):
        rows = []
        for name, entry in sorted(_cases().items()):
            digest = _sha(legacy_signature(entry))
            if CAPTURE:
                print("%r: %r," % (name, digest))
            rows.append((name, digest))
        if CAPTURE:
            self.assertEqual(56, len(rows))
            return
        self.assertEqual(56, len(_GOLDENS),
                         "the corpus and the golden table must move together")
        drift = [name for name, digest in rows if _GOLDENS.get(name) != digest]
        self.assertEqual([], drift,
                         "legacy pipeline drifted from the locked goldens: %s"
                         % ", ".join(drift))

    def test_candidate_matches_legacy_byte_for_byte(self):
        """The package RED anchor: any form whose new output differs from the
        oracle (result bytes, error class, error text, seed journal) is red.
        Each signature replays from an identical seed stream so the byte
        comparison isolates resolver semantics, not seed-consumption order."""
        drift = []
        for name, entry in sorted(_cases().items()):
            self._pin_randomness()
            legacy = _sha(legacy_signature(entry))
            self._pin_randomness()
            if legacy != _sha(candidate_signature(entry)):
                drift.append(name)
        self.assertEqual([], drift,
                         "forms not byte-identical to the legacy oracle: %s"
                         % ", ".join(drift))

    def test_traversal_collapses_from_seven_to_one(self):
        """Performance anchor: a worst-case envelope (every namespace plus a
        large loop body) must resolve in ONE tree walk; the legacy pipeline
        needs seven."""
        from driver import reference_resolver
        env = _envelope(
            [{"action": "loop", "count": 200, "steps": [
                {"url": "{{ENV:H}}/{{DATA:seg}}/{{VAR:saved}}",
                 "headers": {"g": "{{global.t}}", "r": "{{RUN.n}}",
                             "s": "{{SESSION:j}}", "a": "{{order.id}}"}}]}],
            env_vars={"H": "h"}, data_vars={"seg": "s"},
            vars_pool={"saved": "v", "n": 1, "global.t": "t",
                       "step7.id": "z"},
            aliases={"order": "step7"}, session={"j": "jj"})
        counts = []
        original_walk = env_resolver._walk

        def counting_walk(node, subst):
            counts.append(1)
            return original_walk(node, subst)

        env_resolver._walk = counting_walk
        try:
            legacy_chain(copy.deepcopy(env))
        finally:
            env_resolver._walk = original_walk
        self.assertGreaterEqual(len(counts), 7,
                                "oracle lost its multi-walk shape; recount first")
        self.assertEqual(
            1, reference_resolver.count_traversals(env),
            "the single-pass resolver must walk the tree exactly once")


# Table produced by `TP_GOLDEN_CAPTURE=1 python -m pytest ...::test_golden_lock...`
# against the legacy implementation (verified run, see package breakpoint).
_GOLDENS = {
    'alias-legal': 'da8c95f7024e2d84',
    'alias-loopvar': '7ab94b2c57e55ec4',
    'alias-missing': '48a37d3bc560c06e',
    'alias-nested': '327c1c554cc06a9c',
    'atcred-legal': '7df912b2369fd539',
    'atcred-loopvar': '2008a7de040bf1b5',
    'atcred-missing': 'ca3580db8c1c4480',
    'atcred-nested': '85776d1ce48d9aea',
    'cred-legal': 'cf9c93fe6053116c',
    'cred-loopvar': '1f02811f441400a5',
    'cred-missing': 'af50310f33b4b178',
    'cred-nested': 'ac3d9dc2aa09f14b',
    'data-legal': 'f29c403d0015442d',
    'data-loopvar': '3e7cefd8d616d480',
    'data-missing': '6760647e03ccfd6d',
    'data-nested': '3f562f2ce73cfc9a',
    'env-legal': '058006c2a162187e',
    'env-loopvar': '21fc96e40aaac4b5',
    'env-missing': '3138180ea49f33bc',
    'env-nested': '03674c28fdf6cb06',
    'gen-legal': 'e1112376c7bbe9bf',
    'gen-loopvar': 'ae5169ca7ac0a8cb',
    'gen-missing': '2d3777af5bbe8701',
    'gen-nested': '40e5d3de6d589e12',
    'global-legal': 'efe4ac50cebdd187',
    'global-loopvar': '06332bc8e0f6a8e8',
    'global-missing': '090022919ca8419c',
    'global-nested': '36f986650939e932',
    'mock-legal': '3183cfd29537fb2d',
    'mock-loopvar': '88947a82f9b4197c',
    'mock-missing': '8e215ce600e6d912',
    'mock-nested': '39cfe6b5380c7555',
    'pack-legal': 'b702a605c4498157',
    'pack-loopvar': 'e5516c7c032b9a64',
    'pack-missing': '8e8dee8ebfaee40f',
    'pack-nested': 'e5516c7c032b9a64',
    'roles-legal': 'bb328f8c750541fb',
    'roles-loopvar': '70bc20aab7681f32',
    'roles-missing': '40ba8807b8c068fb',
    'roles-nested': 'd314e8882e5f840f',
    'run-legal': '328b5f614198164c',
    'run-loopvar': 'f5a6852f947075cf',
    'run-missing': '6ccd4140fa9d2892',
    'run-nested': 'a585817421c9b2fc',
    'session-legal': 'af7a8fa3edff2b32',
    'session-loopvar': 'b262447109481f4e',
    'session-missing': '4104180f806bf14b',
    'session-nested': 'd0f1cab10b924cb2',
    'urltpl-legal': '71b30fcee9cb8953',
    'urltpl-loopvar': '5a671a5f94494722',
    'urltpl-missing': '06246349b2cacbdf',
    'urltpl-nested': 'cae4e3589b97ba86',
    'var-legal': '505ca142333d4048',
    'var-loopvar': '31373fe0ec05257a',
    'var-missing': '564dd5237dbccd57',
    'var-nested': '45e417715ef814c2',
}
