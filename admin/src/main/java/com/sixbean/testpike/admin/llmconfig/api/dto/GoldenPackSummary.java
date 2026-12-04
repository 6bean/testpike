package com.sixbean.testpike.admin.llmconfig.api.dto;

import java.time.LocalDateTime;

/**
 * Admin mirror of one pinned golden annotation pack version.
 * Names match the core GoldenPackSummary contract exactly: the append-only
 * version and the sha256 snapshot digest are derived in core at build time,
 * this bridge only carries them to the page.
 *
 * @param id pack row id (items hang off it)
 * @param projectId owning project segment
 * @param packName human-named pack (append-only versions share it)
 * @param packVersion one-based version bumped per rebuild, never reused
 * @param snapshotDigest sha256 hex over the sorted normalized entry lines
 * @param requirementTotal pinned requirement entries at build time
 * @param caseTotal pinned case entries at build time
 * @param materialDocumentTotal project material documents at build time
 * @param note operator remark carried with the snapshot
 * @param createdAt build moment
 */
public record GoldenPackSummary(
        long id,
        long projectId,
        String packName,
        int packVersion,
        String snapshotDigest,
        int requirementTotal,
        int caseTotal,
        int materialDocumentTotal,
        String note,
        LocalDateTime createdAt) {
}
