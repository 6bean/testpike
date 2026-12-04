package com.sixbean.testpike.core.judge.api.dto;


/**
 * Kappa agreement between the machine score and the human verdict for the
 * rubric group this run belongs to. Carried over from the calibration profile
 * service so the scorecard never computes a second kappa of its own.
 *
 * @param state          QUALIFIED / BELOW_THRESHOLD / INSUFFICIENT_SAMPLES / UNDEFINED
 * @param pairs          re-graded review pairs backing the number (0 = nothing graded yet)
 * @param kappaPass      Cohen kappa at the pass line (null when undefined)
 * @param passThreshold  score line that splits pass/fail pairs (0..100)
 * @param kappaThreshold agreement line the group must reach
 * @param requiredPairs  minimum pairs before the number counts as a baseline
 * @param note           explanation carried over verbatim from the calibration group
 */
public record ScorecardCalibrationView(String state, int pairs, Double kappaPass,
                                       int passThreshold, double kappaThreshold,
                                       int requiredPairs, String note) {

    public static final String QUALIFIED = "QUALIFIED";
    public static final String BELOW_THRESHOLD = "BELOW_THRESHOLD";
    public static final String INSUFFICIENT_SAMPLES = "INSUFFICIENT_SAMPLES";
    public static final String UNDEFINED = "UNDEFINED";
}
