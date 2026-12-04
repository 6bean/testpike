package com.sixbean.testpike.admin.requirement.api.dto;

/**
 * One item of a batch delete that did not land: {@code messageKey} carries the
 * localization key of the refusal and {@code reason} the sentence fallback.
 */
public record RequirementBatchDeleteFailureView(long id, String reason, String messageKey) {
}
