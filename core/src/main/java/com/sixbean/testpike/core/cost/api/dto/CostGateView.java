package com.sixbean.testpike.core.cost.api.dto;

/**
 * Verdict of the single budget judgement for one project, as read by callers
 * that must decide before spending (the adaptive round loop asks once per
 * round). {@code allowed=false} carries the same readable refusal the
 * generation door would throw, so the caller can show it verbatim instead of
 * re-deriving the policy.
 */
public record CostGateView(boolean allowed, String reason, long costCents, long budgetCents) {
}
