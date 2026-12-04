package com.sixbean.testpike.admin.tags.api.dto;

/**
 * One shipped compliance framework entry with the in-scope cases carrying it.
 *
 * @param tagId     dictionary id of the framework entry, zero when the entry is
 *                  not part of the shipped vocabulary
 * @param name      entry name as it is printed in the legend
 * @param caseCount live cases carrying this entry
 */
public record ComplianceFrameworkBucketView(long tagId, String name, long caseCount) {
}
