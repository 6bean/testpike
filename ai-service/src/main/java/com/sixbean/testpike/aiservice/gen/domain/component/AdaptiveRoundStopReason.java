package com.sixbean.testpike.aiservice.gen.domain.component;

/**
 * Why the adaptive round loop ended. Every terminal reason is explicit: a run
 * never stops silently and the caller can name the cause on screen.
 */
public enum AdaptiveRoundStopReason {

    /** The configured round cap was reached. */
    MAX_ROUNDS,

    /** Every acceptance criterion is covered; further rounds add nothing. */
    ALL_COVERED,

    /** The last round added no new coverage and the flat stop is on. */
    FLAT,

    /** The budget gate refused the next round; the batch stopped before calling. */
    BUDGET_EXHAUSTED
}
