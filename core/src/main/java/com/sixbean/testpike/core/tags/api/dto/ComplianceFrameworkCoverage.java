package com.sixbean.testpike.core.tags.api.dto;

import java.util.List;

/**
 * Compliance framework coverage of one project, read from the tag link ledger.
 *
 * <p>Cases without any compliance framework tag are reported as an explicit
 * untagged bucket: the remainder is never folded into a framework entry, and a
 * project with no live cases reports zero for every field instead of guessing.
 *
 * @param taggedCases   live cases carrying at least one framework tag
 * @param untaggedCases live cases carrying no framework tag
 * @param taggedRate    taggedCases ÷ (taggedCases + untaggedCases), rounded to 3 decimals
 * @param entries       every shipped framework entry, ordered by dictionary id, zero-filled
 */
public record ComplianceFrameworkCoverage(long taggedCases, long untaggedCases, double taggedRate,
                                          List<ComplianceFrameworkBucket> entries) {
}
