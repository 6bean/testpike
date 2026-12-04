package com.sixbean.testpike.aiservice.gen.api.dto;

/**
 * Result body of one adaptive round batch: the terminal reason, the executed
 * round count, how many consecutive rounds added nothing, and the turn
 * sequence that becomes the conversation-case evidence.
 *
 * @param stopReason terminal reason of the loop (ALL_COVERED, FLAT,
 *                   MAX_ROUNDS or BUDGET_EXHAUSTED)
 * @param rounds     executed rounds in order
 * @param flatRounds consecutive rounds without new coverage at stop time
 * @param transcript turn sequence, one proposal/answer pair per round
 */
public record AdaptiveRoundRunResult(String stopReason, int rounds, int flatRounds,
                                     String transcript) {
}
