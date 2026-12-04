package com.sixbean.testpike.core.judge.domain.component;

/**
 * Hot-updatable bands driving the pre-review divergence detection.
 *
 * @param passThreshold    the shared pass line reused from the calibration
 *                         key {@code judge.calibration.pass-threshold}
 *                         (single source, no second threshold ledger)
 * @param consensusBand    maximum tolerated disagreement, in score points,
 *                         between the rule score and the mean rubric score,
 *                         and across rubric dimensions
 * @param boundaryMargin   a final score within this distance of the pass
 *                         line flips between pass and fail under small
 *                         noise, so it is treated as a divergent case
 */
public record JudgePreReviewParams(int passThreshold, int consensusBand, int boundaryMargin) {
}
