package com.sixbean.testpike.admin.quality.api.dto;

import java.util.List;

/**
 * Trend series plus alert rows of the quality dashboard read.
 *
 * @param months number of month buckets answered after clamping
 * @param toMonth newest bucket of the window (ISO yyyy-MM)
 * @param trend month buckets in stable order (month, then metric)
 * @param alerts current-month alert rows against existing floor keys
 */
public record QualityInsightOverview(int months,
                                     String toMonth,
                                     List<QualityTrendPoint> trend,
                                     List<QualityAlertEntry> alerts) {
}
