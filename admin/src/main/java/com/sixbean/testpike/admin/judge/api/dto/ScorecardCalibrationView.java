package com.sixbean.testpike.admin.judge.api.dto;


/**
 * Kappa agreement of the run's rubric group, read through from the core
 * scorecard so the admin layer never recalculates it.
 */
public record ScorecardCalibrationView(String state, int pairs, Double kappaPass,
                                       int passThreshold, double kappaThreshold,
                                       int requiredPairs, String note) {
}
