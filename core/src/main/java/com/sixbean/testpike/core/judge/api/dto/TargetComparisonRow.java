package com.sixbean.testpike.core.judge.api.dto;

/**
 * One row of the target comparison: the run that currently represents an
 * evaluated target plus the numbers already produced by the scorecard and the
 * cost card of that run. Every value is a read of an existing aggregate — no
 * score is recomputed here.
 *
 * @param targetType  pipeline / external (echoed from the run)
 * @param targetRef   generator configuration id or external system id
 * @param runId       the run chosen as this target's representative
 * @param finishedAt  finish stamp of that run
 * @param avgFinalScore average final score of the run (null when nothing scored)
 * @param passRate    share of samples at or above the pass line
 * @param tokensTotal token spend of the run
 * @param costPerSample cost divide of the run, null when no price is configured
 * @param priceConfigured whether a token price exists for this deployment
 * @param rubricName  rubric identity carried so the screen can explain a mismatch
 * @param rubricVersion rubric version of the run
 * @param evalsetDigest sample-snapshot digest of the run
 */
public record TargetComparisonRow(String targetType, String targetRef, Long runId,
                                  String finishedAt, Integer avgFinalScore, Double passRate,
                                  Long tokensTotal, Double costPerSample,
                                  boolean priceConfigured, String rubricName,
                                  Integer rubricVersion, String evalsetDigest) {
}
