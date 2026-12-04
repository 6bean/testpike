package com.sixbean.testpike.core.plans.domain.component;

/**
 * Scored view of one candidate after weighting, used on both the selected and
 * the skipped side so the disclosure can name the exact number behind a skip.
 *
 * @param caseId      the case this row describes
 * @param score       combined risk score on the {@code 0..100} axis
 * @param hopDistance effective hop distance after clamping
 */
public record RiskSelectionItem(
        long caseId,
        double score,
        int hopDistance) {
}
