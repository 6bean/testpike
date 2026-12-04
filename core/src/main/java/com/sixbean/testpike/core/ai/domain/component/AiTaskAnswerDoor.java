package com.sixbean.testpike.core.ai.domain.component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.mq.AiGenMessage;
import com.sixbean.testpike.core.ai.api.dto.AiTaskInfo;
import com.sixbean.testpike.core.ai.domain.service.AiTaskService;
import com.sixbean.testpike.core.events.domain.service.AiGenPublisher;
import com.sixbean.testpike.core.events.domain.component.TaskEventWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Answer door of a generation run parked on a clarification card. The parked
 * state transition keeps its single source in {@link AiTaskService}
 * (compare-and-set, replay safe); this component adds the answer frame the
 * resumed round reads back and re-publishes the generation message so the run
 * actually continues. Both steps are ordered: the frame lands first (the
 * resumed round cannot start without seeing the answer), the message second;
 * when either write fails the row returns to the parked state, so a submission
 * can never strand the task in a queue with no run behind it.
 */
@Component
public class AiTaskAnswerDoor {

    /** Job kind of the generation process stream the ask card landed on. */
    public static final String JOB_KIND_STEPS_GEN = "steps-gen";

    /** Machine kind of an answer frame, shared with the ask card contract. */
    public static final String ANSWER_KIND = "clarify-answer";

    private static final Logger log = LoggerFactory.getLogger(AiTaskAnswerDoor.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final AiTaskService aiTaskService;
    private final TaskEventWriter taskEvents;
    private final AiGenPublisher aiGenPublisher;

    public AiTaskAnswerDoor(AiTaskService aiTaskService, TaskEventWriter taskEvents,
                            AiGenPublisher aiGenPublisher) {
        this.aiTaskService = aiTaskService;
        this.taskEvents = taskEvents;
        this.aiGenPublisher = aiGenPublisher;
    }

    /**
     * Submits the operator's answer to a task parked on a question card.
     *
     * @return true when this submission resumed the parked run; false when the
     * same answer was already applied (a replay changes nothing)
     */
    public boolean submit(long taskId, String answer) {
        String text = answer == null ? "" : answer.strip();
        if (text.isEmpty()) {
            throw new ServiceException("The answer is empty: pick one option or type an "
                    + "answer in the question card, then submit again (the question card in AI chat).",
                    BizErrorCode.VALIDATION_ERROR);
        }
        if (!aiTaskService.resumeFromParked(taskId)) {
            return false;
        }
        try {
            taskEvents.step(JOB_KIND_STEPS_GEN, String.valueOf(taskId), String.valueOf(taskId),
                    ANSWER_KIND, detailOf(taskId, text));
            republish(taskId);
        } catch (RuntimeException bookingFailure) {
            // The resumed round reads the answer from the frame and is started
            // by the message: resuming without either would leave a queued row
            // no run will ever pick up, so the park is restored and the
            // submission fails honestly.
            aiTaskService.restoreAwaitingAnswer(taskId);
            log.warn("answer handoff failed, task re-parked taskId={}: {}",
                    taskId, bookingFailure.getMessage());
            throw bookingFailure;
        }
        return true;
    }

    /** Re-publishes the resumed run with the fresh retry sequence as its dedup key. */
    private void republish(long taskId) {
        AiTaskInfo task = aiTaskService.get(taskId);
        if (task == null) {
            throw new IllegalStateException("resumed task row is unreadable: " + taskId);
        }
        aiGenPublisher.publish(new AiGenMessage(taskId, task.projectId(), task.operatorId(),
                task.taskType(), task.requirementText(), task.requirementId(), task.caseId(),
                task.retryCnt(), LocaleContextHolder.getLocale().toLanguageTag()));
    }

    /** Frame detail the resumed round reads back (kind plus answer text). */
    private static String detailOf(long taskId, String answer) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("kind", ANSWER_KIND);
        detail.put("answer", answer);
        try {
            return MAPPER.writeValueAsString(detail);
        } catch (JsonProcessingException unreadable) {
            throw new IllegalStateException("answer frame detail unreadable for task " + taskId,
                    unreadable);
        }
    }
}
