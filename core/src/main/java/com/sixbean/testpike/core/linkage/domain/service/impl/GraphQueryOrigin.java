package com.sixbean.testpike.core.linkage.domain.service.impl;

/**
 * Origin facts for one graph query: the project that owns the requested row
 * (resolved from the row itself) and, for a defect origin, the case anchor the
 * defect was filed against. Internal to the kernel's package; a top-level
 * record per the no-nested-type rule.
 */
record GraphQueryOrigin(long projectId, Long defectCaseId, long objectId) {
}
