package com.sixbean.testpike.core.ai.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.mq.AiGenMessage;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.ai.api.dto.AiTaskCreateInput;
import com.sixbean.testpike.core.ai.api.dto.AiTaskInfo;
import com.sixbean.testpike.core.ai.domain.service.AiTaskService;
import com.sixbean.testpike.core.events.domain.service.AiGenPublisher;
import com.sixbean.testpike.core.support.SharedDbFixtureSweep;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Answer door of a generation run parked on a clarification card. One answered
 * card resumes the parked row, books exactly one answer frame on the same
 * process stream the ask frame landed on, and re-publishes the generation
 * message with a fresh dedup sequence so the run actually continues; a replay
 * of that answer changes nothing, a blank answer is refused before any state
 * change, a broker refusal puts the row back into the parked state, and a
 * settled task never reopens. The parked state transition itself keeps its
 * single source in the task service: only a running row parks, a redelivered
 * suspend writeback reports "no transition", a parked row is never settled by
 * a late writeback of its own run, and the stop door stays reachable for an
 * abandoned card. Real slot database, real service doors; fixture rows are
 * self-created and swept by id (shipped tables are never TRUNCATEed).
 */
@SpringBootTest(classes = CoreApplication.class)
@TestPropertySource(properties = {"testpike.scheduling.enabled=false"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AiTaskAnswerFrameDoorTest {

    private static final int STATUS_PENDING = 1;
    private static final int STATUS_AWAITING_ANSWER = 6;
    private static final int STATUS_DONE = 3;
    private static final int STATUS_CANCELLED = 5;

    private static final String LOGIN_REQUIREMENT =
            "Login: the user enters account and password, taps sign in, and lands on the home page";

    @Autowired
    private AiTaskService aiTaskService;

    @Autowired
    private AiTaskAnswerDoor answerDoor;

    @MockitoBean
    private AiGenPublisher aiGenPublisher;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private long taskFloor;
    private long eventFloor;

    @BeforeEach
    void markWatermarks() {
        taskFloor = SharedDbFixtureSweep.maxId(jdbcTemplate, "tp_ai_task");
        eventFloor = SharedDbFixtureSweep.maxId(jdbcTemplate, "tp_ai_task_event");
    }

    @AfterEach
    void sweepRunRows() {
        SharedDbFixtureSweep.deleteSince(jdbcTemplate, "tp_ai_task", taskFloor);
        SharedDbFixtureSweep.deleteSince(jdbcTemplate, "tp_ai_task_event", eventFloor);
    }

    private long runningTask() {
        long id = aiTaskService.create(new AiTaskCreateInput(10L, 5L, 1, LOGIN_REQUIREMENT, null));
        aiTaskService.markRunning(id);
        return id;
    }

    private long parkedTask() {
        long id = runningTask();
        assertTrue(aiTaskService.parkForAnswer(id));
        assertEquals(STATUS_AWAITING_ANSWER, aiTaskService.get(id).status());
        return id;
    }

    private List<String> answerFrames(long taskId) {
        return jdbcTemplate.queryForList(
                "SELECT detail FROM tp_ai_task_event WHERE job_kind = ? AND job_ref = ? "
                        + "AND summary = ? ORDER BY id",
                String.class,
                AiTaskAnswerDoor.JOB_KIND_STEPS_GEN, String.valueOf(taskId),
                AiTaskAnswerDoor.ANSWER_KIND);
    }

    @Test
    void answerResumesParkedTaskAndBooksTheFrameOnce() {
        long id = parkedTask();

        assertTrue(answerDoor.submit(id, "  last month  "));
        assertEquals(STATUS_PENDING, aiTaskService.get(id).status());

        List<String> frames = answerFrames(id);
        assertEquals(1, frames.size());
        assertTrue(frames.get(0).contains("\"kind\":\"clarify-answer\""));
        assertTrue(frames.get(0).contains("\"answer\":\"last month\""));
    }

    @Test
    void replayOfTheSameAnswerChangesNothing() {
        long id = parkedTask();
        assertTrue(answerDoor.submit(id, "last month"));

        assertFalse(answerDoor.submit(id, "last month"));
        assertEquals(STATUS_PENDING, aiTaskService.get(id).status());
        assertEquals(1, answerFrames(id).size());
    }

    @Test
    void blankAnswerIsRefusedBeforeAnyStateChange() {
        long id = parkedTask();

        ServiceException rejected = assertThrows(ServiceException.class,
                () -> answerDoor.submit(id, "   "));
        assertEquals(BizErrorCode.VALIDATION_ERROR, rejected.getCode());
        assertEquals(STATUS_AWAITING_ANSWER, aiTaskService.get(id).status());
        assertEquals(0, answerFrames(id).size());
    }

    @Test
    void settledTaskRejectsTheAnswerWithoutBookingAFrame() {
        long id = runningTask();
        aiTaskService.markDone(id, null);

        ServiceException rejected = assertThrows(ServiceException.class,
                () -> answerDoor.submit(id, "last month"));
        assertEquals(BizErrorCode.STATE_MACHINE_REJECT, rejected.getCode());
        assertEquals(0, answerFrames(id).size());
    }

    @Test
    void operatorAnswerRepublishesTheResumedRunWithAFreshSequence() {
        long id = parkedTask();
        int sequenceBefore = aiTaskService.get(id).retryCnt();

        assertTrue(answerDoor.submit(id, "Use the SMS code path"));

        ArgumentCaptor<AiGenMessage> captor = ArgumentCaptor.forClass(AiGenMessage.class);
        verify(aiGenPublisher, times(1)).publish(captor.capture());
        AiGenMessage message = captor.getValue();
        assertEquals(id, message.taskId(), "the resumed run keeps its task row");
        assertEquals(10L, message.projectId(), "the message carries the task's project slice");
        assertEquals(5L, message.operatorId(), "the message carries the asking operator");
        assertEquals(LOGIN_REQUIREMENT, message.requirementText(),
                "the resumed round still needs the original requirement text");
        assertEquals(sequenceBefore + 1, message.genSeq(),
                "a resumed round must not reuse the parked round's dedup sequence");

        // A replay changes nothing and must not republish the run.
        assertFalse(answerDoor.submit(id, "Use the SMS code path"));
        verify(aiGenPublisher, times(1)).publish(any(AiGenMessage.class));
    }

    @Test
    void publishFailureRestoresTheParkInsteadOfStrandingTheResumedRow() {
        long id = parkedTask();
        doThrow(new IllegalStateException("broker down"))
                .when(aiGenPublisher).publish(any(AiGenMessage.class));

        assertThrows(IllegalStateException.class,
                () -> answerDoor.submit(id, "Use the SMS code path"));

        assertEquals(STATUS_AWAITING_ANSWER, aiTaskService.get(id).status(),
                "a run that never reached the queue must stay parked and answerable");
    }

    @Test
    void parkingRunningTaskWaitsForAnswerAndOneAnswerResumesIt() {
        long id = runningTask();

        assertTrue(aiTaskService.parkForAnswer(id));
        assertEquals(STATUS_AWAITING_ANSWER, aiTaskService.get(id).status());

        assertTrue(aiTaskService.resumeFromParked(id));
        assertEquals(STATUS_PENDING, aiTaskService.get(id).status());

        // Replay of the same answer after resumption: no transition, no error.
        assertFalse(aiTaskService.resumeFromParked(id));
        assertEquals(STATUS_PENDING, aiTaskService.get(id).status());
    }

    @Test
    void parkingIsIdempotentOnRedeliveryButRejectsLiveQueueRows() {
        long id = parkedTask();
        // A redelivered suspend writeback finds the row already parked.
        assertFalse(aiTaskService.parkForAnswer(id));
        assertEquals(STATUS_AWAITING_ANSWER, aiTaskService.get(id).status());

        long queued = aiTaskService.create(new AiTaskCreateInput(10L, 5L, 1,
                "Search: a keyword returns the matching products", null));
        ServiceException rejected = assertThrows(ServiceException.class,
                () -> aiTaskService.parkForAnswer(queued));
        assertEquals(BizErrorCode.STATE_MACHINE_REJECT, rejected.getCode());
        assertEquals(STATUS_PENDING, aiTaskService.get(queued).status());
    }

    @Test
    void parkedTaskIsNotSettledByLateWritebacks() {
        long id = parkedTask();

        // The parked run's late writeback must not settle the row while the
        // operator still owes an answer, and the stop door stays reachable.
        assertThrows(ServiceException.class, () -> aiTaskService.markDone(id, null));
        assertThrows(ServiceException.class,
                () -> aiTaskService.markFailed(id, "MODEL_TIMEOUT",
                        "The model returned nothing within its window"));
        assertEquals(STATUS_AWAITING_ANSWER, aiTaskService.get(id).status());

        aiTaskService.cancelTask(id);
        assertEquals(STATUS_CANCELLED, aiTaskService.get(id).status());
    }

    @Test
    void settledTaskNeverReopensThroughTheResumeDoor() {
        long id = runningTask();
        aiTaskService.markDone(id, null);

        ServiceException rejected = assertThrows(ServiceException.class,
                () -> aiTaskService.resumeFromParked(id));
        assertEquals(BizErrorCode.STATE_MACHINE_REJECT, rejected.getCode());
        AiTaskInfo task = aiTaskService.get(id);
        assertEquals(STATUS_DONE, task.status());
    }
}
