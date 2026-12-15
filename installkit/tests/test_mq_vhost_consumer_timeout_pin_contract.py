# -*- coding: utf-8 -*-
"""Installer pins the ack deadline policy on every provisioned vhost.

The broker closes a consumer channel with PRECONDITION_FAILED (reply-code
406) when a delivery stays un-acked past its consumer_timeout — measured
twice on the main install whose vhost "/" falls back to the 1,800,000 ms
factory value while an extraction task legitimately runs longer (log
signature of r2332, closed under the ack-window ticket). The slot recipe
already pins a vhost-scoped policy through scripts/chain_slot.py; the
install delivery face must reach the same end state for the broker it
provisions, including the root vhost, or every fresh install keeps the
406 failure mode by default.

Two-sided contract: a missing policy is set and PROVEN by a read-back
(GET acceptance never rests on the PUT status — a 2xx is not proof); an
already-matching policy replays with zero writes; a set that the read-back
cannot see fails the step with the named policy, vhost and resume path.
The timeout value is never restated here — it is read from the same
consumer_timeout_ms channel the slot recipe uses.
"""
import json
import sys
import urllib.parse
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(REPO / "installkit"))
sys.path.insert(0, str(REPO / "scripts"))

import mq_vhost  # noqa: E402
import chain_slot  # noqa: E402

POLICY = chain_slot.POLICY_NAME


class PolicyTransport:
    """Recording transport with a policy store keyed by vhost name."""

    def __init__(self, vhosts=("/",), policies=None, put_status=204,
                 readback_poison=None):
        self.vhosts = list(vhosts)
        self.policies = {v: list(policies or {}).copy() for v in self.vhosts}
        self.put_status = put_status
        self.readback_poison = readback_poison
        self.calls = []

    def __call__(self, method, path, body=None):
        self.calls.append((method, path, body))
        if method == "GET" and path == "/api/vhosts":
            return 200, json.dumps([{"name": v} for v in self.vhosts])
        if path.startswith("/api/policies"):
            vhost = self._policy_vhost(path)
            if method == "GET":
                if self.readback_poison is not None:
                    return self.readback_poison
                return 200, json.dumps(self.policies.get(vhost, []))
            if method == "PUT":
                name = path.rsplit("/", 1)[-1]
                store = self.policies.setdefault(vhost, [])
                store[:] = [p for p in store if p.get("name") != name]
                store.append(
                    {"name": name, "definition": (body or {}).get("definition", {})})
                return self.put_status, ""
        if method == "PUT" and path.startswith("/api/vhosts/"):
            return 201, ""
        if method == "PUT" and path.startswith("/api/permissions/"):
            return 204, ""
        raise AssertionError("unexpected call %s %s" % (method, path))

    @staticmethod
    def _policy_vhost(path):
        quoted = path[len("/api/policies/"):].split("/", 1)[0]
        return urllib.parse.unquote(quoted) if quoted else "/"

    def policy_put(self):
        return [c for c in self.calls
                if c[0] == "PUT" and c[1].startswith("/api/policies/")]


def test_missing_policy_is_pinned_and_proven_by_readback():
    t = PolicyTransport(vhosts=["/", "/tp-slot9"])
    ok, notes = mq_vhost.ensure_vhost(
        transport=t, vhost="/tp-slot9", user="testpike", password="***",
        tries=1, sleep=0)
    assert ok, notes
    puts = t.policy_put()
    assert puts, "vhost reconcile must pin the ack-deadline policy"
    _, path, body = puts[0]
    assert "/api/policies/%2Ftp-slot9/" in path
    definition = body["definition"]
    assert definition["consumer-timeout"] == chain_slot.consumer_timeout_ms(), \
        "pinned value must come from the shared consumer_timeout_ms channel"
    assert body["apply-to"] == "queues"
    assert body["pattern"] == ".*"
    assert any("ack deadline" in n for n in notes), notes


def test_existing_matching_policy_replays_with_zero_policy_writes():
    want = chain_slot.consumer_timeout_ms()
    t = PolicyTransport(vhosts=["/", "/tp-slot9"],
                        policies=[{"name": POLICY,
                                   "definition": {"consumer-timeout": want}}])
    ok, notes = mq_vhost.ensure_vhost(
        transport=t, vhost="/tp-slot9", user="testpike", password="***",
        tries=1, sleep=0)
    assert ok, notes
    assert not t.policy_put(), "already-pinned vhost must not receive a second PUT"
    assert any("already pinned" in n for n in notes), notes


def test_stale_policy_value_is_overwritten():
    t = PolicyTransport(vhosts=["/", "/tp-slot9"],
                        policies=[{"name": POLICY,
                                   "definition": {"consumer-timeout": 30}}])
    ok, notes = mq_vhost.ensure_vhost(
        transport=t, vhost="/tp-slot9", user="testpike", password="***",
        tries=1, sleep=0)
    assert ok, notes
    puts = t.policy_put()
    assert puts, "a stale (shorter) ack deadline must be raised to the shipped value"
    assert puts[0][2]["definition"]["consumer-timeout"] == chain_slot.consumer_timeout_ms()


def test_accepted_put_without_visible_readback_fails_the_step():
    t = PolicyTransport(vhosts=["/", "/tp-slot9"])
    real_call = t.__call__

    def blind_put(method, path, body=None):
        # PUT is accepted but the policy never appears in the read-back list.
        if method == "PUT" and path.startswith("/api/policies/"):
            t.calls.append((method, path, body))
            return 204, ""
        return real_call(method, path, body)

    ok, notes = mq_vhost.ensure_vhost(
        transport=blind_put, vhost="/tp-slot9", user="testpike", password="***",
        tries=1, sleep=0)
    assert not ok, "a 2xx PUT status alone must never be claimed as the pin"
    joined = " ".join(notes)
    assert POLICY in joined
    assert "re-run this command to resume from the failed step" in joined


def test_root_vhost_install_pins_the_ack_deadline():
    t = PolicyTransport(vhosts=["/"])
    ok, notes = mq_vhost.ensure_vhost(
        transport=t, vhost="/", user="testpike", password="***",
        tries=1, sleep=0)
    assert ok, notes
    puts = t.policy_put()
    assert puts, "the delivered install's own vhost \"/\" carries the same pin"
    assert puts[0][1].startswith("/api/policies/%2F/")
