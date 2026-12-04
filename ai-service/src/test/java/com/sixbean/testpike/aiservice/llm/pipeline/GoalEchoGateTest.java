package com.sixbean.testpike.aiservice.llm.pipeline;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contract tests for the goal-echo kernel piece : every
 * published template row with a conservative fallback, an answer missing the
 * line gets exactly one finish nudge naming both exits, and a clarify round
 * must never carry the echo line (echo + question in one turn = conflict).
 * The production echo parser keys on the Chinese restatement/constraint
 * markers, so the functional corpus fixtures keep verbatim Chinese with an
 * inline keep note on each such line.
 */
class GoalEchoGateTest {

    private static final String ECHO = "理解为 统计本周失败用例数｜约束 仅当前项目、执行记录表"; // no-cjk-keep: the echo corpus line is parsed by the production ECHO_LINE regex (marker vocabulary kept by design in the GoalEchoGate main face)

    @Test
    void recognizesWellFormedEchoOnFirstLine() {
        assertTrue(GoalEchoGate.firstLineHasEcho(
                ECHO + "\nBased on the query, 12 failures this week."));
    }

    @Test
    void rejectsMissingOrMalformedEcho() {
        assertFalse(GoalEchoGate.firstLineHasEcho(null));
        assertFalse(GoalEchoGate.firstLineHasEcho(""));
        assertFalse(GoalEchoGate.firstLineHasEcho("12 failures this week."));
        // constraint slot absent — a bare restatement is not an echo
        assertFalse(GoalEchoGate.firstLineHasEcho("理解为 统计失败数\n正文")); // no-cjk-keep: the bare-restatement negative requires the production echo marker parsed by ECHO_LINE
        // echo buried below the first line — position is part of the contract
        assertFalse(GoalEchoGate.firstLineHasEcho("Opening line\n" + ECHO));
    }

    @Test
    void nudgeFiresOnlyForUnEchoedAnswersAndNamesBothExits() {
        assertNull(GoalEchoGate.finishNudgeOrNull(ECHO + "\nBody text"));
        assertNull(GoalEchoGate.finishNudgeOrNull(null));
        String nudge = GoalEchoGate.finishNudgeOrNull("12 failures this week.");
        assertNotNull(nudge);
        assertTrue(nudge.contains("理解为"), "nudge carries the echo vocabulary"); // no-cjk-keep: pins the retained protocol marker emitted by GoalEchoGate.NUDGE (kept by design, parsed by ECHO_LINE)
        assertTrue(nudge.contains("约束"), "nudge carries the constraint slot"); // no-cjk-keep: pins the retained protocol marker emitted by GoalEchoGate.NUDGE (kept by design, parsed by ECHO_LINE)
        assertTrue(nudge.contains("clarification"), "nudge states the clarify-round exemption");
    }

    @Test
    void headClausePrefersPublishedRowAndFallsBackConservatively() {
        String published = "Operator wording: start every final answer with the echo line.";
        assertEquals(published, GoalEchoGate.headClause(published));
        assertEquals(GoalEchoGate.CLAUSE, GoalEchoGate.headClause(null));
        assertEquals(GoalEchoGate.CLAUSE, GoalEchoGate.headClause("   "));
    }

    @Test
    void gateKeepsEchoOnUnlessExplicitlyClosed() {
        assertTrue(GoalEchoGate.enabled(null));
        assertTrue(GoalEchoGate.enabled("garbage"));
        assertFalse(GoalEchoGate.enabled("0"));
        assertFalse(GoalEchoGate.enabled("false"));
    }

    @Test
    void clarifyRoundWithEchoLineIsDetectedAsConflict() {
        assertFalse(GoalEchoGate.clarifyRoundConflict(null));
        assertFalse(GoalEchoGate.clarifyRoundConflict("Restated goal: which project?"));
        assertTrue(GoalEchoGate.clarifyRoundConflict(ECHO + "\n问题重述：目标项目指哪个？")); // no-cjk-keep: exercises the production question-word marker branch of clarifyRoundConflict
    }

    @Test
    void stripLeadingEchoOnlyRemovesTheEchoLine() {
        assertEquals(ECHO, GoalEchoGate.stripLeadingEcho(ECHO));
        assertEquals("Restated goal: which project is the target?",
                GoalEchoGate.stripLeadingEcho(ECHO + "\nRestated goal: which project is the target?"));
        assertEquals("Opening line\n" + ECHO, GoalEchoGate.stripLeadingEcho("Opening line\n" + ECHO));
    }
}
