package com.sixbean.testpike.core.ai.domain.service;

import com.sixbean.testpike.core.ai.api.dto.AiTaskCreateInput;
import com.sixbean.testpike.core.ai.api.dto.AiTaskInfo;


public interface AiTaskService {

    
    long create(AiTaskCreateInput input);

    /**
     * Creates the anchor row of one adaptive multi-round run: a real task row
     * (task_type=3, status=running) whose id binds the run's process frames to
     * a task the shared tail door can replay. Nothing is published to MQ — the
     * adaptive round runs on the caller's own request, the row only carries the
     * anchor and the quota attribution. Adaptive rows stay out of the
     * single-generation panel (its read filters task_type=1), so the panel's
     * stop/retry doors never act on a run they cannot drive.
     */
    long createAdaptiveAnchor(long projectId, long operatorId, String seedScenario);

    
    AiTaskInfo get(long taskId);

    /**
 * Latest single-line generation task of one project :
 * task_type=1 rows not owned by any batch, newest first. Returns null when
 * the project never ran a single generation — the caller shows the honest
 * empty panel instead of a stale local copy. Used by the AI generation page
 * to re-attach a running task after the user leaves and comes back.
 */
    AiTaskInfo findLatestSingle(long projectId);

    /**
 * Live generation markers for a set of requirement points ( recovery
 * batch): queued(1)/running(2) case-generation tasks joined by
 * requirement_id, filtered by the project segment — a cross-project id set
 * simply answers nothing. An empty/null id list answers an empty list
 * without a database round trip.
 */
    java.util.List<com.sixbean.testpike.core.ai.api.dto.AiRequirementLiveInfo>
            liveByRequirements(long projectId, java.util.List<Long> requirementIds);

    /**
 * Cursor window of one script-generation run's process events ( S4
 * segment B): rows of the tp_ai_task_event steps-gen face landed after
 * {@code cursor}, ascending by row id, window clamped 10~1000 with the
 * hot key ai.stream.chunk-size as the default — the same cursor contract
 * the extraction tail rides, served by the shared window door. Read-only
 * observation: an unknown task honestly answers an empty window, and an
 * unreachable ledger door never fails the caller.
 */
    java.util.List<com.sixbean.testpike.core.events.api.dto.TaskEventRow>
            processEvents(long taskId, long cursor, Integer limit);

    
    void markRunning(long taskId);

    
    void markDone(long taskId, Long caseId);

    
    void markFailed(long taskId, String errorCode, String errorMsg);

    /**
     * Stop a live generation task (the process tail drawer's stop door):
     * settles a queued or running task as cancelled (5). A task that
     * already reached done/failed honestly rejects the stop (state machine),
     * a repeated stop is idempotent, an unknown id answers not-found. Once
     * cancelled, every late status writeback of the stopped run is refused,
     * so no result produced after the stop can be attached to the task.
     */
    void cancelTask(long taskId);

    
    void markModel(long taskId, String modelName);

    /**
     * Park a live generation round that stopped on a clarify card: the task
     * waits in the awaiting-answer status (6) instead of settling as done or
     * failed, so the operator can answer and the round resumes from the queue.
     * Only a running row parks; a redelivered suspend writeback finds the row
     * already parked and reports false, any other live or settled state
     * honestly rejects the transition.
     */
    boolean parkForAnswer(long taskId);

    /**
     * Answer door: a parked task returns to the queue (pending) so the
     * generation round resumes with the operator's answer. The transition is
     * idempotent — a replay after the task already resumed reports false — and
     * a settled task honestly rejects it: a stale card never reopens history.
     */
    boolean resumeFromParked(long taskId);

    /**
     * Compensation door of an answer submission: a resumed row that could not
     * be handed back to the generation queue (the broker refused the message)
     * returns to the awaiting-answer state so the operator can submit again.
     * Only the pending state is withdrawn; every other state is left untouched
     * and the answer frame already on the stream stays (the newest answer wins
     * on the next submission).
     */
    boolean restoreAwaitingAnswer(long taskId);


    
    void retry(long taskId);

    
    void pinTemplate(long taskId, Long templateVersionId);
}
