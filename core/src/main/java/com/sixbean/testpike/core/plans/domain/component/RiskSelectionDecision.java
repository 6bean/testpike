package com.sixbean.testpike.core.plans.domain.component;

/**
 * What one risk-selection trigger decided and how to disclose it.
 *
 * The CI/API report renders this as "skipped N cases: risk score below the
 * cutline X" together with the budget actually applied, so every left-out case
 * has a named basis. Honest boundary: {@code fullSweep=false} never claims the
 * subset covers all risk — recall is measured by the historical-red replay
 * suite and disclosed as-is, selection never promises zero-miss.
 *
 * @param modeRequested   raw configuration mode for this run
 *                        ({@code full | risk-subset | night-full})
 * @param fullSweep       true when the whole candidate set runs (plain full
 *                        mode, night mode inside the window, or a dirty mode
 *                        value falling back to full)
 * @param nightWindowActive true only for night-full while the trigger time is
 *                          inside the configured night window
 * @param subsetPercent   hot-updatable budget percentage applied on this run
 * @param outcome         scored subset, disclosed skip tail and cutline
 */
public record RiskSelectionDecision(
        String modeRequested,
        boolean fullSweep,
        boolean nightWindowActive,
        int subsetPercent,
        RiskSelectionOutcome outcome) {

    public int skippedCount() {
        return outcome.skippedCount();
    }

    public double cutlineScore() {
        return outcome.cutlineScore();
    }

    public int candidateCount() {
        return outcome.selected().size() + outcome.skipped().size();
    }
}
