package com.sixbean.testpike.aiservice.knowledge.api.dto;


/**
 * A knowledge ledger row whose content exceeded the embedding single-document
 * cap and was therefore auto-split into vector chunks by the reconcile/rebuild
 * run (KB-REBUILD-SPLIT), instead of being skipped for manual repair.
 */
public record KnowledgeSplitDoc(long docId, String title, int contentChars, int chunks) {
}
