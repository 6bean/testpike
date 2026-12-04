package com.sixbean.testpike.core.plans.domain.component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Pure risk-weighting kernel of the change-driven test selector.
 *
 * Each candidate scores on three axes — hop proximity to the change, its
 * historical failure rate and its attributed defect density — combined by the
 * caller-supplied weights into a {@code 0..100} value. The kernel keeps the
 * best {@code subsetPercent} of the candidate list (rounding up, so a small
 * batch still runs at least one case per whole percent) and moves the rest to
 * the skipped side together with the cutline score, which is the number the
 * report discloses per skip. Out-of-range inputs are clamped instead of
 * trusted; a weight set summing to zero is refused loudly because silently
 * ordering such a batch would fake a risk answer.
 *
 * Honest boundary: this never promises zero-miss selection — recall is only
 * ever measured afterwards against the replay suite and disclosed as-is.
 */
@Component
public class RiskSelectionScorer {

    /**
     * Split candidates into the execution subset and the disclosed skip tail.
     *
     * @param candidates closure-resolved cases; a null or empty list yields an
     *                   empty outcome
     * @param weights    axis weights and budget percentage for this run
     * @return ordered selection with the cutline that explains every skip
     * @throws IllegalArgumentException when all three axis weights are zero
     */
    public RiskSelectionOutcome select(List<RiskSelectionCandidate> candidates, RiskSelectionWeights weights) {
        int totalWeight = weights.hopWeight() + weights.failureWeight() + weights.defectWeight();
        if (totalWeight <= 0) {
            throw new IllegalArgumentException(
                    "risk selection needs at least one positive axis weight, got hop="
                            + weights.hopWeight() + " failure=" + weights.failureWeight()
                            + " defect=" + weights.defectWeight());
        }
        List<RiskSelectionItem> scored = new ArrayList<>();
        if (candidates != null) {
            for (RiskSelectionCandidate candidate : candidates) {
                scored.add(score(candidate, weights, totalWeight));
            }
        }
        scored.sort(Comparator.comparingDouble(RiskSelectionItem::score).reversed()
                .thenComparingLong(RiskSelectionItem::caseId));

        int percent = Math.max(0, Math.min(100, weights.subsetPercent()));
        int budget = (int) Math.ceil(scored.size() * percent / 100.0);
        List<RiskSelectionItem> selected = List.copyOf(scored.subList(0, Math.min(budget, scored.size())));
        List<RiskSelectionItem> skipped = List.copyOf(scored.subList(Math.min(budget, scored.size()), scored.size()));

        double cutline;
        if (!selected.isEmpty()) {
            cutline = selected.get(selected.size() - 1).score();
        } else if (!skipped.isEmpty()) {
            cutline = skipped.get(0).score();
        } else {
            cutline = 0.0;
        }
        return new RiskSelectionOutcome(selected, skipped, cutline);
    }

    private RiskSelectionItem score(RiskSelectionCandidate candidate, RiskSelectionWeights weights, int totalWeight) {
        int hop = Math.max(1, candidate.hopDistance());
        int decayStep = Math.max(0, weights.hopDecayStep());
        double hopScore = clampPercent(100.0 - (hop - 1) * decayStep);
        double failScore = clampPercent(Math.max(0.0, Math.min(1.0, candidate.failureRate())) * 100.0);
        double defectScore = weights.defectCap() <= 0
                ? 0.0
                : clampPercent(Math.max(0, candidate.defectCount()) * 100.0 / weights.defectCap());
        double combined = (weights.hopWeight() * hopScore
                + weights.failureWeight() * failScore
                + weights.defectWeight() * defectScore) / totalWeight;
        return new RiskSelectionItem(candidate.caseId(), Math.round(combined * 100.0) / 100.0, hop);
    }

    private static double clampPercent(double value) {
        return Math.max(0.0, Math.min(100.0, value));
    }
}
