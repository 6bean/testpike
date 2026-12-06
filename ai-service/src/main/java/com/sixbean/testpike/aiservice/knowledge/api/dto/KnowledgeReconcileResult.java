package com.sixbean.testpike.aiservice.knowledge.api.dto;

import java.util.List;


public record KnowledgeReconcileResult(List<Long> repairedDocIds, List<Long> orphanDeletedDocIds,
                                       int ledgerActiveRows, int vectorRowsAfter,
                                       List<KnowledgeOversizedSkip> skippedOversized,
                                       List<KnowledgeSplitDoc> splitDocs,
                                       int skippedUnchanged,
                                       int orphanSkipped) {

    /**
     * Documents whose owning project no longer exists. They are excluded from
     * the rebuild target set and reported once as a count instead of one
     * warning per document.
     */
    public KnowledgeReconcileResult {
        orphanSkipped = Math.max(orphanSkipped, 0);
    }

    /** Payload from an older ai-service build carries no orphan count. */
    public KnowledgeReconcileResult(List<Long> repairedDocIds, List<Long> orphanDeletedDocIds,
                                    int ledgerActiveRows, int vectorRowsAfter,
                                    List<KnowledgeOversizedSkip> skippedOversized,
                                    List<KnowledgeSplitDoc> splitDocs,
                                    int skippedUnchanged) {
        this(repairedDocIds, orphanDeletedDocIds, ledgerActiveRows, vectorRowsAfter,
                skippedOversized, splitDocs, skippedUnchanged, 0);
    }

    public boolean clean() {
        return repairedDocIds.isEmpty() && orphanDeletedDocIds.isEmpty();
    }
}
