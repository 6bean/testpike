package com.sixbean.testpike.core.explore.domain.service;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.events.domain.service.AiGenPublisher;
import com.sixbean.testpike.core.explore.api.controller.ExploreInternalController;
import com.sixbean.testpike.core.explore.api.dto.ExploreAnswerAck;
import com.sixbean.testpike.core.explore.api.dto.ExploreAnswerInput;
import com.sixbean.testpike.core.explore.api.dto.ExploreCreateInput;
import com.sixbean.testpike.core.explore.api.dto.ExploreSessionView;
import com.sixbean.testpike.core.project.api.dto.ProjectCreateInput;
import com.sixbean.testpike.core.project.domain.service.ProjectService;
import com.sixbean.testpike.core.support.SharedDbFixtureSweep;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Answer channel contract for an explore session parked for a clarification:
 * one answer resumes the session exactly once, the answer frame lands on the
 * session process stream for the next loop round, and a submission that has
 * no pending question is refused with a reason that names the way back.
 *
 * <p>The outbound MQ door is stubbed: a real envelope on the shared dev
 * broker would start an actual exploration loop for a fixture session. The
 * publish payload shape stays covered by the create-side dispatch suite; the
 * answer-side real-chain publish is exercised by the resume segment contract.
 */
@SpringBootTest(classes = CoreApplication.class)
class ExploreAnswerSubmissionTest {

    private static final String GOAL = "confirm the checkout flow";
    private static final String PROJECT_CODE = "EXP-ANSWER";

    @Autowired
    private ExploreService exploreService;

    @Autowired
    private ExploreInternalController exploreController;

    @Autowired
    private ProjectService projectService;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private AiGenPublisher aiGenPublisher;

    private long projectId;

    @BeforeEach
    void anchorProject() {
        SharedDbFixtureSweep.byProject(jdbc,
                SharedDbFixtureSweep.projectIdByCode(jdbc, PROJECT_CODE));
        projectId = projectService.create(1L,
                new ProjectCreateInput("answer channel project", PROJECT_CODE, "zh-CN", "P1", null));
    }

    private long parkedSession() {
        long id = exploreService.create(1L, projectId,
                new ExploreCreateInput(GOAL, "http://localhost:5173"));
        exploreService.updateStatus(id, ExploreSessionView.STATUS_AWAITING_ANSWER);
        return id;
    }

    private long answerFrames(long sessionId) {
        Long count = jdbc.queryForObject(
                "SELECT count(*) FROM tp_ai_task_event"
                        + " WHERE job_kind = 'explore' AND job_ref = ? AND summary = 'clarify-answer'",
                Long.class, String.valueOf(sessionId));
        return count == null ? 0L : count;
    }

    @Test
    void answerResumesParkedSessionAndLandsOneFrame() {
        long id = parkedSession();

        ExploreAnswerAck ack = exploreController.submitAnswer(id,
                new ExploreAnswerInput("staging tenant", "env", 1)).getData();

        assertNotNull(ack, "the answer door answers with the resumed session state");
        assertEquals(ExploreSessionView.STATUS_RUNNING, ack.session().getStatus(),
                "one answer resumes the parked session");
        assertTrue(ack.dispatched(), "a fresh answer dispatches the next loop round");

        assertEquals(1L, answerFrames(id), "the answer lands on the process stream once");
        String detail = jdbc.queryForObject(
                "SELECT detail FROM tp_ai_task_event"
                        + " WHERE job_kind = 'explore' AND job_ref = ? AND summary = 'clarify-answer'",
                String.class, String.valueOf(id));
        assertTrue(detail.contains("\"answer\":\"staging tenant\""),
                "the chosen text rides the frame detail: " + detail);
        assertTrue(detail.contains("\"slot\":\"env\""), "the missing slot is named: " + detail);
        assertTrue(detail.contains("\"optionIndex\":1"), "the chosen option index is booked: " + detail);

        ArgumentCaptor<com.sixbean.testpike.common.mq.ExploreRunMessage> sent =
                ArgumentCaptor.forClass(com.sixbean.testpike.common.mq.ExploreRunMessage.class);
        verify(aiGenPublisher, times(1)).publishExploreRun(sent.capture());
        assertEquals(id, sent.getValue().sessionId(), "the resumed round rides the same session");
        assertEquals(projectId, sent.getValue().projectId(), "the project segment travels with it");
    }

    @Test
    void duplicateAnswerDoesNotResumeTwice() {
        long id = parkedSession();
        ExploreAnswerInput same = new ExploreAnswerInput("staging tenant", "env", 1);
        exploreController.submitAnswer(id, same);

        ExploreAnswerAck second = exploreController.submitAnswer(id, same).getData();

        assertFalse(second.dispatched(), "a replay of the same answer is a no-op, not a second round");
        assertEquals(ExploreSessionView.STATUS_RUNNING, second.session().getStatus());
        assertEquals(1L, answerFrames(id), "no second answer frame on replay");
        verify(aiGenPublisher, times(1)).publishExploreRun(
                org.mockito.ArgumentMatchers.any(com.sixbean.testpike.common.mq.ExploreRunMessage.class));
    }

    @Test
    void answerWithoutPendingQuestionRefusedWithWayBack() {
        long id = exploreService.create(1L, projectId,
                new ExploreCreateInput(GOAL, "http://localhost:5173"));

        ServiceException rejected = assertThrows(ServiceException.class,
                () -> exploreController.submitAnswer(id, new ExploreAnswerInput("staging", "env", null)),
                "a running session has no pending question to answer");

        assertEquals("explore.answer.no_pending_question", rejected.getMessageKey(),
                "the refusal keeps a localizable reason");
        assertEquals(ExploreSessionView.STATUS_RUNNING, exploreService.get(id).getStatus(),
                "a refused answer must not touch the session state");
        assertEquals(0L, answerFrames(id), "a refused answer books no frame");
        verify(aiGenPublisher, times(0)).publishExploreRun(
                org.mockito.ArgumentMatchers.any(com.sixbean.testpike.common.mq.ExploreRunMessage.class));
    }

    @Test
    void blankAnswerRefusedKeepsSessionParked() {
        long id = parkedSession();

        ServiceException rejected = assertThrows(ServiceException.class,
                () -> exploreController.submitAnswer(id, new ExploreAnswerInput("   ", "env", null)),
                "a blank answer cannot resume the loop");

        assertEquals("explore.answer.blank", rejected.getMessageKey());
        assertEquals(ExploreSessionView.STATUS_AWAITING_ANSWER, exploreService.get(id).getStatus(),
                "the session stays parked so the user can answer again");
        assertEquals(0L, answerFrames(id));
    }

    @Test
    void answerOnFinishedSessionRefused() {
        long id = exploreService.create(1L, projectId,
                new ExploreCreateInput(GOAL, "http://localhost:5173"));
        exploreService.updateStatus(id, ExploreSessionView.STATUS_DONE);

        ServiceException rejected = assertThrows(ServiceException.class,
                () -> exploreController.submitAnswer(id, new ExploreAnswerInput("staging", "env", null)),
                "a finished session cannot be reopened by an answer");

        assertEquals("explore.answer.terminal_locked", rejected.getMessageKey());
        assertEquals(ExploreSessionView.STATUS_DONE, exploreService.get(id).getStatus());
    }
}
