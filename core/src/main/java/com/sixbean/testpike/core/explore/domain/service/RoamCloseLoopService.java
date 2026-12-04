package com.sixbean.testpike.core.explore.domain.service;

/**
 * Close loop of the autonomous roam agent: turns the anomalies one walk booked
 * on the shared anomaly door into the two operator-facing outcomes — a defect
 * draft on the generic dialog-draft ledger, and a regression case that can be
 * replayed in the case library.
 * <p>Neither half invents a second write path: the draft rides the same door
 * the dialog uses (so the human confirmation gate and the domain chain still
 * own the decision), and the case is created through the case service with a
 * stable roam anchor instead of a generator of its own.
 */
public interface RoamCloseLoopService {

    /**
     * Raise one defect draft per open anomaly of the run and mark those
     * anomalies consumed.
     *
     * @param operatorId the human clicking the action (draft attribution)
     * @param roamRunId  the roam run whose open anomalies are consumed
     * @return how many drafts were created; zero on a replay over a drained pool
     */
    int raiseDefectDrafts(long operatorId, long roamRunId);

    /**
     * Convert one anomaly into a regression case anchored to the roam run.
     *
     * @param operatorId the human clicking the action (case attribution)
     * @param roamRunId  the owning roam run
     * @param anomalyId  the anomaly row to convert
     * @return the case id — the existing one when this anomaly is already on record
     */
    long convertAnomalyToCase(long operatorId, long roamRunId, long anomalyId);

    /**
     * Roam ledger row owning one explore session (the close-list door reads
     * attribution from here instead of trusting a caller-supplied project).
     *
     * @param exploreSessionId the walk session id shown in the explore list
     * @return the run view, or null when the session never became a roam run
     */
    com.sixbean.testpike.core.explore.api.dto.RoamRunInfoView runOfSession(long exploreSessionId);

    /**
     * All anomalies booked by one roam run (open and consumed), oldest first.
     *
     * @param roamRunId the roam run whose anomaly pool is listed
     * @return close-list rows; empty when the run booked nothing
     */
    com.sixbean.testpike.core.explore.api.dto.RoamAnomalyListView
            listAnomalies(long roamRunId);
}
