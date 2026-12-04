package com.sixbean.testpike.admin.ai.api.dto;

import java.time.LocalDateTime;

/**
 * Bridge projection of one document-set row (mirrors the core DocSetInfo
 * JSON shape one-to-one, so no manual mapping exists to drift). The
 * documentCount is read from the server on every list call: the page must
 * not re-derive grouping from stale rows. extractedCount / extractingCount
 * are the same kind of live server counts, used by the management face to
 * show extraction coverage and to refuse a second launch of a running set.
 */
public record DocSetInfoView(Long id, Long projectId, String name, String note,
                             int documentCount, LocalDateTime createdAt,
                             LocalDateTime updatedAt, int extractedCount,
                             int extractingCount) {
}
