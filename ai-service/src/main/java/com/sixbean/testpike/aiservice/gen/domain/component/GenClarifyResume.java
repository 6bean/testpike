package com.sixbean.testpike.aiservice.gen.domain.component;

import com.sixbean.testpike.aiservice.taskstream.domain.component.TaskProcessEvent;
import com.sixbean.testpike.aiservice.taskstream.domain.component.TaskProcessEventStore;
import com.sixbean.testpike.aiservice.tool.domain.component.ClarifyAskBridge;

import java.util.List;

/**
 * Read side of the clarification round-trip: decides whether a generation run
 * is being resumed from a parked question and, when it is, hands back the
 * directive line the stage-1 prompt carries. The judgement is made purely from
 * the process frames the run itself landed (ask and answer kinds owned by
 * {@link ClarifyAskBridge}); nothing is guessed from the requirement text and
 * no second frame reader is introduced.
 *
 * <p>Ordering rule: a run is resumed only when the newest answer frame lands
 * after the newest ask frame. A later ask that is still unanswered keeps the
 * run parked, so a redelivered message never continues on an older answer.
 */
public final class GenClarifyResume {

    /** Job kind of the generation process stream (frozen ledger literal). */
    static final String JOB_KIND = "steps-gen";

    /** Frames read per check; a single run's ask/answer pair is far below this. */
    static final int FRAME_LIMIT = 200;

    private GenClarifyResume() {
    }

    /**
     * Directive appended to the stage-1 requirement block, or empty when the
     * run must start fresh.
     */
    public static String directive(TaskProcessEventStore store, long taskId) {
        return directiveOf(framesOf(store, taskId));
    }

    /**
     * Requirement block the stage-1 prompt carries: the operator's own text,
     * plus the resume directive when this run continues from a parked question.
     * A fresh run gets the legacy bytes back unchanged.
     */
    public static String promptRequirement(TaskProcessEventStore store, long taskId,
                                           String requirementText) {
        String base = requirementText == null ? "" : requirementText;
        return promptRequirement(base, framesOf(store, taskId));
    }

    /** Pure form of the requirement-block composition, testable without a database. */
    public static String promptRequirement(String requirementText, List<TaskProcessEvent> frames) {
        String base = requirementText == null ? "" : requirementText;
        return base + directiveOf(frames);
    }

    private static List<TaskProcessEvent> framesOf(TaskProcessEventStore store, long taskId) {
        if (store == null) {
            return List.of();
        }
        String ref = String.valueOf(taskId);
        return store.fetchSince(JOB_KIND, ref, ref, 0L, FRAME_LIMIT);
    }

    /**
     * Pure form of the judgement, so the ordering rule is testable without a
     * database: last ask cursor versus last readable answer cursor.
     */
    public static String directiveOf(List<TaskProcessEvent> frames) {
        return ClarifyAskBridge.resumeDirectiveOf(frames);
    }
}
