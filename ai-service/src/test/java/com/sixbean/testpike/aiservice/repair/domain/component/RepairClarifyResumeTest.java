package com.sixbean.testpike.aiservice.repair.domain.component;

import com.sixbean.testpike.aiservice.taskstream.domain.component.TaskProcessEvent;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Resume judgement of the repair face: the answer only resumes the round when
 * it is readable and lands after the newest ask, and the resume marker is the
 * one the answer door stamps.
 */
class RepairClarifyResumeTest {

    private static final String ASK_DETAIL =
            "{\"kind\":\"clarify-ask\",\"question\":\"fix again?\",\"options\":[\"A\",\"B\"],\"stepSeq\":3}";

    private static final String ANSWER_DETAIL =
            "{\"kind\":\"clarify-answer\",\"answer\":\"fix again\"}";

    private static TaskProcessEvent frame(long cursor, String detail) {
        return new TaskProcessEvent(cursor, "step", "s", detail, LocalDateTime.now());
    }

    @Test
    void emptyFaceKeepsTheRoundParked() {
        assertEquals("", RepairClarifyResume.directiveOf(List.of()));
        assertEquals("", RepairClarifyResume.directiveOf(null));
    }

    @Test
    void unansweredAskKeepsTheRoundParked() {
        assertEquals("", RepairClarifyResume.directiveOf(List.of(frame(10, ASK_DETAIL))));
    }

    @Test
    void answerAfterAskCarriesTheOperatorsChoice() {
        String directive = RepairClarifyResume.directiveOf(
                List.of(frame(10, ASK_DETAIL), frame(11, ANSWER_DETAIL)));

        assertTrue(directive.contains("fix again"), "directive names the chosen option");
        assertTrue(directive.contains("Continue this run from the paused step"),
                "directive tells the round to continue, not restart");
    }

    @Test
    void answerBeforeANewerAskDoesNotResume() {
        assertEquals("", RepairClarifyResume.directiveOf(
                List.of(frame(10, ANSWER_DETAIL), frame(11, ASK_DETAIL))));
    }

    @Test
    void resumeMarkerAndRunTokenFollowTheAnswerDoorContract() {
        assertFalse(RepairClarifyResume.isResume(null));
        assertFalse(RepairClarifyResume.isResume(""));
        assertTrue(RepairClarifyResume.isResume(RepairClarifyResume.RESUME_ACTION_PREFIX + 2));
        assertEquals("repair:77:3", RepairClarifyResume.runToken(77L, 3L));
    }
}
