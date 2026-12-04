package com.sixbean.testpike.aiservice.gen.domain.component;

import com.sixbean.testpike.aiservice.taskstream.domain.component.TaskProcessEventStore;

/**
 * Process trail of one adaptive round batch. Every frame lands through the
 * single shared event door ({@link TaskProcessEventStore}, table
 * tp_ai_task_event), so the existing tail viewer, its cursor replay and the
 * revisit history work without a second channel: the keys mirror the reader
 * window exactly — {@code job_kind} is the frozen literal {@link #JOB_KIND},
 * {@code job_ref} and {@code run_token} are both the task id, and the cursor
 * is the row id the store hands back.
 *
 * <p>Frames land per round, not at batch end, so an in-flight batch is
 * visible while it runs; the closing frame always names the terminal reason,
 * so a finished run never ends without saying why. A missing door (legacy
 * wiring without the seam) is a silent no-op and the store itself swallows
 * write outages — progress bookkeeping never fails the batch.
 */
public class AdaptiveRoundTrail {

    /** Reader kind of the run: the shared tail door of the AI generate page
     *  reads exactly this frozen literal ({@code steps-gen}), so adaptive
     *  frames land on the same face a single generation replays — one reader,
     *  one mapping (R40). */
    public static final String JOB_KIND = GenClarifyResume.JOB_KIND;

    private final TaskProcessEventStore store;

    public AdaptiveRoundTrail(TaskProcessEventStore store) {
        this.store = store;
    }

    /** Opening frame: the batch shape the run was started with. */
    public void batchOpened(long taskId, String targetType, int maxRounds) {
        record(taskId, "step", "Adaptive round batch opened target=" + targetType
                + " maxRounds=" + maxRounds);
    }

    /** One frame per executed round, carrying its class and coverage delta. */
    public void roundLanded(long taskId, AdaptiveRoundEvent event) {
        record(taskId, "step", "Round " + event.roundNo() + " answered class="
                + event.classification() + " covered=" + event.coveredCount()
                + " uncovered=" + event.uncovered().size());
    }

    /** Closing frame: the terminal reason is always named. */
    public void batchClosed(long taskId, AdaptiveRoundOutcome outcome) {
        record(taskId, "step", "Adaptive round batch closed reason="
                + outcome.stopReason() + " rounds=" + outcome.events().size()
                + " flatRounds=" + outcome.flatRounds());
    }

    private void record(long taskId, String level, String summary) {
        if (store == null) {
            return;
        }
        store.record(JOB_KIND, String.valueOf(taskId), String.valueOf(taskId), level, summary, null);
    }
}
