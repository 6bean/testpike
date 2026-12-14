package com.sixbean.testpike.core.document.api.dto;

/**
 * Preview of what a document delete can take down with the document row.
 *
 * @param requirementCount requirement points derived from this document that
 *                         would be soft-deleted when deleteRequirements is on
 * @param caseCount        test cases linked to those requirement points that
 *                         would be deleted when deleteCases is on
 * @param knowledgeCount   knowledge ledger rows derived from this document
 *                         that always leave with the document
 */
public record DocumentDeletionImpact(long requirementCount, long caseCount, long knowledgeCount) {
}
