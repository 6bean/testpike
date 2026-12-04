package com.sixbean.testpike.core.mock.api.dto;

/**
 * One row of a bulk confirm that the save chain refused, named individually so
 * a 200-row enrichment confirmation never degrades into "all or nothing".
 * <p>Position-based ({@code index}) because the caller ticks rows of a paged,
 * keyword-filtered list: the index is the position in the submitted selection,
 * which is exactly what the drawer can re-tick for a retry. The reason is the
 * save chain's own plain wording, passed through untouched (never re-worded
 * here) so the operator reads the real cause instead of a generic refusal.
 *
 * @param index 0-based position in the submitted selection
 * @param name  rule name the caller submitted (the on-screen label of the row)
 * @param reason save-chain refusal wording (blank when the failure carried none)
 */
public record MockAiJobConfirmFailure(
        int index,
        String name,
        String reason) {
}
