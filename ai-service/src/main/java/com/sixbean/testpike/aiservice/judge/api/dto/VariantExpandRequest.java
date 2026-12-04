package com.sixbean.testpike.aiservice.judge.api.dto;

import java.util.List;

/**
 * Submit payload of the variant-expansion door: {@code sourceType} selects
 * the seed material — "evalset" expands the hand-authored rows of one
 * evaluation set, "requirement" expands one requirement point — and the
 * requested {@code strategies} (codes registered in
 * judge/variant-strategy-catalog.json) are applied round-robin until
 * {@code count} rows are planned. The target set is always {@code setName};
 * produced rows carry source "ai-generated" plus one shared generation-batch
 * id so an exact-batch rollback can remove precisely this run.
 */
public record VariantExpandRequest(Long projectId, String sourceType, String setName,
                                   Long requirementId, List<String> strategies,
                                   Integer count, Long operatorId) {
}
