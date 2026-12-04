package com.sixbean.testpike.admin.knowledge.api.dto;

import java.util.List;


public record KnowledgeRebuildResultView(List<Long> repairedDocIds, List<Long> orphanDeletedDocIds,
                                         int ledgerActiveRows, int vectorRowsAfter,
                                         List<KnowledgeOversizedSkipView> skippedOversized) {

    /** Older ai-service payloads carry no skip list; normalize so the view
     * never hands the frontend a null collection. */
    public KnowledgeRebuildResultView {
        skippedOversized = skippedOversized == null ? List.of() : skippedOversized;
    }
}
