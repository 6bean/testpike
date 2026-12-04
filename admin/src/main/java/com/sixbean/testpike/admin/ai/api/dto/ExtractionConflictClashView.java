package com.sixbean.testpike.admin.ai.api.dto;

/**
 * Mirror of one side of a booked cross-document bound clash (core carries the
 * card verbatim; the mirror must not drop fields — the preview answers "which
 * two rules clash and where" from exactly these faces).
 */
public record ExtractionConflictClashView(Long documentId, String expression,
                                          String bound, String unit) {
}
