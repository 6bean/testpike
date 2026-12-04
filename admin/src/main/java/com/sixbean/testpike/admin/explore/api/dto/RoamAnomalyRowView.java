package com.sixbean.testpike.admin.explore.api.dto;

/**
 * One anomaly row of a roam run for the operator-facing close list. Rows
 * pass through from the core ledger unchanged (status included), so the
 * screen can keep drafted/converted rows visible without a second model.
 */
public record RoamAnomalyRowView(long id, String anomalyKind, String pageUrl,
                                 String status, String evidenceDigest,
                                 String createdAt) {
}
