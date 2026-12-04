package com.sixbean.testpike.core.document.api.dto;

/**
 * One side of a booked cross-document bound clash: the verbatim expression
 * that carried the threshold, the canonical bound family and its unit,
 * attributed to the document row it came from. The single producer of this
 * shape is the joint consistency scanner on the ai-service side; the
 * persistence plane only carries the card through to the preview.
 */
public record ExtractionConflictClash(Long documentId, String expression,
                                      String bound, String unit) {
}
