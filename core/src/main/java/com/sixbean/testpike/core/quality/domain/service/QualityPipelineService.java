package com.sixbean.testpike.core.quality.domain.service;

import com.sixbean.testpike.core.quality.api.dto.QualityInsightView;
import com.sixbean.testpike.core.quality.api.dto.QualityPipelineView;

/**
 * Read-only roll-up of the quality ledgers the AI pipeline already writes.
 *
 * <p>The platform keeps a fidelity ledger, an element anchor ledger, a dialog
 * frame ledger, a judge calibration profile, a golden replay ledger and a cost
 * ledger, but they are readable one page at a time. This service answers the
 * same numbers in a single read so the pipeline can be judged as a whole. It
 * computes no new quality judgement: every rate is the arithmetic of rows the
 * owning feature wrote, and an account whose producing feature is missing is
 * reported as such instead of being shown as zero.
 */
public interface QualityPipelineService {

    /**
     * Aggregate every quality account for one scope.
     *
     * @param projectId restrict to one project; {@code null} answers the whole platform
     * @param month billing month for the cost accounts (ISO {@code yyyy-MM});
     *        blank or {@code null} falls back to the current month
     * @return all account rows in stable order, never a partial list
     */
    QualityPipelineView aggregate(Long projectId, String month);

    /**
     * Month buckets and floor alerts of the same accounts.
     *
     * <p>Only ledgers carrying their own time column join the series; accounts
     * decided live (calibration profile) or from a newest-window page (golden
     * verdicts) have no history and stay in the snapshot read. Alert floors are
     * the config keys and flags the producing features already publish.
     *
     * @param projectId restrict to one project; {@code null} answers the whole platform
     * @param months number of month buckets wanted, clamped into the bounded window
     * @return trend points (month, then metric order) plus current-month alert rows
     */
    QualityInsightView insight(Long projectId, int months);
}
