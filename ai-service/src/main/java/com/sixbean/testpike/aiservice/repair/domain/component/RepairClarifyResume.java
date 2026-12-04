package com.sixbean.testpike.aiservice.repair.domain.component;

import com.sixbean.testpike.aiservice.taskstream.domain.component.TaskProcessEvent;
import com.sixbean.testpike.aiservice.taskstream.domain.component.TaskProcessEventStore;
import com.sixbean.testpike.aiservice.tool.domain.component.ClarifyAskBridge;

import java.util.List;

/**
 * Read side of the script-repair face's clarification round trip: decides
 * whether a repair round is being resumed from a parked question and, when it
 * is, hands back the directive line the proposal prompt carries. The judgement
 * itself lives in {@link ClarifyAskBridge} (shared with the generation face) so
 * the ask/answer frame semantics never fork; this component owns only the
 * repair partition (job kind, run token, resume action marker).
 *
 * <p>Frames are read across run tokens on purpose: the ask lands on the round
 * the loop booked before it asked, while the answer lands on the round the
 * ledger already advanced to, so a single-token read would never see the pair.
 */
public final class RepairClarifyResume {

    /** Process-stream partition of the script-repair face (frozen ledger literal). */
    public static final String JOB_KIND = "steps-repair";

    /** Resume marker the answer door stamps onto the redelivered failure event. */
    public static final String RESUME_ACTION_PREFIX = "repair-answer:";

    /** Frames read per check; one repair face stays far below this. */
    static final int FRAME_LIMIT = 200;

    private RepairClarifyResume() {
    }

    /** Run token of one repair round, shared with the ask writer. */
    public static String runToken(long sourceTaskId, long round) {
        return "repair:" + sourceTaskId + ":" + round;
    }

    /** Whether the failure event is the answer door's resumed round. */
    public static boolean isResume(String action) {
        return action != null && action.startsWith(RESUME_ACTION_PREFIX);
    }

    /**
     * Directive appended to the proposal prompt, or empty when the face holds
     * no readable answer newer than its newest ask (the round then stays
     * parked instead of starting on a guess).
     */
    public static String directive(TaskProcessEventStore store, long caseId) {
        if (store == null) {
            return "";
        }
        return directiveOf(store.fetchRefTail(JOB_KIND, String.valueOf(caseId), FRAME_LIMIT));
    }

    /** Pure form of the judgement, testable without a database. */
    public static String directiveOf(List<TaskProcessEvent> frames) {
        return ClarifyAskBridge.resumeDirectiveOf(frames);
    }
}
