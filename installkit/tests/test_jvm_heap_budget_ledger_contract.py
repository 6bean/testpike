"""Contract: the install-side JVM heap ledger resolves through the launcher.

The ledger must never keep a second copy of the caps (R40): it shells into
tools/ops/service_launcher.sh tp_jvm_budget_ledger and formats the result.
An unavailable probe reports ok=False honestly instead of assuming numbers
(P18 - a detector folding its own failure into a clean answer is the worst
failure mode).
"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

import resource_tiers  # noqa: E402

# installkit/tests/<file> -> two levels up is installkit/, three is the repo.
REPO_ROOT = os.path.dirname(os.path.dirname(
    os.path.dirname(os.path.abspath(__file__))))


def _clean_env(extra=None):
    env = {k: v for k, v in os.environ.items()
           if not k.startswith(("TP_JAVA", "TP_JVM_XMX"))}
    env.update(extra or {})
    return env


def test_ledger_absent_keys_report_per_module_defaults():
    ledger = resource_tiers.jvm_heap_ledger(env=_clean_env(), repo_root=REPO_ROOT)
    assert ledger["ok"] is True, ledger
    assert ledger["rows"] == {"admin": 512, "api": 384, "core": 1024,
                              "ai-service": 1024, "mock-server": 384}, ledger
    assert ledger["total_mb"] == sum(ledger["rows"].values())
    assert ledger["refused"] == []


def test_ledger_shared_budget_key_flows_to_every_service():
    ledger = resource_tiers.jvm_heap_ledger(
        env=_clean_env({"TP_JVM_XMX_MB": "1024"}), repo_root=REPO_ROOT)
    assert ledger["ok"] and ledger["total_mb"] == 1024 * 5, ledger


def test_ledger_reports_refusal_instead_of_folding_it_to_zero():
    ledger = resource_tiers.jvm_heap_ledger(
        env=_clean_env({"TP_JVM_XMX_MB": "128"}), repo_root=REPO_ROOT)
    assert ledger["ok"] is True or ledger["rows"] == {}, ledger
    assert set(ledger["refused"]) == {"admin", "api", "core", "ai-service",
                                      "mock-server"}, ledger
    assert ledger["total_mb"] == 0, ledger


def test_tier_text_contains_the_budget_line():
    text = resource_tiers.render_tiers_text()
    assert "JVM heap budget" in text, text
