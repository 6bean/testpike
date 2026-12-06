"""Production call-site collapse of the nine-stage resolution pipeline.

The golden spectrum (test_single_pass_reference_equivalence) pins the resolver
against the legacy pipeline as pure functions. This file pins the production
call site inside run_api_task:

* every dispatched envelope resolves in exactly ONE indexed pass
  (the collapse claim 7 -> 1 measured on the real executor entry, not by hand);
* the credential gates keep their production wording and their stage
  positions (pool gate before VAR, auth gate after the alias stage);
* the production inputs that the golden envelope shape carries inline
  (step_aliases, session_artifacts, computed envBaseUrl) keep flowing through
  their parameter routes;
* the resolved VarStore and the skip/seed handoff survive downstream
  (manual_skip outcome still reports the post-pool state).

No server is needed: every probe targets a closed localhost port, so the full
resolution pipeline runs before the transport branch fails the hop.
"""
import json

import pytest

import api_runner
from driver import reference_resolver


_LEGACY_STAGE_FNS = (
    "resolve_placeholders", "resolve_data", "resolve_vars",
    "resolve_global", "resolve_alias", "resolve_gen", "resolve_session",
)

# Closed port: the resolution pipeline fully runs, then the connect error
# branch names the composed URL (which carries every resolved reference).
_UNREACHABLE = "http://127.0.0.1:9"


def _wrap_legacy_stages(monkeypatch) -> dict:
    """Count legacy stage walks still bound on api_runner."""
    counter = {"legacy_stage_calls": 0}

    def wrap(name):
        original = getattr(api_runner, name)

        def inner(*args, **kwargs):
            counter["legacy_stage_calls"] += 1
            return original(*args, **kwargs)

        return inner

    for name in _LEGACY_STAGE_FNS:
        if hasattr(api_runner, name):
            monkeypatch.setattr(api_runner, name, wrap(name))
    return counter


def _full_pipeline_envelope() -> dict:
    return {
        "kind": "api-test-run",
        "assertions": [],
        "method": "GET",
        "urlPath": ("/probe?e={{ENV:base}}&d={{DATA:d1}}&v={{VAR:v1}}"
                    "&g={{global.g1}}&a={{aliasOne.k1}}&s={{SESSION:s1}}"),
        "envBaseUrl": _UNREACHABLE,
        "envVars": {"base": "svc"},
        "dataVars": {"d1": "7"},
        "vars": {"v1": "{{DATA:d1}}x", "g1": "gv", "ak": "aliasval"},
        "execPolicy": {"allowHosts": "127.0.0.1", "denyHosts": ""},
    }


def test_resolution_pipeline_collapsed_to_single_pass(monkeypatch):
    """The nine-call site must be gone: zero legacy walks, exactly one pass."""
    counter = _wrap_legacy_stages(monkeypatch)
    before = reference_resolver._tree_walks
    api_runner.run_api_task(json.dumps(_full_pipeline_envelope()),
                            session_artifacts={"s1": "tk1"},
                            step_aliases={"aliasOne": "ak"})
    passes = reference_resolver._tree_walks - before
    assert counter["legacy_stage_calls"] == 0, (
        "run_api_task still drives the legacy per-stage walks instead of the "
        "single-pass resolver")
    assert passes == 1, (
        f"expected exactly one indexed pass per dispatched envelope, got {passes}")


def test_production_inputs_flow_through_parameter_routes():
    """ENV/DATA/VAR/global resolve inline; aliases/session come by parameter."""
    outcome = api_runner.run_api_task(
        json.dumps(_full_pipeline_envelope()),
        session_artifacts={"s1": "tk1"},
        step_aliases={"aliasOne": "ak"})
    assert outcome.result == "fail" and outcome.error_type == 3
    # The connect wording embeds the composed URL: every stage's result must
    # appear substituted, and no literal reference may survive.
    detail = outcome.error_detail or ""
    assert "e=svc&d=7&v=7x&g=gv&a=aliasval&s=tk1" in detail, detail
    assert "{{" not in detail, detail


def test_pool_credential_gate_keeps_production_wording():
    """A @cred literal inside the dispatched pool fails closed at the pool gate."""
    envelope = _full_pipeline_envelope()
    envelope["vars"]["bad"] = "@cred/vaultKey7"
    envelope["urlPath"] = "/probe"
    outcome = api_runner.run_api_task(json.dumps(envelope))
    assert outcome.result == "fail" and outcome.error_type == 3
    assert "变量池存在未解析的凭据引用" in outcome.error_detail, outcome.error_detail  # no-cjk-keep: pin legacy user-facing gate wording (R79 cleanup batch owns migration)
    assert "vaultKey7" in outcome.error_detail, outcome.error_detail


def test_env_created_cred_literal_hits_auth_gate_after_alias_stage():
    """A credential literal materialized into auth by an earlier stage must
    trip the auth gate (the scan runs after ENV/DATA/VAR/global/alias, before
    gen — the historical stage boundary the collapse has to preserve)."""
    envelope = {
        "kind": "api-test-run",
        "assertions": [],
        "method": "GET",
        "urlPath": "/probe",
        "envBaseUrl": _UNREACHABLE,
        "envVars": {"leak": "@cred/zz9"},
        "auth": {"headers": {"X-Tok": "{{ENV:leak}}"}},
    }
    outcome = api_runner.run_api_task(json.dumps(envelope))
    assert outcome.result == "fail" and outcome.error_type == 3
    assert "认证配置存在未解析的凭据引用" in outcome.error_detail, outcome.error_detail  # no-cjk-keep: pin legacy user-facing gate wording (R79 cleanup batch owns migration)
    assert "zz9" in outcome.error_detail, outcome.error_detail


def test_pool_values_are_literal_carriers_not_rescanned():
    """Pool/data-pool values are data, not templates. A reference-shaped
    literal inside a pool value passes the later stages untouched (legacy pop
    semantics: the pool is consumed into the VarStore, never re-walked by
    VAR/global/alias/gen/session, and dataVars values are not self-resolved).
    User pools legitimately hold '{{VAR:...}}'-shaped text."""
    envelope = {
        "kind": "api-test-run", "assertions": [], "method": "GET",
        "urlPath": "/probe",
        "envBaseUrl": _UNREACHABLE,
        "dataVars": {"d1": "{{DATA:inner}}"},
        "vars": {"note": "{{VAR:absent}} keep {{DATA:d1}}"},
        "execPolicy": {"allowHosts": "127.0.0.1", "denyHosts": ""},
    }
    outcome = api_runner.run_api_task(json.dumps(envelope))
    assert outcome.result == "fail", outcome.result
    detail = outcome.error_detail or ""
    assert "absent" not in detail and "inner" not in detail, (
        f"pool/data literals must not be re-scanned as references: {detail}")


def test_manual_skip_handoff_carries_resolved_pool():
    """The precondition skip (zero request sent) must still report the
    post-pipeline VarStore state — the collapse keeps the store handoff."""
    envelope = _full_pipeline_envelope()
    envelope["precondition"] = {"field": "status", "op": "eq", "expect": 200}
    outcome = api_runner.run_api_task(
        json.dumps(envelope),
        session_artifacts={"s1": "tk1"},
        step_aliases={"aliasOne": "ak"})
    assert outcome.result == "manual_skip", (
        f"undecidable precondition must skip honestly, got {outcome.result}: "
        f"{outcome.error_detail}")
    assert outcome.extracted_vars.get("v1") == "7x", outcome.extracted_vars
    assert "前置条件" in (outcome.error_detail or "")  # no-cjk-keep: pin legacy user-facing skip wording (R79 cleanup batch owns migration)
