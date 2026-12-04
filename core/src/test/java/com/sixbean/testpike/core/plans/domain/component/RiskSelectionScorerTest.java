package com.sixbean.testpike.core.plans.domain.component;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * TDD contract for the risk-weighted execution selection kernel.
 *
 * The kernel turns traceability-closure candidates into an execution subset by
 * weighting hop distance, historical failure rate and defect density, and it
 * must disclose every skipped case with the score cutline that excluded it —
 * the honest account the report line "skipped N cases, reason: score below the
 * risk cutline" is built on. Zero-miss is never promised by design.
 */
class RiskSelectionScorerTest {

    private final RiskSelectionScorer scorer = new RiskSelectionScorer();

    private static RiskSelectionWeights weights() {
        return new RiskSelectionWeights(40, 40, 20, 25, 5, 60);
    }

    @Test
    void selectsTopSubsetByWeightedScore() {
        // case 3 dominates on all axes, case 1 is mid, case 2 is worst.
        List<RiskSelectionCandidate> candidates = List.of(
                new RiskSelectionCandidate(1L, 2, 0.5, 2),
                new RiskSelectionCandidate(2L, 3, 0.0, 0),
                new RiskSelectionCandidate(3L, 1, 0.9, 4));

        RiskSelectionOutcome outcome = scorer.select(candidates, weights());

        assertEquals(2, outcome.selected().size(), "budget = ceil(3 * 60%) = 2");
        assertEquals(1, outcome.skipped().size());
        assertEquals(3L, outcome.selected().get(0).caseId(), "best score leads");
        assertEquals(1L, outcome.selected().get(1).caseId());
        assertEquals(2L, outcome.skipped().get(0).caseId());
        // hopScore(1)=100, fail=90, defect=80 -> (40*100+40*90+20*80)/100 = 92.0
        assertEquals(92.0, outcome.selected().get(0).score(), 0.001);
    }

    @Test
    void tieBreaksStableByCaseId() {
        List<RiskSelectionCandidate> candidates = List.of(
                new RiskSelectionCandidate(9L, 1, 0.5, 1),
                new RiskSelectionCandidate(4L, 1, 0.5, 1),
                new RiskSelectionCandidate(7L, 1, 0.5, 1));

        RiskSelectionOutcome outcome = scorer.select(candidates, weights());

        assertEquals(List.of(4L, 7L), outcome.selected().stream().map(RiskSelectionItem::caseId).toList());
        assertEquals(List.of(9L), outcome.skipped().stream().map(RiskSelectionItem::caseId).toList());
    }

    @Test
    void skippedItemsDiscloseCutlineReason() {
        List<RiskSelectionCandidate> candidates = List.of(
                new RiskSelectionCandidate(1L, 1, 0.8, 3),
                new RiskSelectionCandidate(2L, 4, 0.0, 0));

        // budget = ceil(2 * 50%) = 1 so the weaker case lands on the skip side.
        RiskSelectionOutcome outcome = scorer.select(candidates,
                new RiskSelectionWeights(40, 40, 20, 25, 5, 50));

        assertEquals(1, outcome.skipped().size());
        assertTrue(outcome.skipped().get(0).score() < outcome.cutlineScore(),
                "every skipped case sits strictly below the disclosed cutline");
        assertTrue(outcome.cutlineScore() > 0, "the cutline anchor is disclosed, not null");
    }

    @Test
    void fullPercentSelectsEverythingAndKeepsStableOrder() {
        List<RiskSelectionCandidate> candidates = List.of(
                new RiskSelectionCandidate(1L, 3, 0.1, 0),
                new RiskSelectionCandidate(2L, 1, 0.9, 5),
                new RiskSelectionCandidate(3L, 2, 0.4, 1));

        RiskSelectionOutcome outcome = scorer.select(candidates,
                new RiskSelectionWeights(40, 40, 20, 25, 5, 100));

        assertEquals(3, outcome.selected().size());
        assertTrue(outcome.skipped().isEmpty());
        assertEquals(2L, outcome.selected().get(0).caseId(), "score order, not input order");
    }

    @Test
    void emptyCandidatesYieldEmptyOutcome() {
        RiskSelectionOutcome outcome = scorer.select(List.of(), weights());
        assertTrue(outcome.selected().isEmpty());
        assertTrue(outcome.skipped().isEmpty());
    }

    @Test
    void outOfRangeInputsAreClampedNotTrusted() {
        List<RiskSelectionCandidate> candidates = List.of(
                new RiskSelectionCandidate(1L, 0, 1.5, -3),
                new RiskSelectionCandidate(2L, 1, 1.0, 0));

        RiskSelectionOutcome outcome = scorer.select(candidates,
                new RiskSelectionWeights(40, 40, 20, 25, 5, 100));

        // case 1 clamps to hop=1, fail=1.0, defect=0 -> identical to case 2 shape,
        // so equal scores with tie broken by id.
        assertEquals(outcome.selected().get(0).score(), outcome.selected().get(1).score(), 0.001);
        assertEquals(1L, outcome.selected().get(0).caseId(), "equal scores tie-break by id");
    }

    @Test
    void zeroPercentSkipsEverything() {
        List<RiskSelectionCandidate> candidates = List.of(new RiskSelectionCandidate(1L, 1, 0.9, 4));

        RiskSelectionOutcome outcome = scorer.select(candidates,
                new RiskSelectionWeights(40, 40, 20, 25, 5, 0));

        assertTrue(outcome.selected().isEmpty());
        assertEquals(1, outcome.skipped().size());
    }

    @Test
    void allZeroWeightsRefuseLoudly() {
        List<RiskSelectionCandidate> candidates = List.of(new RiskSelectionCandidate(1L, 1, 0.5, 1));
        RiskSelectionWeights dead = new RiskSelectionWeights(0, 0, 0, 25, 5, 60);

        assertThrows(IllegalArgumentException.class, () -> scorer.select(candidates, dead));
    }
}
