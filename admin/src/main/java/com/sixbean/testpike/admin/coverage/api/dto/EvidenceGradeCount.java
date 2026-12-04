package com.sixbean.testpike.admin.coverage.api.dto;

/**
 * Mirror of the core coverage grade count row consumed over the Feign bridge.
 * Field names must stay identical to the core DTO so the JSON payload maps
 * without a custom decoder.
 */
public record EvidenceGradeCount(int grade, long caseCount) {
}
