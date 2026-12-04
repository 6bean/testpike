package com.sixbean.testpike.core.document.api.dto;

import java.time.LocalDateTime;

/**
 * One document set row — a user-named bundle of documents inside a project
 * (extension-round grouping for joint extraction and cross-document linking).
 *
 * @param documentCount live count of documents currently bundled into this
 *                      set; the list surface reads it from the server, the
 *                      client must not re-derive grouping from stale pages
 * @param extractedCount member documents already settled as extracted
 *                      (status 4); the management face shows coverage from
 *                      this server value instead of re-counting pages
 * @param extractingCount member documents still running extraction (status 3);
 *                      a set with any row here is refused a second launch
 * @param createdAt     moment the bundle was created
 * @param updatedAt     moment the bundle record itself was last edited
 *                      (membership changes move the document rows, not this row)
 */
public record DocSetInfo(Long id, Long projectId, String name, String note,
                         int documentCount, LocalDateTime createdAt,
                         LocalDateTime updatedAt, int extractedCount,
                         int extractingCount) {
}
