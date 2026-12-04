package com.sixbean.testpike.admin.ai.api.dto;

/**
 * Body of the adoption door for one booked cross-document conflict card:
 * the requirement title the card was booked under plus the id of the
 * document whose bound expression wins. The core side re-validates both
 * values (unknown title and foreign document id are refused with the
 * offending value named), so this mirror stays a thin carrier.
 */
public record ResolveExtractionConflictRequest(String cardTitle, Long chosenDocumentId) {
}
