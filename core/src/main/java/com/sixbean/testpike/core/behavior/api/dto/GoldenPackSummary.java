package com.sixbean.testpike.core.behavior.api.dto;

import java.time.LocalDateTime;

/**
 * One pinned golden annotation pack version .
 * The snapshot digest is sha256 over the sorted "kind|normalized-title"
 * lines of the pack items, so two builds with the same entry set always
 * agree byte-for-byte and any edit moves the digest. Totals count only
 * in-scope entries (live listing predicate) at build time; the material
 * document count records how much source the pack was drawn from.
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
