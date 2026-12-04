package com.sixbean.testpike.core.plans.domain.component;

import java.util.List;

/**
 * Answer of one risk-weighted selection: the execution subset, the skipped
 * tail and the cutline that separated them.
 *
 * The skipped list is the honest account the CI/API report renders as
 * "skipped N cases: risk score below the cutline X" — the subset never claims
 * zero-miss coverage, it only proves which score excluded each skipped case.
 *
 * @param selected     cases to execute, best score first (id ascending on ties)
 * @param skipped      cases left out, best score first (id ascending on ties)
 * @param cutlineScore lowest score that still made the subset; when nothing
 *                     was selected it is the best skipped score, and for an
 *                     empty candidate set it is zero
 */
public record RiskSelectionOutcome(
        List<RiskSelectionItem> selected,
        List<RiskSelectionItem> skipped,
        double cutlineScore) {

    public int skippedCount() {
        return skipped.size();
    }
}
