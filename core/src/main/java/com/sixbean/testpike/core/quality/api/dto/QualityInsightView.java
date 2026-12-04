package com.sixbean.testpike.core.quality.api.dto;

import java.util.List;

/**
 * Trend series and alert rows of the AI pipeline quality read.
 *
 * <p>Trend points only cover accounts whose ledger carries its own time column;
 * accounts decided live (calibration profile) or from a newest-window page
 * (golden verdicts) have no historical series and stay in the snapshot read.
 *
 * @param months number of month buckets answered after clamping
 * @param toMonth newest bucket of the window (ISO yyyy-MM)
 * @param trend month buckets, ordered by month then by stable metric key
 * @param alerts current-month alert rows against existing floor keys
 */
public record QualityInsightView(int months,
                                 String toMonth,
                                 List<QualityTrendPoint> trend,
                                 List<QualityAlertRow> alerts) {
}
