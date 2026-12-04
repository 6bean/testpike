package com.sixbean.testpike.aiservice.aichat.domain.component;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Goal-lifecycle attribution gate (behaviour kernel round-2 item 1): every
 * final answer self-reports whether it continues the session's open goal or
 * opens a new one, and the ledger guardrail is driven by that report —
 * nothing (fail-safe: losing continuity is preferred over letting a stale
 * ledger pollute an unrelated answer).
 */
class GoalAttributionGateTest {

    @Test
    void continueFrameParsesToContinueOld() {
        String answer = "【目标归属】续旧\nthe body follows on the next line"; // no-cjk-keep: frame line reproduced verbatim as the model emits it
        assertEquals(GoalAttributionFrame.CONTINUE_OLD, GoalAttributionGate.parse(answer));
    }

    @Test
    void openNewFrameParsesToOpenNewEvenWithReasonText() {
        String answer = "understanding echo placeholder line\n【目标归属】开新：check the device inventory first\nbody"; // no-cjk-keep: frame token with full-width colon and free-text reason
        assertEquals(GoalAttributionFrame.OPEN_NEW, GoalAttributionGate.parse(answer));
    }

    @Test
    void missingOrBlankAnswerParsesToFrameMissing() {
        assertEquals(GoalAttributionFrame.FRAME_MISSING, GoalAttributionGate.parse("Answer: sure, on it"));
        assertEquals(GoalAttributionFrame.FRAME_MISSING, GoalAttributionGate.parse(""));
        assertEquals(GoalAttributionFrame.FRAME_MISSING, GoalAttributionGate.parse(null));
    }

    @Test
    void proseMentioningTheWordsWithoutTheFrameLineStaysMissing() {
        // shape must not flip the verdict — the frame is line-anchored.
        String answer = "we can keep the 续旧 line of thinking or branch off 开新 into something else."; // no-cjk-keep: negative fixture deliberately mentions the frame tokens without the line shape
        assertEquals(GoalAttributionFrame.FRAME_MISSING, GoalAttributionGate.parse(answer));
    }

    @Test
    void gateIsFactoryOnAndClosesOnlyOnExplicitOff() {
        assertTrue(GoalAttributionGate.enabled(null));
        assertTrue(GoalAttributionGate.enabled("true"));
        assertTrue(GoalAttributionGate.enabled("garbage"));
        assertFalse(GoalAttributionGate.enabled("false"));
        assertFalse(GoalAttributionGate.enabled("0"));
    }

    @Test
    void closureSkipsOpenStepsWithTraceAndKeepsDoneSteps() {
        String steps = "[{\"title\":\"collect requirements\",\"state\":\"done\",\"evidence\":\"tool-call-7\"},"
                + "{\"title\":\"generate cases\",\"state\":\"pending\",\"evidence\":\"\"},"
                + "{\"title\":\"run smoke pass\",\"state\":\"blocked\",\"evidence\":\"\"}]";
        String closed = GoalPlanLedger.withNewGoalClosure(steps);
        assertEquals(0, GoalPlanLedger.pendingCount(closed));
        assertTrue(GoalPlanLedger.openTitles(closed).isEmpty());
        assertTrue(closed.contains("tool-call-7"), "done anchor kept untouched");
        assertTrue(closed.contains(GoalPlanLedger.NOTE_NEW_GOAL_CLOSURE));
        // Closing twice is a no-op (replay discipline: no double stamping).
        assertEquals(GoalPlanLedger.normalize(closed),
                GoalPlanLedger.normalize(GoalPlanLedger.withNewGoalClosure(closed)));
    }

    @Test
    void closureOfNothingOpenReturnsTheNormalizedLedgerUnchanged() {
        String done = "[{\"title\":\"collect requirements\",\"state\":\"done\",\"evidence\":\"a\"}]";
        assertEquals(GoalPlanLedger.normalize(done), GoalPlanLedger.withNewGoalClosure(done));
    }

    @Test
    void clauseCarriesBothFrameWordsForTheModel() {
        assertTrue(GoalAttributionGate.CLAUSE.contains("【目标归属】续旧")); // no-cjk-keep: frame token the clause must expose verbatim to the model
        assertTrue(GoalAttributionGate.CLAUSE.contains("【目标归属】开新")); // no-cjk-keep: second declaration of the same protocol pair
    }
}
