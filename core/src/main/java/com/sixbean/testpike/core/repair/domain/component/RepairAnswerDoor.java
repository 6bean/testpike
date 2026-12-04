package com.sixbean.testpike.core.repair.domain.component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.events.api.dto.CaseEventMessage;
import com.sixbean.testpike.core.events.api.dto.CaseEventType;
import com.sixbean.testpike.core.events.domain.component.TaskEventWriter;
import com.sixbean.testpike.core.events.domain.service.CaseEventPublisher;
import com.sixbean.testpike.core.repair.api.dto.ScriptRepairItem;
import com.sixbean.testpike.core.repair.domain.service.ScriptRepairService;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Answer door of the script-repair face: an operator answered the
 * clarification card a repair exit landed, and the answer has to reach the
 * loop that parked on it.
 *
 * <p>Two writes, in this order: the answer frame on the same process stream
 * (kind {@code clarify-answer}, the ask card's own partition and run token),
 * then the failure event on the same routing key the original failure used, so
 * the repair loop consumes it through the existing consumer. The resume
 * message carries its own {@code repair-answer:<round>} action marker: the
 * consumer dedups on the execution task id, so a resume sent with the bare
 * failure shape would be dropped as a duplicate of the original failure.
 *
 * <p>The round is taken from the newest ledger row of the case, which is the
 * row the cancelled decider wrote before it asked — no counter is recomputed
 * here, so a resume can never silently restart the round bookkeeping.
 */
@Component
public class RepairAnswerDoor {

    /** Process-stream partition of the script-repair face (writer-side literal). */
    public static final String JOB_KIND_STEPS_REPAIR = "steps-repair";

    /** Machine kind of an answer frame, shared with the ask card contract. */
    public static final String ANSWER_KIND = "clarify-answer";

    /** Resume marker prefixed onto the event action, suffixed with the round. */
    public static final String RESUME_ACTION_PREFIX = "repair-answer:";

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final ScriptRepairService scriptRepairService;
    private final TaskEventWriter taskEvents;
    private final CaseEventPublisher caseEventPublisher;

    public RepairAnswerDoor(ScriptRepairService scriptRepairService, TaskEventWriter taskEvents,
                            CaseEventPublisher caseEventPublisher) {
        this.scriptRepairService = scriptRepairService;
        this.taskEvents = taskEvents;
        this.caseEventPublisher = caseEventPublisher;
    }

    /**
     * Books the operator's answer and triggers the resumed repair round.
     *
     * @return true when the answer was booked and the resume was published
     */
    public boolean submit(long caseId, String answer, Long operatorId) {
        String text = answer == null ? "" : answer.strip();
        if (text.isEmpty()) {
            throw new ServiceException("The answer is empty: pick one option in the repair question"
                    + " card on the case detail page, then submit again.",
                    BizErrorCode.VALIDATION_ERROR);
        }
        ScriptRepairItem latest = latestOf(caseId);
        if (latest == null || latest.sourceTaskId() == null || latest.round() == null) {
            throw new ServiceException("Case " + caseId + " has no repair record to answer. Open"
                    + " the case detail page, start a script repair from its repair panel, and"
                    + " answer the question card that the repair exits with.",
                    BizErrorCode.VALIDATION_ERROR);
        }
        String runToken = "repair:" + latest.sourceTaskId() + ":" + latest.round();
        // The frame token is the shared answer marker (gen and explore faces
        // write the same one); the chosen option rides the detail so the face
        // that folds the stream clears its card by the single contract.
        taskEvents.step(JOB_KIND_STEPS_REPAIR, String.valueOf(caseId), runToken, ANSWER_KIND,
                detailOf(text));
        republish(latest, caseId, operatorId);
        return true;
    }

    /** Newest ledger row of the case; the ask the operator answered sits on it. */
    private ScriptRepairItem latestOf(long caseId) {
        List<ScriptRepairItem> rows = scriptRepairService.list(null, caseId, 1, 1).list();
        return rows.isEmpty() ? null : rows.get(0);
    }

    /**
     * Re-publishes the failure event on the repair routing key. The action
     * marker keeps the resume out of the original failure's dedup slot.
     */
    private void republish(ScriptRepairItem latest, long caseId, Long operatorId) {
        caseEventPublisher.publish(new CaseEventMessage(
                CaseEventType.EXEC_TASK_FAILED.name(), caseId, latest.projectId(), operatorId,
                RESUME_ACTION_PREFIX + latest.round(), null, null, null, null,
                System.currentTimeMillis(), null, latest.sourceTaskId(), null, null, null,
                null, null,
                com.sixbean.testpike.common.config.XLocaleResolver.currentTag()));
    }

    /** Frame detail the resumed round reads back (kind plus answer text). */
    private static String detailOf(String answer) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("kind", ANSWER_KIND);
        detail.put("answer", answer);
        try {
            return MAPPER.writeValueAsString(detail);
        } catch (JsonProcessingException unreadable) {
            throw new IllegalStateException("answer frame detail unreadable", unreadable);
        }
    }
}
