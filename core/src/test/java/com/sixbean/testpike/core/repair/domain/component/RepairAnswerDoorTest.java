package com.sixbean.testpike.core.repair.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.common.clientobject.PageResult;
import com.sixbean.testpike.core.events.api.dto.CaseEventMessage;
import com.sixbean.testpike.core.events.domain.service.CaseEventPublisher;
import com.sixbean.testpike.core.repair.api.dto.ScriptRepairItem;
import com.sixbean.testpike.core.repair.domain.service.ScriptRepairService;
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
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Answer door of the script-repair face. One answered card books exactly one
 * answer frame on the repair process stream (same partition and run token as
 * the ask) and re-publishes the failure event with its own resume action
 * marker, so the consumer's per-task dedup slot of the original failure does
 * not swallow the resume. A blank answer and a case with no repair row are
 * both refused before any write. The frame lands in the real slot database and
 * is swept by its job reference; the ledger read and the publisher are stubbed
 * at the component boundary.
 */
@SpringBootTest(classes = CoreApplication.class)
@TestPropertySource(properties = {"testpike.scheduling.enabled=false"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RepairAnswerDoorTest {

    private static final long CASE_ID = 991001L;
    private static final long PROJECT_ID = 661001L;
    private static final long SOURCE_TASK_ID = 771001L;
    private static final int ROUND = 2;
    private static final long OPERATOR_ID = 42L;

    private static final String LOGIN_ANSWER = "Repair one more round";

    @Autowired
    private RepairAnswerDoor door;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private ScriptRepairService scriptRepairService;

    @MockitoBean
    private CaseEventPublisher caseEventPublisher;

    @BeforeEach
    void sweepBefore() {
        sweep();
    }

    @AfterEach
    void sweepAfter() {
        org.springframework.context.i18n.LocaleContextHolder.resetLocaleContext();
        sweep();
    }

    private void sweep() {
        jdbcTemplate.update("DELETE FROM tp_ai_task_event WHERE job_kind = ? AND job_ref = ?",
                RepairAnswerDoor.JOB_KIND_STEPS_REPAIR, String.valueOf(CASE_ID));
    }

    @Test
    void booksOneAnswerFrameAndRepublishesTheResume() {
        when(scriptRepairService.list(null, CASE_ID, 1, 1))
                .thenReturn(new PageResult<>(List.of(latestRow()), 1));

        assertTrue(door.submit(CASE_ID, "  " + LOGIN_ANSWER + "  ", OPERATOR_ID));

        List<Map<String, Object>> frames = jdbcTemplate.queryForList(
                "SELECT run_token, level, summary, detail FROM tp_ai_task_event"
                        + " WHERE job_kind = ? AND job_ref = ?",
                RepairAnswerDoor.JOB_KIND_STEPS_REPAIR, String.valueOf(CASE_ID));
        assertEquals(1, frames.size(), "one answer books exactly one frame");
        assertEquals("repair:" + SOURCE_TASK_ID + ":" + ROUND, frames.get(0).get("run_token"),
                "frame stays on the ask's run token");
        assertEquals("step", frames.get(0).get("level"));
        assertEquals(RepairAnswerDoor.ANSWER_KIND, frames.get(0).get("summary"),
                "summary carries the shared answer marker the face folds on");
        String detail = String.valueOf(frames.get(0).get("detail"));
        assertTrue(detail.contains(RepairAnswerDoor.ANSWER_KIND), "frame kind is the answer kind");
        assertTrue(detail.contains(LOGIN_ANSWER), "frame detail carries the answer text");

        ArgumentCaptor<CaseEventMessage> captor = ArgumentCaptor.forClass(CaseEventMessage.class);
        verify(caseEventPublisher).publish(captor.capture());
        CaseEventMessage resume = captor.getValue();
        assertEquals("EXEC_TASK_FAILED", resume.eventType(), "resume rides the failure route");
        assertEquals(RepairAnswerDoor.RESUME_ACTION_PREFIX + ROUND, resume.action(),
                "resume carries its own dedup marker");
        assertEquals(CASE_ID, resume.caseId());
        assertEquals(PROJECT_ID, resume.projectId());
        assertEquals(SOURCE_TASK_ID, resume.execTaskId(), "resume targets the failed execution");
        assertEquals(OPERATOR_ID, resume.operatorId());
    }

    @Test
    void resumeCarriesTheAnsweringRequestLocale() {
        when(scriptRepairService.list(null, CASE_ID, 1, 1))
                .thenReturn(new PageResult<>(List.of(latestRow()), 1));
        org.springframework.context.i18n.LocaleContextHolder.setLocale(java.util.Locale.US);

        assertTrue(door.submit(CASE_ID, LOGIN_ANSWER, OPERATOR_ID));

        ArgumentCaptor<CaseEventMessage> captor = ArgumentCaptor.forClass(CaseEventMessage.class);
        verify(caseEventPublisher).publish(captor.capture());
        assertEquals("en-US", captor.getValue().locale(),
                "the resumed round must speak the answering request's language");
    }

    @Test
    void refusesABlankAnswerBeforeAnyWrite() {
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> door.submit(CASE_ID, "   ", OPERATOR_ID));
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
        assertTrue(refusal.getMessage().contains("repair question card"),
                "refusal names where the answer is entered");
        assertEquals(0L, frameCount(), "no frame on a refused answer");
        verify(caseEventPublisher, never()).publish(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void refusesACaseWithoutRepairRecord() {
        when(scriptRepairService.list(null, CASE_ID, 1, 1))
                .thenReturn(new PageResult<>(List.of(), 0));

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> door.submit(CASE_ID, LOGIN_ANSWER, OPERATOR_ID));
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
        assertTrue(refusal.getMessage().contains("case detail page"),
                "refusal names the entry that starts a repair");
        assertEquals(0L, frameCount());
        verify(caseEventPublisher, never()).publish(org.mockito.ArgumentMatchers.any());
    }

    private long frameCount() {
        Long count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_ai_task_event WHERE job_kind = ? AND job_ref = ?",
                Long.class, RepairAnswerDoor.JOB_KIND_STEPS_REPAIR, String.valueOf(CASE_ID));
        return count == null ? 0L : count;
    }

    private static ScriptRepairItem latestRow() {
        return new ScriptRepairItem(1L, PROJECT_ID, CASE_ID, SOURCE_TASK_ID, null, ROUND,
                "proposal", 2, "not passed", "trial did not pass", "2026-12-03T03:00:00");
    }
}
