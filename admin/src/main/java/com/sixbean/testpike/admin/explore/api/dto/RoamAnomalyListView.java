package com.sixbean.testpike.admin.explore.api.dto;

import java.util.List;

/**
 * Admin-side mirror of the core roam close-list windowed answer (API
 * contract mirror rule: the bridge decodes exactly what the core read
 * door emits — newest rows plus the honest full count).
 *
 * @param rows  the newest anomalies of the run, oldest first inside the window
 * @param total full row count of the run before the window was applied
 * @param listCap window cap actually served
 */
public record RoamAnomalyListView(List<RoamAnomalyRowView> rows,
                                  int total,
                                  int listCap) {
}
