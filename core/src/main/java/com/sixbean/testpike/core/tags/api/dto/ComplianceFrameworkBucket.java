package com.sixbean.testpike.core.tags.api.dto;

/**
 * One compliance framework entry with the number of in-scope cases it labels.
 *
 * <p>Entries come from the shipped vocabulary, so an entry nobody used yet is
 * still reported with a zero count instead of disappearing from the legend.
 */
public record ComplianceFrameworkBucket(long tagId, String name, long caseCount) {
}
