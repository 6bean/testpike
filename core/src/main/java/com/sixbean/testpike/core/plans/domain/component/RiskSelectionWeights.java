package com.sixbean.testpike.core.plans.domain.component;

/**
 * Tunable weights driving risk-weighted selection. Values reach this record
 * from hot-updatable config keys at the wiring seam; the pure kernel stays
 * free of the config service so the math is deterministic and testable.
 *
 * @param hopWeight     share of the score contributed by hop proximity
 * @param failureWeight share contributed by the historical failure rate
 * @param defectWeight  share contributed by the attributed defect density
 * @param hopDecayStep  points subtracted from the hop score per extra hop
 * @param defectCap     defect count where the density axis saturates at 100
 * @param subsetPercent execution budget as a percentage of the candidate set
 */
public record RiskSelectionWeights(
        int hopWeight,
        int failureWeight,
        int defectWeight,
        int hopDecayStep,
        int defectCap,
        int subsetPercent) {
}
