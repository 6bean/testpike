package com.sixbean.testpike.core.plans.domain.component;

/**
 * One candidate case entering risk-weighted selection, already resolved from
 * the traceability closure of a change set.
 *
 * @param caseId       the executable case anchor
 * @param hopDistance  graph hops from the changed object to this case (1 =
 *                     directly linked); anything below 1 is treated as 1
 * @param failureRate  historical failure ratio in {@code 0..1}; out-of-range
 *                     values are clamped by the scorer, never trusted
 * @param defectCount  open historical defects attributed to this case; a
 *                     negative count is clamped to zero
 */
public record RiskSelectionCandidate(
        long caseId,
        int hopDistance,
        double failureRate,
        int defectCount) {
}
