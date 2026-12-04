package com.sixbean.testpike.core.plans.domain.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sixbean.testpike.core.executor.domain.component.InMemoryConfigServiceStub;
import com.sixbean.testpike.core.plans.domain.component.RiskSelectionCandidate;
import com.sixbean.testpike.core.plans.domain.component.RiskSelectionDecision;
import com.sixbean.testpike.core.plans.domain.component.RiskSelectionScorer;
import com.sixbean.testpike.core.plans.domain.component.RiskTraceClosure;
import com.sixbean.testpike.core.plans.domain.component.TraceObjectRef;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * L2 contract for the risk-selection trigger assembly: the hot-updatable
 * {@code exec.selection.mode} key decides whether a trigger runs the whole
 * candidate set or a risk-weighted subset, "night-full" escalates to the full
 * sweep only inside the configured night window, dirty configuration always
 * falls back to the conservative full sweep (existing installs must not drift
 * because of a typo), and the historical-red replay rule pins that a case
 * which keeps failing in the statistics window is never cut from the subset
 * (a missed red fails this suite on purpose).
 *
 * The pure-kernel collaborators (scorer/closure) run for real here; the
 * database path of the closure is only exercised with an empty change set, so
 * no fixture rows are needed at this layer.
 */
class RiskSelectionServiceTest {

    private static final LocalTime NOON = LocalTime.of(12, 0);

    private static RiskSelectionServiceImpl service(Map<String, String> config) {
        return new RiskSelectionServiceImpl(new InMemoryConfigServiceStub(config),
                new RiskSelectionScorer(), new RiskTraceClosure(null));
    }

    private static List<RiskSelectionCandidate> quietCandidates(int count) {
        List<RiskSelectionCandidate> list = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            list.add(new RiskSelectionCandidate(100L + i, 1, 0.0, 0));
        }
        return list;
    }

    @Test
    void fullModeRunsEveryCandidateAndSkipsNothing() {
        RiskSelectionDecision decision = service(Map.of("exec.selection.mode", "full"))
                .decide(quietCandidates(10), NOON);
        assertTrue(decision.fullSweep());
        assertEquals(10, decision.outcome().selected().size());
        assertEquals(0, decision.skippedCount());
    }

    @Test
    void unknownModeFallsBackToFullSweep() {
        RiskSelectionDecision decision = service(Map.of("exec.selection.mode", "yolo-mode"))
                .decide(quietCandidates(10), NOON);
        assertTrue(decision.fullSweep(), "a dirty mode value must never shrink the run");
        assertEquals(0, decision.skippedCount());
    }

    @Test
    void missingModeKeyDefaultsToFullSweep() {
        RiskSelectionDecision decision = service(Map.of())
                .decide(quietCandidates(4), NOON);
        assertTrue(decision.fullSweep(), "first installs without the seeded row keep old behaviour");
    }

    @Test
    void riskSubsetHonorsBudgetPercent() {
        Map<String, String> config = new HashMap<>();
        config.put("exec.selection.mode", "risk-subset");
        config.put("exec.selection.subset-percent", "30");
        RiskSelectionDecision decision = service(config).decide(quietCandidates(10), NOON);
        assertFalse(decision.fullSweep());
        assertEquals(3, decision.outcome().selected().size(), "ceil(10*30%) = 3");
        assertEquals(7, decision.skippedCount());
    }

    @Test
    void dirtyBudgetPercentFallsBackToDefault() {
        Map<String, String> config = new HashMap<>();
        config.put("exec.selection.mode", "risk-subset");
        config.put("exec.selection.subset-percent", "not-a-number");
        RiskSelectionDecision decision = service(config).decide(quietCandidates(10), NOON);
        assertEquals(30, decision.subsetPercent(), "unparsable budget falls back to the 30 percent default");
        assertEquals(3, decision.outcome().selected().size());
    }

    @Test
    void zeroWeightSumFallsBackToDefaultsInsteadOfThrowing() {
        Map<String, String> config = new HashMap<>();
        config.put("exec.selection.mode", "risk-subset");
        config.put("exec.selection.hop-weight", "0");
        config.put("exec.selection.failure-weight", "0");
        config.put("exec.selection.defect-weight", "0");
        RiskSelectionDecision decision = service(config).decide(quietCandidates(10), NOON);
        assertEquals(3, decision.outcome().selected().size(), "the kernel refuses an all-zero "
                + "weight set, so the assembly must pre-empt it with the default weights");
    }

    @Test
    void nightFullOutsideWindowSelectsSubset() {
        Map<String, String> config = new HashMap<>();
        config.put("exec.selection.mode", "night-full");
        config.put("exec.selection.subset-percent", "30");
        RiskSelectionDecision decision = service(config).decide(quietCandidates(10), NOON);
        assertFalse(decision.fullSweep());
        assertFalse(decision.nightWindowActive());
        assertEquals(7, decision.skippedCount());
    }

    @Test
    void nightFullInsideCrossMidnightWindowRunsEverything() {
        Map<String, String> config = new HashMap<>();
        config.put("exec.selection.mode", "night-full");
        RiskSelectionDecision late = service(config).decide(quietCandidates(10), LocalTime.of(23, 30));
        RiskSelectionDecision early = service(config).decide(quietCandidates(10), LocalTime.of(3, 0));
        assertTrue(late.fullSweep());
        assertTrue(early.fullSweep());
        assertTrue(late.nightWindowActive());
        assertTrue(early.nightWindowActive());
        assertEquals(0, late.skippedCount());
    }

    @Test
    void nightWindowBoundaryIsStartInclusiveEndExclusive() {
        Map<String, String> config = new HashMap<>();
        config.put("exec.selection.mode", "night-full");
        config.put("exec.selection.subset-percent", "30");
        assertTrue(service(config).decide(quietCandidates(10), LocalTime.of(22, 0)).nightWindowActive());
        assertFalse(service(config).decide(quietCandidates(10), LocalTime.of(6, 0)).nightWindowActive());
    }

    @Test
    void dirtyNightWindowFallsBackToDefaultWindow() {
        Map<String, String> config = new HashMap<>();
        config.put("exec.selection.mode", "night-full");
        config.put("exec.selection.night-window", "sunset-sunrise");
        assertTrue(service(config).decide(quietCandidates(4), LocalTime.of(23, 0)).nightWindowActive(),
                "an unparsable window must not silently disable the night sweep");
    }

    @Test
    void replaySuiteNeverCutsAHistoricallyRedCase() {
        List<RiskSelectionCandidate> candidates = new ArrayList<>(quietCandidates(9));
        candidates.add(new RiskSelectionCandidate(999L, 1, 1.0, 3));
        Map<String, String> config = new HashMap<>();
        config.put("exec.selection.mode", "risk-subset");
        config.put("exec.selection.subset-percent", "30");
        RiskSelectionDecision decision = service(config).decide(candidates, NOON);
        List<Long> selectedIds = decision.outcome().selected().stream()
                .map(item -> item.caseId()).toList();
        assertTrue(selectedIds.contains(999L),
                "historical-red replay: the case failing 100% of runs with open defects was "
                        + "skipped — risk selection missed a known red");
    }

    @Test
    void skippedTailDisclosureNamesCountAndCutline() {
        Map<String, String> config = new HashMap<>();
        config.put("exec.selection.mode", "risk-subset");
        config.put("exec.selection.subset-percent", "30");
        List<RiskSelectionCandidate> candidates = new ArrayList<>(quietCandidates(9));
        candidates.add(new RiskSelectionCandidate(999L, 1, 1.0, 3));
        RiskSelectionDecision decision = service(config).decide(candidates, NOON);
        assertEquals(7, decision.skippedCount());
        assertTrue(decision.cutlineScore() > 0.0, "every skip must be explained by a cutline score");
        for (var item : decision.outcome().skipped()) {
            assertTrue(item.score() <= decision.cutlineScore() + 0.0001,
                    "a skipped case may never score above the disclosed cutline");
        }
    }

    @Test
    void emptyChangeSetDecidesEmptyWithoutTouchingTheDatabase() {
        RiskSelectionDecision decision = service(Map.of("exec.selection.mode", "risk-subset"))
                .decideForChange(List.<TraceObjectRef>of(), NOON);
        assertEquals(0, decision.outcome().selected().size());
        assertEquals(0, decision.skippedCount());
    }
}
