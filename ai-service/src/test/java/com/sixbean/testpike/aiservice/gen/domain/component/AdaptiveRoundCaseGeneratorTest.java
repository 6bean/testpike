package com.sixbean.testpike.aiservice.gen.domain.component;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.judge.domain.component.AdaptiveRoundEvidencePublisher;
import com.sixbean.testpike.aiservice.judge.infrastructure.remote.JudgeCoreGateway;
import com.sixbean.testpike.aiservice.taskstream.domain.component.TaskProcessEventStore;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The adaptive round loop: rounds are driven by the target's actual answers,
 * capped by the hot key, stopped early on a flat round or on full coverage,
 * and refused before any call once the budget door says no. Coverage comes
 * from the real checker in its legacy shape; only the three outside doors are
 * stubs, and each stub counts its calls so "stopped before calling" is a
 * measured fact, not an assumption.
 */
class AdaptiveRoundCaseGeneratorTest {

    private static final long PROJECT_ID = 7L;
    private static final long TASK_ID = 901L;
    private static final String SEED = "phone-signup-flow";
    private static final String THREE_CRITERIA = "login_success\norder_list\nfilter_ready";
    private static final String TWO_CRITERIA = "login_success\norder_list";

    /** Scripted doors: one answer per round, one budget verdict per round. */
    private static final class ScriptedPorts implements AdaptiveRoundPorts {

        private final List<String> answers;
        private final List<String> proposals = new ArrayList<>();
        private final List<Integer> budgetChecks = new ArrayList<>();
        private final List<Integer> probeCalls = new ArrayList<>();
        private final int budgetRefusesFromRound;

        private ScriptedPorts(List<String> answers, int budgetRefusesFromRound) {
            this.answers = answers;
            this.budgetRefusesFromRound = budgetRefusesFromRound;
        }

        @Override
        public String propose(long projectId, int roundNo, String targetType, String seedScenario,
                              String acceptanceCriteria, List<AdaptiveRoundEvent> priorRounds) {
            String proposal = "probe-" + roundNo + " (seen " + priorRounds.size() + ")";
            proposals.add(proposal);
            return proposal;
        }

        @Override
        public AdaptiveRoundAnswer probe(long projectId, String proposal) {
            probeCalls.add(probeCalls.size() + 1);
            return new AdaptiveRoundAnswer(answers.get(probeCalls.size() - 1), "success");
        }

        @Override
        public boolean allowsRound(long projectId, int roundNo) {
            budgetChecks.add(roundNo);
            return roundNo < budgetRefusesFromRound;
        }
    }

    private static CoreGateway gateway(String maxRounds, String stopOnFlat) {
        CoreGateway gateway = mock(CoreGateway.class);
        when(gateway.getSysConfig(AdaptiveRoundCaseGenerator.MAX_ROUNDS_KEY)).thenReturn(maxRounds);
        when(gateway.getSysConfig(AdaptiveRoundCaseGenerator.STOP_ON_FLAT_KEY)).thenReturn(stopOnFlat);
        return gateway;
    }

    private static AdaptiveRoundCaseGenerator generator(CoreGateway gateway, ScriptedPorts ports) {
        return new AdaptiveRoundCaseGenerator(gateway, new CoverageChecker(), ports);
    }

    @Test
    void stopsAtTheConfiguredRoundCap() {
        ScriptedPorts ports = new ScriptedPorts(
                List.of("login_success", "login_success order_list"), Integer.MAX_VALUE);
        AdaptiveRoundOutcome outcome = generator(gateway("2", null), ports)
                .generate(PROJECT_ID, TASK_ID, SEED, THREE_CRITERIA);

        assertEquals(AdaptiveRoundStopReason.MAX_ROUNDS, outcome.stopReason());
        assertEquals(2, outcome.events().size());
        assertEquals(1, outcome.events().get(0).coveredCount());
        assertEquals(2, outcome.events().get(1).coveredCount());
        assertEquals("success", outcome.events().get(0).classification());
        assertEquals(2, ports.probeCalls.size());
    }

    @Test
    void stopsAtTheFirstRoundThatAddsNoCoverage() {
        ScriptedPorts ports = new ScriptedPorts(List.of("login_success", "login_success"), Integer.MAX_VALUE);
        AdaptiveRoundOutcome outcome = generator(gateway(null, null), ports)
                .generate(PROJECT_ID, TASK_ID, SEED, TWO_CRITERIA);

        assertEquals(AdaptiveRoundStopReason.FLAT, outcome.stopReason());
        assertEquals(2, outcome.events().size());
        assertEquals(1, outcome.flatRounds());
        assertEquals(2, ports.probeCalls.size());
    }

    @Test
    void refusesTheBatchBeforeDispatchWhenBudgetSaysNo() {
        ScriptedPorts ports = new ScriptedPorts(
                List.of("login_success", "login_success order_list"), 3);
        AdaptiveRoundOutcome outcome = generator(gateway("5", null), ports)
                .generate(PROJECT_ID, TASK_ID, SEED, THREE_CRITERIA);

        assertEquals(AdaptiveRoundStopReason.BUDGET_EXHAUSTED, outcome.stopReason());
        assertEquals(2, outcome.events().size());
        assertEquals(List.of(1, 2, 3), ports.budgetChecks);
        assertEquals(2, ports.probeCalls.size(), "no dispatch may happen for the refused round");
        assertEquals(2, ports.proposals.size(), "no proposal may be asked for the refused round");
    }

    @Test
    void stopsAsSoonAsEveryCriterionIsCovered() {
        ScriptedPorts ports = new ScriptedPorts(List.of("login_success", "unused"), Integer.MAX_VALUE);
        AdaptiveRoundOutcome outcome = generator(gateway("4", null), ports)
                .generate(PROJECT_ID, TASK_ID, SEED, "login_success");

        assertEquals(AdaptiveRoundStopReason.ALL_COVERED, outcome.stopReason());
        assertEquals(1, outcome.events().size());
        assertEquals(1, ports.probeCalls.size());
        assertTrue(outcome.events().get(0).uncovered().isEmpty());
    }

    @Test
    void runsToTheCapWhenTheFlatStopIsSwitchedOff() {
        ScriptedPorts ports = new ScriptedPorts(
                List.of("login_success", "login_success", "login_success"), Integer.MAX_VALUE);
        AdaptiveRoundOutcome outcome = generator(gateway("3", "false"), ports)
                .generate(PROJECT_ID, TASK_ID, SEED, TWO_CRITERIA);

        assertEquals(AdaptiveRoundStopReason.MAX_ROUNDS, outcome.stopReason());
        assertEquals(3, outcome.events().size());
        assertEquals(2, outcome.flatRounds());
    }

    @Test
    void roundsLandPerRoundThroughTheSharedEventDoor() {
        TaskProcessEventStore store = mock(TaskProcessEventStore.class);
        ScriptedPorts ports = new ScriptedPorts(
                List.of("login_success", "login_success"), Integer.MAX_VALUE);
        AdaptiveRoundCaseGenerator generator = new AdaptiveRoundCaseGenerator(
                gateway(null, null), new CoverageChecker(), ports,
                new AdaptiveRoundTrail(store));

        AdaptiveRoundOutcome outcome = generator.generate(PROJECT_ID, TASK_ID, SEED, TWO_CRITERIA);

        assertEquals(AdaptiveRoundStopReason.FLAT, outcome.stopReason());
        // opening frame + one frame per executed round + closing frame
        verify(store, times(2 + outcome.events().size())).record(
                eq(AdaptiveRoundTrail.JOB_KIND), eq(String.valueOf(TASK_ID)),
                eq(String.valueOf(TASK_ID)), eq("step"), any(), any());
    }

    @Test
    void transcriptPairsEveryProposalWithItsAnswer() {
        ScriptedPorts ports = new ScriptedPorts(List.of("login_success"), Integer.MAX_VALUE);
        AdaptiveRoundOutcome outcome = generator(gateway("2", null), ports)
                .generate(PROJECT_ID, TASK_ID, SEED, "login_success");

        String transcript = outcome.transcript();
        assertTrue(transcript.contains("Q1: " + ports.proposals.get(0)));
        assertTrue(transcript.contains("A1: login_success"));
    }

    @Test
    void landsExactlyOneSampleThroughTheEvidenceDoorWhenTheBatchCloses() {
        JudgeCoreGateway core = mock(JudgeCoreGateway.class);
        ScriptedPorts ports = new ScriptedPorts(
                List.of("login_success", "login_success"), Integer.MAX_VALUE);
        AdaptiveRoundCaseGenerator generator = new AdaptiveRoundCaseGenerator(
                gateway(null, null), new CoverageChecker(), ports, null,
                new AdaptiveRoundEvidencePublisher(core));

        AdaptiveRoundOutcome outcome = generator.generate(PROJECT_ID, TASK_ID, SEED, TWO_CRITERIA);

        ArgumentCaptor<List<Map<String, Object>>> captor = ArgumentCaptor.forClass(List.class);
        verify(core, times(1)).publishSamples(
                eq(AdaptiveRoundEvidencePublisher.SET_NAME), captor.capture(), isNull());
        List<Map<String, Object>> samples = captor.getValue();
        assertEquals(1, samples.size(), "one settled batch lands exactly one sample");
        Map<String, Object> row = samples.get(0);
        assertEquals(outcome.transcript(), row.get("input"));
        assertEquals(TWO_CRITERIA, row.get("expected"));
        assertEquals(AdaptiveRoundEvidencePublisher.BATCH_PREFIX + TASK_ID, row.get("genBatch"));
        assertEquals(AdaptiveRoundEvidencePublisher.SOURCE, row.get("source"));
    }

    @Test
    void publishesNothingWhenTheBatchRunsNoRound() {
        JudgeCoreGateway core = mock(JudgeCoreGateway.class);
        ScriptedPorts ports = new ScriptedPorts(List.of("unused"), 1);
        AdaptiveRoundCaseGenerator generator = new AdaptiveRoundCaseGenerator(
                gateway("3", null), new CoverageChecker(), ports, null,
                new AdaptiveRoundEvidencePublisher(core));

        AdaptiveRoundOutcome outcome = generator.generate(PROJECT_ID, TASK_ID, SEED, TWO_CRITERIA);

        assertEquals(AdaptiveRoundStopReason.BUDGET_EXHAUSTED, outcome.stopReason());
        assertEquals(0, outcome.events().size());
        verify(core, never()).publishSamples(anyString(), any(), any());
    }
}
