package com.sixbean.testpike.core.requirement.api.dto;

/**
 * Batch soft-delete request for requirement points. Project id pins the
 * permission scope: rows of another project are reported per item and never
 * touched. Remark is optional and kept for the caller's audit trace.
 */
public record RequirementBatchDeleteInput(long projectId, java.util.List<Long> ids, String remark) {
}
