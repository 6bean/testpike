package com.sixbean.testpike.admin.ai.api.dto;

import java.util.List;

/**
 * Mirror of a cross-document conflict card booked under one requirement title
 * (contributing document ids plus the two clashing bound faces). Null / empty
 * whenever the run booked nothing — the preview never grows a card entry the
 * producer side did not book. {@code resolvedDocumentId} carries the adopted
 * face once a reviewer closes the card through the adoption door; null means
 * the card is still awaiting a human decision.
 */
public record ExtractionConflictCardView(String title, List<Long> documentIds,
                                         List<ExtractionConflictClashView> clash,
                                         Long resolvedDocumentId) {
}
