package com.sixbean.testpike.admin.judge.api.dto;

import java.util.List;

/**
 * Wire shape of the admin to ai-service variant-expansion submit call. Mirrors
 * the inbound body with the authenticated operator appended, which is the only
 * field the bridge is allowed to add — strategy resolution, model legs and the
 * publication of produced rows are decided inside ai-service.
 */
public record VariantExpandRequestBody(Long projectId, String sourceType, String setName,
                                       Long requirementId, List<String> strategies,
                                       Integer count, Long operatorId) {
}
