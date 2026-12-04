package com.sixbean.testpike.aiservice.judge.domain.component.variant;

/**
 * Result of applying one deterministic variant strategy to a sample pair.
 * Carries both rewritten fields so numeric-boundary consistency between
 * question and expected answer is preserved in a single atomic value.
 */
public record VariantOutcome(String strategyCode, String input, String expected) {
}
