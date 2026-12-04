package com.sixbean.testpike.core.requirement.api.dto;

import java.util.List;

/**
 * Outcome of a batch soft delete: {@code succeeded} lists the ids that moved to
 * the recycle bin, {@code failed} lists the ids that did not and why. A single
 * item failure never rolls back the items already deleted.
 */
public record RequirementBatchDeleteResult(List<Long> succeeded, List<RequirementBatchDeleteFailure> failed) {
}
