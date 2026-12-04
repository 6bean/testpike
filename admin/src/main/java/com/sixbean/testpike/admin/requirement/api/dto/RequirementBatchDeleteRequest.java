package com.sixbean.testpike.admin.requirement.api.dto;

import java.util.List;

/**
 * Batch delete request for requirement points of one project. The project id
 * pins the write scope so a mixed-project selection is refused per item by the
 * core service instead of being touched silently.
 */
public record RequirementBatchDeleteRequest(long projectId, List<Long> ids, String remark) {
}
