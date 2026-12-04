package com.sixbean.testpike.core.explore.api.dto;

import java.util.List;

/**
 * Windowed answer of the roam close list read door. The screen shows at
 * most the newest {@code listCap} rows while {@code total} carries the
 * honest full count of anomalies booked by the run, so a long roam can
 * never flood the close list and the operator still sees how many rows
 * the window left out (display-scale contract, same posture as the
 * unified-graph per-facet paging).
 *
 * @param rows  the newest anomalies of the run, oldest first inside the window
 * @param total full row count of the run before the window was applied
 * @param listCap window cap actually served (hot-updatable key value)
 */
public record RoamAnomalyListView(List<RoamAnomalyRowView> rows,
                                  int total,
                                  int listCap) {
}
