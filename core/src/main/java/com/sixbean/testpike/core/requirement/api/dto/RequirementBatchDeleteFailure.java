package com.sixbean.testpike.core.requirement.api.dto;

/**
 * One item of a batch delete that did not land. {@code messageKey} carries the
 * localization key of the refusal (null when the refusal came from an
 * unlocalized legacy path); {@code reason} is the human sentence fallback.
 */
public record RequirementBatchDeleteFailure(long id, String reason, String messageKey) {
}
