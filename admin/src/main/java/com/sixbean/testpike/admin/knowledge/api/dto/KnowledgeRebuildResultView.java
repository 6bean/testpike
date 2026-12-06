package com.sixbean.testpike.admin.knowledge.api.dto;

import java.util.List;


public record KnowledgeRebuildResultView(List<Long> repairedDocIds, List<Long> orphanDeletedDocIds,
                                         int ledgerActiveRows, int vectorRowsAfter,
                                         List<KnowledgeOversizedSkipView> skippedOversized,
                                         int skippedUnchanged,
                                         int orphanSkipped) {

    /**
     * Older ai-service payloads carry no skip list or orphan count; normalize so
     * the view never hands the frontend a null collection or a missing number.
     */
    public KnowledgeRebuildResultView {
        skippedOversized = skippedOversized == null ? List.of() : skippedOversized;
        orphanSkipped = Math.max(orphanSkipped, 0);
    }

    public KnowledgeRebuildResultView(List<Long> repairedDocIds, List<Long> orphanDeletedDocIds,
                                      int ledgerActiveRows, int vectorRowsAfter,
                                      List<KnowledgeOversizedSkipView> skippedOversized,
                                      int skippedUnchanged) {
        this(repairedDocIds, orphanDeletedDocIds, ledgerActiveRows, vectorRowsAfter,
                skippedOversized, skippedUnchanged, 0);
    }
}
