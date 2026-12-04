"""Response-perturbation assembly (assertion-validity mutation channel).

Contract under test (one shared assembler, no scattered writers):
- Families: field_null / boundary_flip / precision_trunc / status_tamper /
  array_clear. The assembler rewrites the served response BEFORE assertion
  judging so a replay of the same case can tell whether each assertion
  actually pins the data (a perturbed response that still passes marks the
  assertion invalid on the server-side ledger, consumed by later slices).
- Hot-updatable environment knobs read at call time (never import time):
  EXECUTOR_PERTURB_ENABLED (default on), EXECUTOR_PERTURB_FAMILIES
  (comma allow-list, empty = all), EXECUTOR_PERTURB_MAX_PER_RUN (default 8).
- Honest no-ops: unknown path, non-JSON body for body families, type
  mismatch and disabled families each produce a note with a reason and
  leave the payload byte-identical. Nothing is silently skipped.
- Zero drift without a perturb key: run_api_task behaves exactly as before.

Verification plane: real local socket server + real run_api_task call
(the request chain is never mocked); the assembler unit face is pure.
"""
from __future__ import annotations

import json
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import api_runner
from driver.api_perturb import FAMILIES, apply_perturbations
from driver.webdriver import RunOutcome

_SAMPLE = {
    "name": "widget",
    "price": 12.34,
    "count": 7,
    "active": True,
    "tags": ["red", "blue"],
    "nested": {"memo": None, "score": 99},
}

_server: ThreadingHTTPServer | None = None
_base: str = ""


class _Handler(BaseHTTPRequestHandler):
    """Serves the sample payload so perturbation flips are observable."""

    protocol_version = "HTTP/1.1"

    def do_GET(self):  # noqa: N802 (BaseHTTPRequestHandler API)
        payload = json.dumps(_SAMPLE).encode("utf-8")
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(payload)))
        self.end_headers()
        self.wfile.write(payload)

    def log_message(self, *args):
        pass


def setup_module(_mod=None):
    global _server, _base
    _server = ThreadingHTTPServer(("127.0.0.1", 0), _Handler)
    threading.Thread(target=_server.serve_forever, daemon=True).start()
    _base = f"http://127.0.0.1:{_server.server_address[1]}"


def teardown_module(_mod=None):
    if _server is not None:
        _server.shutdown()
        _server.server_close()


def _reset_env(monkeypatch):
    for key in ("EXECUTOR_PERTURB_ENABLED", "EXECUTOR_PERTURB_FAMILIES",
                "EXECUTOR_PERTURB_MAX_PER_RUN"):
        monkeypatch.delenv(key, raising=False)


# ---------------------------------------------------------------- assembler

def test_field_null_blanks_target_value(monkeypatch):
    _reset_env(monkeypatch)
    status, body, notes = apply_perturbations(
        200, json.dumps(_SAMPLE), {"family": "field_null", "path": "$.name"})
    assert status == 200
    assert json.loads(body)["name"] is None
    assert notes == [{"family": "field_null", "path": "$.name", "applied": True,
                      "before": "widget", "after": None}]


def test_target_join_key_echoes_on_applied_and_noop_notes(monkeypatch):
    _reset_env(monkeypatch)
    _s, _b, notes = apply_perturbations(
        200, json.dumps(_SAMPLE),
        [{"family": "field_null", "path": "$.name", "target": 3},
         {"family": "array_clear", "path": "$.name", "target": 9}])
    assert notes[0]["applied"] is True
    assert notes[0]["target"] == 3
    assert notes[1]["applied"] is False
    assert notes[1]["target"] == 9  # no-op rows keep the join key too
    # Specs without a target never grow the key (zero drift precedent).
    _s, _b, plain = apply_perturbations(
        200, json.dumps(_SAMPLE), {"family": "field_null", "path": "$.name"})
    assert "target" not in plain[0]


def test_boundary_flip_negates_number_and_inverts_bool(monkeypatch):
    _reset_env(monkeypatch)
    _s, body, notes = apply_perturbations(
        200, json.dumps(_SAMPLE),
        [{"family": "boundary_flip", "path": "$.price"},
         {"family": "boundary_flip", "path": "$.active"}])
    payload = json.loads(body)
    assert payload["price"] == -12.34
    assert payload["active"] is False
    assert all(n["applied"] for n in notes)


def test_precision_trunc_cuts_fraction_only(monkeypatch):
    _reset_env(monkeypatch)
    _s, body, notes = apply_perturbations(
        200, json.dumps(_SAMPLE), {"family": "precision_trunc", "path": "$.price"})
    assert json.loads(body)["price"] == 12
    assert notes[0]["applied"] is True
    # an integer target has no precision to cut: honest no-op, payload kept
    _s2, body2, notes2 = apply_perturbations(
        200, json.dumps(_SAMPLE), {"family": "precision_trunc", "path": "$.count"})
    assert json.loads(body2)["count"] == 7
    assert notes2[0]["applied"] is False and notes2[0]["reason"] == "no-fraction"


def test_status_tamper_flips_both_directions(monkeypatch):
    _reset_env(monkeypatch)
    new_status, _b, notes = apply_perturbations(200, json.dumps(_SAMPLE),
                                                {"family": "status_tamper"})
    assert new_status == 503 and notes[0]["applied"] is True
    new_status2, _b2, _n2 = apply_perturbations(500, json.dumps(_SAMPLE),
                                                {"family": "status_tamper"})
    assert new_status2 == 200
    # status_tamper works even when the body is not JSON
    new_status3, raw3, _n3 = apply_perturbations(201, "plain text",
                                                 {"family": "status_tamper"})
    assert new_status3 == 503 and raw3 == "plain text"


def test_array_clear_empties_first_list_auto_target(monkeypatch):
    _reset_env(monkeypatch)
    _s, body, notes = apply_perturbations(
        200, json.dumps(_SAMPLE), {"family": "array_clear"})
    assert json.loads(body)["tags"] == []
    assert notes[0]["path"] == "$.tags"


def test_auto_target_picks_first_scalar_in_document_order(monkeypatch):
    _reset_env(monkeypatch)
    _s, body, notes = apply_perturbations(
        200, json.dumps(_SAMPLE), {"family": "field_null"})
    # "name" precedes price/count/active in the served document
    assert notes[0]["path"] == "$.name"
    assert json.loads(body)["name"] is None


def test_unknown_path_and_non_json_body_report_reasons(monkeypatch):
    _reset_env(monkeypatch)
    _s, body, notes = apply_perturbations(
        200, json.dumps(_SAMPLE), {"family": "field_null", "path": "$.missing[3].x"})
    assert body == json.dumps(_SAMPLE)
    assert notes[0]["applied"] is False and notes[0]["reason"] == "path-not-found"
    _s2, raw2, notes2 = apply_perturbations(200, "not-json", {"family": "array_clear"})
    assert raw2 == "not-json"
    assert notes2[0]["applied"] is False and notes2[0]["reason"] == "body-not-json"


def test_kill_switch_and_family_allowlist_gate(monkeypatch):
    monkeypatch.setenv("EXECUTOR_PERTURB_ENABLED", "0")
    _s, body, notes = apply_perturbations(
        200, json.dumps(_SAMPLE), {"family": "field_null", "path": "$.name"})
    assert body == json.dumps(_SAMPLE)
    assert notes[0]["applied"] is False and notes[0]["reason"] == "disabled"
    monkeypatch.delenv("EXECUTOR_PERTURB_ENABLED")
    monkeypatch.setenv("EXECUTOR_PERTURB_FAMILIES", "status_tamper")
    _s2, body2, notes2 = apply_perturbations(
        200, json.dumps(_SAMPLE), {"family": "field_null", "path": "$.name"})
    assert body2 == json.dumps(_SAMPLE)
    assert notes2[0]["reason"] == "family-off"


def test_per_run_cap_bounds_applied_rows(monkeypatch):
    monkeypatch.setenv("EXECUTOR_PERTURB_MAX_PER_RUN", "1")
    _s, _b, notes = apply_perturbations(
        200, json.dumps(_SAMPLE),
        [{"family": "field_null", "path": "$.name"},
         {"family": "field_null", "path": "$.nested.score"}])
    assert sum(1 for n in notes if n["applied"]) == 1
    assert notes[1]["reason"] == "over-cap"


def test_families_constant_matches_contract():
    assert FAMILIES == ("field_null", "boundary_flip", "precision_trunc",
                        "status_tamper", "array_clear")


# ------------------------------------------------------- api_runner wiring

def _envelope(assertions, perturb=None) -> str:
    env = {"kind": "api-test-run", "runId": 7901, "method": "GET",
           "urlPath": "/sample", "headers": {},
           "envBaseUrl": _base,
           "execPolicy": {"allowHosts": "127.0.0.1", "denyHosts": ""},
           "assertions": assertions, "timeoutMs": 10000}
    if perturb is not None:
        env["perturb"] = perturb
    return json.dumps(env, ensure_ascii=False)


def test_unperturbed_run_passes_and_carries_no_notes(monkeypatch):
    _reset_env(monkeypatch)
    outcome = api_runner.run_api_task(_envelope(
        [{"type": "status", "expect": 200},
         {"type": "body", "path": "$.name", "op": "exact", "expect": "widget"}]))
    assert outcome.result == "pass"
    assert not outcome.perturb_notes


def test_env_base_falls_back_to_task_level_claim_url(monkeypatch):
    # Probe replays cloned from stored scripts carry no envelope-local
    # envBaseUrl; the claim payload env base must be used so the request
    # still reaches the resolved environment instead of dying on the path.
    _reset_env(monkeypatch)
    envelope = json.loads(_envelope([{"type": "status", "expect": 200}]))
    envelope.pop("envBaseUrl")
    outcome = api_runner.run_api_task(json.dumps(envelope, ensure_ascii=False),
                                      task_env_base_url=_base)
    assert outcome.result == "pass"


def test_perturbed_body_flips_pinned_assertion_red(monkeypatch):
    _reset_env(monkeypatch)
    assertions = [{"type": "status", "expect": 200},
                  {"type": "body", "path": "$.name", "op": "exact", "expect": "widget"}]
    outcome = api_runner.run_api_task(_envelope(assertions, perturb=[
        {"family": "field_null", "path": "$.name"}]))
    assert outcome.result == "fail"
    assert any(n["family"] == "field_null" and n["applied"]
               for n in outcome.perturb_notes)


def test_perturbed_status_flips_status_assertion_red(monkeypatch):
    _reset_env(monkeypatch)
    outcome = api_runner.run_api_task(_envelope(
        [{"type": "status", "expect": 200}],
        perturb={"family": "status_tamper"}))
    assert outcome.result == "fail"
    assert outcome.perturb_notes[0]["family"] == "status_tamper"


def test_disabled_switch_wiring_noop_keeps_run_green(monkeypatch):
    monkeypatch.setenv("EXECUTOR_PERTURB_ENABLED", "0")
    outcome = api_runner.run_api_task(_envelope(
        [{"type": "body", "path": "$.name", "op": "exact", "expect": "widget"}],
        perturb={"family": "field_null", "path": "$.name"}))
    assert outcome.result == "pass"
    assert outcome.perturb_notes[0]["reason"] == "disabled"


# ------------------------------------------------------------- result face

def test_result_payload_trails_perturb_notes_only_when_present():
    with_notes = RunOutcome(result="fail", perturb_notes=[
        {"family": "field_null", "path": "$.name", "applied": True}]).to_dict()
    assert with_notes["perturb_notes"][0]["family"] == "field_null"
    # worker subprocess round-trip must keep the rows alive
    assert RunOutcome.from_dict(with_notes).perturb_notes == \
        with_notes["perturb_notes"]
    without = RunOutcome(result="pass").to_dict()
    assert "perturb_notes" not in without
