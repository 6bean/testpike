package com.sixbean.testpike.admin.explore.infrastructure.remote.client;

import com.sixbean.testpike.admin.explore.api.dto.ExploreCancelView;
import com.sixbean.testpike.admin.explore.api.dto.ExploreCreateInput;
import com.sixbean.testpike.admin.explore.api.dto.ExploreEstimateView;
import com.sixbean.testpike.admin.explore.api.dto.ExploreSessionView;
import com.sixbean.testpike.admin.explore.api.dto.ExploreStepView;
import com.sixbean.testpike.admin.explore.api.dto.ExploreToCasesRequest;
import com.sixbean.testpike.admin.project.api.dto.PageView;

import java.util.List;


public interface ExploreCoreClient {

    
    ExploreSessionView create(long projectId, ExploreCreateInput input, long operatorId);

    
    ExploreEstimateView estimate(long projectId, ExploreCreateInput input);

    
    ExploreSessionView get(long sessionId);

    
    PageView<ExploreSessionView> list(long projectId, int page, int size, String sortBy, String sortDir);

    
    List<ExploreStepView> steps(long sessionId);

    /**
     * Cursor window of the session's process-event tail (R62 A-face). Rows keep
     * the shared shape of the generation/probe tails; the window size and the
     * clamping are core's single source.
     */
    List<com.sixbean.testpike.admin.ai.api.dto.AiTaskEventView> processEvents(
            long sessionId, long cursor, Integer limit);

    /**
     * Aggregated run history of the session's process tail (R67 revisit door):
     * newest run first, riding the shared AiTaskRunView shape already used by
     * the login-state probe trail — no explore-specific aggregation.
     */
    List<com.sixbean.testpike.admin.ai.api.dto.AiTaskRunView> processRuns(
            long sessionId, Integer limit);

    /**
     * Roam ledger row owning one explore session (close list). May be
     * null — the caller renders an empty panel instead of an error.
     */
    com.sixbean.testpike.admin.explore.api.dto.RoamRunInfoView roamRunOfSession(long sessionId);

    /** Windowed close-list answer for one roam run (newest rows + honest total). */
    com.sixbean.testpike.admin.explore.api.dto.RoamAnomalyListView roamAnomalies(long runId);

    /** One defect draft per still-open anomaly of the run; returns the raised count. */
    int raiseRoamDefectDrafts(long runId, long operatorId);

    /** Convert one anomaly of the run into a replayable regression case. */
    long roamAnomalyToCase(long runId, long anomalyId, long operatorId);

    String screenshotUrl(long sessionId, int seq);

    
    List<Long> toCases(long sessionId, ExploreToCasesRequest request, long operatorId);

    /**
     * Core answer door for a session parked on a clarification question. The
     * acknowledgement carries whether this call owns the one dispatch, so a
     * replayed press is reported as a no-op instead of an error.
     */
    com.sixbean.testpike.admin.explore.api.dto.ExploreAnswerAckView submitAnswer(
            long sessionId, com.sixbean.testpike.admin.explore.api.dto.ExploreAnswerInput input,
            long operatorId);

    ExploreCancelView cancelSession(long sessionId);
}
