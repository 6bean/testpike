package com.sixbean.testpike.admin.ai.api.dto;

import java.util.List;

/**
 * One near-duplicate group of a single extraction generation, mirrored from
 * core so the preview can tell the reviewer "these rows look like the same
 * rule" without the client re-clustering anything.
 *
 * @param representativeId    Preview row id of the earliest member.
 * @param representativeTitle Title of that earliest member, as reported.
 * @param memberIds           Preview row ids of every member, earliest first.
 */
public record ExtractionMergeGroupView(long representativeId, String representativeTitle,
                                       List<Long> memberIds) {
}
