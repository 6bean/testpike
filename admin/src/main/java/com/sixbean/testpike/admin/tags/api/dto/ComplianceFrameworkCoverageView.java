package com.sixbean.testpike.admin.tags.api.dto;

import java.util.List;

/**
 * Compliance framework coverage of one project, mirrored field by field from
 * the core read column so the surface never re-derives the ratio.
 *
 * @param taggedCases   live cases carrying at least one framework tag
 * @param untaggedCases live cases carrying no framework tag
 * @param taggedRate    taggedCases / (taggedCases + untaggedCases), three decimals
 * @param entries       every shipped framework entry, zero-filled
 */
public record ComplianceFrameworkCoverageView(long taggedCases, long untaggedCases, double taggedRate,
                                              List<ComplianceFrameworkBucketView> entries) {
}
