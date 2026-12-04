package com.sixbean.testpike.admin.requirement.api.dto;

import java.util.List;

/**
 * Outcome of a batch delete: {@code succeeded} lists the ids that moved to the
 * recycle bin, {@code failed} lists the ids that did not and why.
 */
public record RequirementBatchDeleteView(List<Long> succeeded, List<RequirementBatchDeleteFailureView> failed) {
}
