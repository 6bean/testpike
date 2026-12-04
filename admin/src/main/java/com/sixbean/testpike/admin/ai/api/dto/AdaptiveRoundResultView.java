package com.sixbean.testpike.admin.ai.api.dto;

/**
 * Result body of one adaptive round batch, mirroring the core bridge result
 * ({@code AdaptiveRoundBatchResult}) field by field.
 *
 * @param stopReason terminal reason of the loop (ALL_COVERED, FLAT,
 *                   MAX_ROUNDS or BUDGET_EXHAUSTED)
 * @param rounds     executed rounds in order
 * @param flatRounds consecutive rounds without new coverage at stop time
 * @param transcript turn sequence, one proposal/answer pair per round
 * @param taskId     anchor row of this run — the page opens the shared tail
 *                   drawer on it, so the run replays like a single generation
 */
public record AdaptiveRoundResultView(String stopReason, int rounds, int flatRounds,
                                      String transcript, long taskId) {
}
