package com.sixbean.testpike.core.document.api.dto;

import java.util.List;

/**
 * One near-duplicate group of a single extraction generation.
 * <p>
 * A candidate list only: every member row stays in the preview exactly as the
 * model reported it, and the reviewer decides whether anything is folded. The
 * representative is the earliest row of the group so its title is the one the
 * generation reported first, and the member ids are the preview row ids of the
 * same generation.
 *
 * @param representativeId    Preview row id of the earliest member.
 * @param representativeTitle Title of that earliest member (as reported).
 * @param memberIds           Preview row ids of every member, earliest first.
 */
public record ExtractionMergeGroup(long representativeId, String representativeTitle,
                                   List<Long> memberIds) {
}
