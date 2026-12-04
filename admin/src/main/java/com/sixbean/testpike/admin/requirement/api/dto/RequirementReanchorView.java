package com.sixbean.testpike.admin.requirement.api.dto;

import java.util.List;

/**
 * One source-anchor reattachment attempt, forwarded from the core service.
 * {@code detail} is the operator-facing sentence: for a miss it names what was
 * compared and where the recovery path is, for a hit it names the strategy that
 * located the chunk.
 */
public record RequirementReanchorView(long requirementId, Long targetDocumentId, String status,
                                      String strategy, List<Long> chunkIds, Long previousDocumentId,
                                      String detail) {
}
