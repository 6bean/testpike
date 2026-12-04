package com.sixbean.testpike.admin.explore.api.dto;

import java.util.List;

/**
 * Merged close-list panel for one explore session: the roam ledger row
 * plus the windowed anomaly ledger of that run. {@code anomalyTotal} is
 * the honest full count booked by the run even when the served window is
 * capped, so the screen can show what the window left out. A null run
 * means the session never became a roam run — that is a renderable empty
 * state, not an error.
 */
public record RoamClosePanelView(RoamRunInfoView run, List<RoamAnomalyRowView> anomalies,
                                 int anomalyTotal) {

    /** Empty-panel factory for sessions without a roam ledger row. */
    public static RoamClosePanelView empty() {
        return new RoamClosePanelView(null, List.of(), 0);
    }
}
