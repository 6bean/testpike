package com.sixbean.testpike.admin.quality.api.dto;

import java.util.List;

/**
 * Read-only roll-up of the AI pipeline quality accounts for one scope.
 *
 * @param projectId scope answered; {@code null} means the whole platform
 * @param month billing month used by the cost and latency accounts (ISO {@code yyyy-MM})
 * @param accounts every quality account row, always all of them, in stable order
 */
public record QualityPipelineOverview(Long projectId,
                                      String month,
                                      List<QualityPipelineAccount> accounts) {
}
