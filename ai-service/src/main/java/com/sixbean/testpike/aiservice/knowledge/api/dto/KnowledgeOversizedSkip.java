package com.sixbean.testpike.aiservice.knowledge.api.dto;

/**
 * A knowledge ledger row skipped by the reconcile/rebuild run because its
 * content exceeds the embedding model's single-document input cap. The row
 * stays in the ledger untouched and its previously embedded vector rows (if
 * any) survive; the caller sees the doc id, title and size to decide how to
 * split or shrink the document.
 */
public record KnowledgeOversizedSkip(long docId, String title, int contentChars) {
}
