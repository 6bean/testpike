package com.sixbean.testpike.aiservice.gen.domain.component;

import com.sixbean.testpike.aiservice.taskstream.domain.component.TaskProcessEvent;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Resume judgement of the clarification round trip: the directive appears only
 * when the newest answer frame lands after the newest ask frame, and it carries
 * the answer the operator gave.
 */
class GenClarifyResumeTest {

    private static TaskProcessEvent frame(long cursor, String detail) {
        return new TaskProcessEvent(cursor, "step", "s", detail, LocalDateTime.now());
    }

    private static final String ASK_DETAIL =
            "{\"kind\":\"clarify-ask\",\"question\":\"which env?\",\"options\":[\"SIT\",\"UAT\"],\"stepSeq\":2}";

    private static final String ANSWER_DETAIL =
            "{\"kind\":\"clarify-answer\",\"answer\":\"SIT\"}";

    @Test
    void noFramesMeansFreshRun() {
        assertEquals("", GenClarifyResume.directiveOf(List.of()));
        assertEquals("", GenClarifyResume.directiveOf(null));
    }

    @Test
    void unansweredAskKeepsTheRunParked() {
        assertEquals("", GenClarifyResume.directiveOf(List.of(frame(10, ASK_DETAIL))));
    }

    @Test
    void answerAfterAskCarriesTheOperatorsAnswer() {
        String directive = GenClarifyResume.directiveOf(
                List.of(frame(10, ASK_DETAIL), frame(11, ANSWER_DETAIL)));

        assertTrue(directive.contains("SIT"), "the directive names the answer");
        assertTrue(directive.contains("Continue this run from the paused step"),
                "the directive tells the run to resume, not restart");
    }

    @Test
    void laterAskAfterAnswerMeansStillParked() {
        assertEquals("", GenClarifyResume.directiveOf(
                List.of(frame(10, ANSWER_DETAIL), frame(11, ASK_DETAIL))));
    }

    @Test
    void unreadableAnswerDetailDoesNotResume() {
        assertEquals("", GenClarifyResume.directiveOf(
                List.of(frame(10, ASK_DETAIL), frame(11, "{\"kind\":\"clarify-answer\"}"))));
    }

    @Test
    void freshRoundKeepsTheRequirementBlockUnchanged() {
        assertEquals("users can sign in", GenClarifyResume.promptRequirement(
                "users can sign in", List.of(frame(10, ASK_DETAIL))));
    }

    @Test
    void resumedRoundAppendsTheAnswerToTheRequirementBlock() {
        String prompt = GenClarifyResume.promptRequirement("users can sign in",
                List.of(frame(10, ASK_DETAIL), frame(11, ANSWER_DETAIL)));

        assertTrue(prompt.startsWith("users can sign in"), "the operator text stays first: " + prompt);
        assertTrue(prompt.contains("SIT"), "the operator answer rides the block: " + prompt);
        assertTrue(prompt.contains("Continue this run from the paused step"),
                "the resume directive rides the block: " + prompt);
    }

    @Test
    void storeAbsentMeansLegacyRequirementBytes() {
        assertEquals("users can sign in",
                GenClarifyResume.promptRequirement(null, 7L, "users can sign in"));
    }
}
