package com.sixbean.testpike.core.executor.api.dto;

/**
 * Aggregate of one assertion-perturb probe planning round: how many replay
 * tasks the planner dispatched (planned) and how many candidate rows were
 * honestly not dispatched — unprobeable shape, closed family, batch ceiling
 * or a dispatch-door refusal (skipped). The quality dashboard face reads
 * these numbers; they never claim a verdict of their own.
 */
public record AssertionPerturbProbePlan(int planned, int skipped) {
}
