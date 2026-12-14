package com.sixbean.testpike.admin.ai.api.dto;

/**
 * Preview of what deleting a document can take down with it. Mirrors the core
 * DocumentDeletionImpact record (GET /api/v1/ai/documents/{id}/deletion-impact).
 *
 * @param requirementCount requirement points derived from this document
 * @param caseCount        test cases linked to those requirement points
 * @param knowledgeCount   knowledge ledger rows derived from this document
 */
public record DocumentDeletionImpactView(long requirementCount, long caseCount, long knowledgeCount) {
}
