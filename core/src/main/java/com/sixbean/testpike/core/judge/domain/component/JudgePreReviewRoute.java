package com.sixbean.testpike.core.judge.domain.component;

/**
 * Route decided by the judge pre-review gate for one AI-generated case.
 *
 * <p>The gate never approves and never rejects — every generated case still
 * waits behind the human confirmation door. The route only says which queue
 * the pending case should sit in: cases whose judge signals agree enter the
 * normal review queue, cases with divergence (rule-vs-LLM gap, rubric
 * dimension spread, borderline final score) get marked for priority manual
 * review so a human looks at the uncertain ones first.</p>
 */
public enum JudgePreReviewRoute {

    /** Judge signals agree: the case may stay in the normal review queue. */
    NORMAL_ENQUEUE,

    /** Judge signals diverge: the case is flagged for priority manual review. */
    PRIORITY_MANUAL_REVIEW
}
