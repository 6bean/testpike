package com.sixbean.testpike.core.judge.domain.component;

import java.util.List;

/**
 * Verdict of the pre-review gate: the route plus the machine-readable list
 * of divergence reasons that produced it (empty when the route is
 * {@link JudgePreReviewRoute#NORMAL_ENQUEUE}).
 *
 * <p>The reason codes are stable identifiers consumed by the review queue
 * badge and the quality ledger; the human-readable wording is rendered on
 * the front end per code, never by parsing Chinese out of this component.</p>
 */
public record JudgePreReviewOutcome(JudgePreReviewRoute route, List<String> divergenceReasons) {

    public boolean priorityReview() {
        return route == JudgePreReviewRoute.PRIORITY_MANUAL_REVIEW;
    }
}
