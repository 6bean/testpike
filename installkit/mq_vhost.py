# -*- coding: utf-8 -*-
"""MQ vhost reconciler — installer delivery face, single source (R40).

A fresh RabbitMQ only knows vhost "/". Installs that point the app tier at a
custom MQ_VHOST (chain slots, remapped installs — .env is the single source
for user-changeable values) otherwise die in a boot loop: AMQP "vhost not
found" closes the socket, the actuator amqp indicator stays DOWN and the
compose app tier never turns ready (proven live in the alpine matrix cell
window r45, 2026-11-22). The installer therefore reconciles the vhost right
after middleware boot, before any startup guide or seeding is claimed green.

Owner-scoped (R47): touches only the vhost named by MQ_VHOST, never deletes.
Idempotent (R28 kin): a PUT on an existing vhost is skipped entirely; the
permissions PUT is a no-op replay when already granted. Credentials are read
via demo_seed.env_val (env first, then project .env) and never echoed.

Reconciling the vhost also pins its ack deadline: the broker closes any
consumer channel whose delivery stays un-acked past the vhost policy
consumer-timeout (reply-code 406), and a fresh broker ships 1,800,000 ms
while an extraction or chat run legitimately exceeds it. The pin name and
value come from the same scripts/chain_slot.py channel the slot recipe
uses — a 2xx PUT alone never proves it, only the read-back does.

the internal slot vhost recipe (dev window recipe) consumes this module;
no second implementation of this logic may appear (R40).
"""
import base64
import json
import os
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

DEFAULT_VHOST = "/"
DEFAULT_MGMT_PORT = "15672"
WAIT_TRIES_ENV_KEY = "MQ_VHOST_WAIT_TRIES"
WAIT_TRIES_DEFAULT = 30
SLEEP_SECONDS_ENV_KEY = "MQ_VHOST_WAIT_SECONDS"
SLEEP_SECONDS_DEFAULT = 2


def _chain_slot_channel():
    """Import the repository's single-source ack-deadline channel.

    The policy name and the factory timeout live exactly once, in
    scripts/chain_slot.py (the slot recipe consumes them there); the
    installer only adapts its management-API transport to the same values
    — no second literal here (reuse-first rule)."""
    scripts_dir = str(Path(__file__).resolve().parents[1] / "scripts")
    if scripts_dir not in sys.path:
        sys.path.insert(0, scripts_dir)
    import chain_slot
    return chain_slot


def _env_val(key, default):
    pass
    try:
        import demo_seed
        value = demo_seed.env_val(key, default=default)
    except ImportError:
        value = os.environ.get(key) or default
    return (value or default).strip()


def resolve_vhost():
    return _env_val("MQ_VHOST", DEFAULT_VHOST) or DEFAULT_VHOST


def management_base():
    port = _env_val("MQ_MGMT_HOST_PORT", DEFAULT_MGMT_PORT) or DEFAULT_MGMT_PORT
    return "http://localhost:%s" % port


def urlopen_transport(base, user, password):
    pass
    auth = base64.b64encode(("%s:%s" % (user, password)).encode()).decode()

    def call(method, path, body=None):
        req = urllib.request.Request(base + path, method=method)
        req.add_header("Authorization", "Basic " + auth)
        data = None
        if body is not None:
            req.add_header("Content-Type", "application/json")
            data = json.dumps(body).encode()
        try:
            with urllib.request.urlopen(req, data, timeout=5) as resp:
                return resp.status, resp.read().decode()
        except urllib.error.HTTPError as exc:
            return exc.code, exc.read().decode()
    return call


def ensure_vhost(transport=None, vhost=None, user=None, password=None,
                 tries=None, sleep=None, mgmt_url=None):
    pass
    vhost = vhost if vhost is not None else resolve_vhost()
    user = user if user is not None else _env_val("RABBITMQ_USERNAME", "testpike")
    password = password if password is not None else _env_val("RABBITMQ_PASSWORD", None)
    mgmt_url = mgmt_url or management_base()
    if tries is None:
        tries = int(os.environ.get(WAIT_TRIES_ENV_KEY, WAIT_TRIES_DEFAULT))
    if sleep is None:
        sleep = float(os.environ.get(SLEEP_SECONDS_ENV_KEY, SLEEP_SECONDS_DEFAULT))
    if transport is None:
        if not password:
            return False, ["MQ password is not configured — set RABBITMQ_PASSWORD "
                           "in the project .env (or export RABBITMQ_PASSWORD "
                           "first), then re-run this command to resume from the "
                           "failed step"]
        transport = urlopen_transport(mgmt_url, user, password)
    quoted = urllib.parse.quote(vhost, safe="")
    listed = None
    last_status = None
    last_error = ""
    for attempt in range(max(1, tries)):
        try:
            status, text = transport("GET", "/api/vhosts")
            if status == 200:
                listed = [v.get("name") for v in json.loads(text)]
                break
            last_status = status
        except Exception as exc:
            last_error = str(exc) or type(exc).__name__
        if attempt + 1 < tries and sleep:
            time.sleep(sleep)
    if listed is None:
        if last_status in (401, 403):
            # A reachable broker that refuses the credentials is a different
            # fault than an absent console; pointing at ports here would be a
            # dead end, so the note names the keys and the one-shot
            # initialization rule instead.
            return False, ["RabbitMQ refused the management credentials for user "
                           "\"%s\" (HTTP %s) at %s: the broker takes its account "
                           "pair once, when its data volume is first created "
                           "(factory default: testpike / testpike_dev). Fix: set "
                           "RABBITMQ_USERNAME and RABBITMQ_PASSWORD in the "
                           "project .env to the pair the broker actually holds, "
                           "or (fresh install, nothing to keep) run docker "
                           "compose down -v and re-run this command to resume "
                           "from the failed step"
                           % (user, last_status, mgmt_url)]
        detail = "" if last_status is None else " (last HTTP status %s)" % last_status
        if last_status is None and last_error:
            detail = " (last error: %s)" % last_error
        return False, ["RabbitMQ management API is unreachable at %s%s: the target "
                       "vhost \"%s\" cannot be reconciled. Fix: confirm the "
                       "middleware is running and the management port is not "
                       "taken by another service, then re-run this command to "
                       "resume from the failed step"
                       % (mgmt_url, detail, vhost)]
    notes = []
    created = False
    if vhost not in listed:
        status, _ = transport("PUT", "/api/vhosts/%s" % quoted, body={})
        if status not in (200, 201, 204):
            return False, ["Failed to create MQ vhost \"%s\" (management API "
                           "returned %s) — fix: open %s, add a vhost with the "
                           "same name manually and grant user \"%s\" the "
                           "configure/write/read permissions, or repair the "
                           "port mapping, then re-run this command to resume "
                           "from the failed step"
                           % (vhost, status, mgmt_url, user)]
        created = True
        notes.append("MQ vhost \"%s\" created" % vhost)
    else:
        notes.append("MQ vhost \"%s\" already present (creation skipped, "
                     "idempotent)" % vhost)
    status, _ = transport("PUT", "/api/permissions/%s/%s"
                          % (quoted, urllib.parse.quote(user, safe="")),
                          body={"configure": ".*", "write": ".*", "read": ".*"})
    if status not in (200, 201, 204):
        return False, ["Failed to grant user \"%s\" access to vhost \"%s\" "
                       "(management API returned %s) — fix: open the "
                       "Permissions page of the %s console, grant "
                       "configure/write/read manually, then re-run this "
                       "command to resume from the failed step"
                       % (user, vhost, status, mgmt_url)]
    notes.append("User \"%s\" configure/write/read permissions on vhost "
                 "\"%s\" confirmed" % (user, vhost))
    pinned, pin_note = _pin_consumer_timeout(transport, vhost)
    notes.append(pin_note)
    if not pinned:
        return False, notes
    return True, notes


def _pin_consumer_timeout(transport, vhost):
    """Set the ack-deadline policy on this vhost, proven by read-back.

    Returns (ok, note). The value and policy name are read from the shared
    channel (no local default). An already-matching policy replays with
    zero writes; a PUT the read-back cannot see fails the step instead of
    being claimed from the status code."""
    channel = _chain_slot_channel()
    policy = channel.POLICY_NAME
    want = channel.consumer_timeout_ms()
    base = "/api/policies/%s" % urllib.parse.quote(vhost, safe="")
    resume = ("then re-run this command to resume from the failed step")
    status, text = transport("GET", base)
    if status == 200:
        current = _policy_timeout(text, policy)
        if current == want:
            return True, ('MQ vhost "%s" ack deadline already pinned at %dms '
                          "(policy %s, idempotent replay)" % (vhost, want, policy))
    elif status != 404:
        return False, ('RabbitMQ management API returned %s while reading the '
                       'policies of vhost "%s" — the ack deadline could not be '
                       'verified. Fix: open the Policies page for vhost "%s" '
                       'in the management console and confirm a policy named '
                       '"%s" applying to queues with definition '
                       '{"consumer-timeout": %d}, %s'
                       % (status, vhost, vhost, policy, want, resume))
    transport("PUT", "%s/%s" % (base, urllib.parse.quote(policy, safe="")),
              body={"pattern": ".*", "priority": 0, "apply-to": "queues",
                    "definition": {"consumer-timeout": want}})
    read_status, read_text = transport("GET", base)
    if read_status == 200 and _policy_timeout(read_text, policy) == want:
        return True, ('MQ vhost "%s" ack deadline pinned at %dms (policy %s, '
                      "proven by read-back)" % (vhost, want, policy))
    return False, ('Policy "%s" on vhost "%s" is not visible with value %d in '
                   "the read-back after the management API accepted it — the "
                   "ack deadline is not proven set. Fix: open the Policies "
                   'page for vhost "%s", add policy "%s" applying to queues '
                   'with definition {"consumer-timeout": %d}, %s'
                   % (policy, vhost, want, vhost, policy, want, resume))


def _policy_timeout(text, policy):
    """consumer-timeout carried by one policy name, None when absent."""
    try:
        items = json.loads(text)
    except ValueError:
        return None
    for item in items if isinstance(items, list) else []:
        if item.get("name") == policy:
            return (item.get("definition") or {}).get("consumer-timeout")
    return None
