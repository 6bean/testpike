package com.sixbean.testpike.core.quality.api.dto;

import java.util.List;

/**
 * Platform quality read: what the AI pipeline currently scores on the ledgers it
 * already keeps.
 *
 * <p>Every account is a pure read over an existing ledger, so this view is a
 * restatement and never a second opinion — a disagreement between the dashboard
 * and the page that owns an account is a defect in this read, not a new verdict.
 *
 * @param projectId scope the read was answered for; {@code null} means every
 *        project the caller may see
 * @param month billing month the cost accounts were read for (ISO {@code yyyy-MM})
 * @param accounts one row per quality account, always all of them, in stable order
 */
public record QualityPipelineView(Long projectId, String month, List<QualityAccountRow> accounts) {

    /** Look one account up by its machine key (absent key answers {@code null}). */
    public QualityAccountRow account(String metric) {
        return accounts == null ? null : accounts.stream()
                .filter(row -> row.metric().equals(metric))
                .findFirst()
                .orElse(null);
    }
}
