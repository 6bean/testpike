package com.sixbean.testpike.core.judge.domain.component;

import com.sixbean.testpike.core.judge.domain.component.HonestRefusalRegressionRunner.RoundOutcome;
import com.sixbean.testpike.core.sched.domain.component.JobRunner;
import com.sixbean.testpike.core.sched.domain.service.SchedulerRunOutcome;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Manual-round reporting contract of the honest-refusal scheduling shell: the
 * run-now door needs to learn whether the locked tick actually ran a round,
 * declined because the cadence anchor has not elapsed, or was skipped because
 * the periodic execution still holds the ShedLock row.
 */
class HonestRefusalRegressionManualRoundReportTest {

    private final HonestRefusalRegressionRunner runner = mock(HonestRefusalRegressionRunner.class);
    private final JobRunner jobRunner = mock(JobRunner.class);
    private final HonestRefusalRegressionScheduler shell =
            new HonestRefusalRegressionScheduler(runner, jobRunner);

    @Test
    void startedRoundReportsExecutedWithCounts() {
        when(runner.runRound()).thenReturn(
                new RoundOutcome(true, 46, 0, 2, 0, "", "round complete"));
        shell.beginManualRound();
        shell.tick();
        SchedulerRunOutcome outcome = shell.finishManualRound();
        assertNotNull(outcome, "a round that ran must report back");
        assertEquals(SchedulerRunOutcome.EXECUTED, outcome.state());
        assertTrue(outcome.detail().contains("judged=46"),
                "the detail must quote the round counts: " + outcome.detail());
    }

    @Test
    void cadenceDeclineReportsNotDueWithStopReason() {
        when(runner.runRound()).thenReturn(
                new RoundOutcome(false, 0, 0, 0, 0, "", "cadence anchor has not elapsed yet"));
        shell.beginManualRound();
        shell.tick();
        SchedulerRunOutcome outcome = shell.finishManualRound();
        assertEquals(SchedulerRunOutcome.NOT_DUE, outcome.state());
        assertTrue(outcome.detail().contains("cadence"),
                "the stop reason must surface verbatim: " + outcome.detail());
    }

    @Test
    void skippedManualCallReportsNoOutcome() {
        // ShedLock skipped the call: tick() never entered its body, so the
        // holder stays empty and the door can distinguish this from success.
        shell.beginManualRound();
        assertNull(shell.finishManualRound(),
                "a silently skipped locked call must report null, not success");
    }

    @Test
    void failingRoundReportsFailureAndKeepsTheAlertWiring() {
        when(runner.runRound()).thenThrow(new IllegalStateException("ai-service unavailable"));
        shell.beginManualRound();
        shell.tick();
        SchedulerRunOutcome outcome = shell.finishManualRound();
        assertEquals(SchedulerRunOutcome.FAILED, outcome.state());
        assertTrue(outcome.detail().contains("ai-service unavailable"),
                "the failure reason must surface: " + outcome.detail());
        verify(jobRunner).alert(anyString(), any(Exception.class));
    }

    @Test
    void scheduledTickWithoutManualMarkerStillRunsTheRound() {
        when(runner.runRound()).thenReturn(
                new RoundOutcome(true, 3, 0, 0, 0, "", "round complete"));
        shell.tick();
        verify(runner).runRound();
    }
}
