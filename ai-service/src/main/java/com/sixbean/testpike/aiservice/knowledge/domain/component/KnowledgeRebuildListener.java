package com.sixbean.testpike.aiservice.knowledge.domain.component;

/**
 * Progress callback of one knowledge rebuild run. The reconciler reports
 * every document it walked, so the run's process trail can show movement
 * while the rebuild is in flight instead of going silent until the end.
 * <p>A listener must never fail the rebuild: reporting progress is
 * bookkeeping, not part of the work.
 */
@FunctionalInterface
public interface KnowledgeRebuildListener {

    /** No-op listener for callers that only want the final result. */
    KnowledgeRebuildListener NONE = (processed, total) -> {
    };

    /**
     * @param processed documents walked so far (including skipped oversized ones)
     * @param total     documents the run intends to walk
     */
    void onDocumentProcessed(int processed, int total);
}
