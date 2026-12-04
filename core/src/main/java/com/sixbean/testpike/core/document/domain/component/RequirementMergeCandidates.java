package com.sixbean.testpike.core.document.domain.component;

import com.sixbean.testpike.common.util.TitleIdempotentMerge;
import com.sixbean.testpike.core.document.api.dto.ExtractionItem;
import com.sixbean.testpike.core.document.api.dto.ExtractionMergeGroup;

import java.util.List;

/**
 * Near-duplicate groups of one extraction generation, offered to the reviewer
 * as merge candidates.
 * <p>
 * The clustering and the rule measure come from the shared merge single
 * source ({@link TitleIdempotentMerge#clusterNearDuplicates} over
 * {@link TitleIdempotentMerge#sameRuleScore}), so this plane cuts exactly the
 * way the extraction grouping plane does and there is no second similarity
 * implementation. Candidates only: nothing is dropped, folded or rewritten
 * here — a group of one row is never reported, because a unique row is not a
 * candidate, and a group none of whose members carries a title is left out:
 * a candidate the reviewer cannot name on screen is not actionable.
 */
public final class RequirementMergeCandidates {

    private RequirementMergeCandidates() {
    }

    /**
     * Groups of two or more rows whose rule similarity reaches
     * {@code threshold}, in input order, at most {@code cap} groups. The
     * representative of a group is its earliest member that carries a title,
     * so the name shown is one the generation actually reported.
     */
    public static List<ExtractionMergeGroup> groups(List<ExtractionItem> items,
                                                    double threshold, int cap) {
        return TitleIdempotentMerge.clusterNearDuplicates(items,
                        ExtractionItem::title, ExtractionItem::acceptanceCriteria, threshold)
                .stream()
                .filter(cluster -> cluster.size() > 1)
                .filter(cluster -> namedMember(cluster) != null)
                .map(cluster -> {
                    ExtractionItem head = namedMember(cluster);
                    return new ExtractionMergeGroup(head.id(), head.title(),
                            cluster.stream().map(ExtractionItem::id).toList());
                })
                .limit(Math.max(cap, 0))
                .toList();
    }

    /** Earliest member carrying a usable title, or null when none does. */
    private static ExtractionItem namedMember(List<ExtractionItem> cluster) {
        for (ExtractionItem row : cluster) {
            if (row.title() != null && !row.title().isBlank()) {
                return row;
            }
        }
        return null;
    }
}
