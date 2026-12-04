package com.sixbean.testpike.core.explore.api.dto;

/**
 * One anomaly of a roam run for the operator-facing close list. The digest is
 * a readable excerpt of the booked evidence (the raw payload stays on the
 * ledger); the status tells which close-loop step already consumed the row,
 * so the screen can keep drafted/converted rows visible without re-raising.
 */
public record RoamAnomalyRowView(long id, String anomalyKind, String pageUrl,
                                 String status, String evidenceDigest,
                                 String createdAt) {
}
