package com.sixbean.testpike.core.document.api.dto;

/**
 * Wire body of the conflict adoption door: the card title as booked on the
 * preview plus the document row whose clashing face the reviewer adopts.
 */
public record ResolveConflictBody(String cardTitle, Long chosenDocumentId) {
}
