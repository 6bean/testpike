package com.sixbean.testpike.core.support;

import org.junit.jupiter.api.Assertions;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Single source (R40) for the picture-card booking fixtures shared by the
 * prototype candidate doors: one transcribed picture asset linked onto one
 * chapter chunk, plus a requirement whose source_anchor cites that chunk.
 * Both the webelement ledger door test and the requirement link re-fire
 * test plant exactly this shape, so the inserts live here once.
 */
public final class PrototypeBookingFixtures {

    private PrototypeBookingFixtures() {
    }

    /** Transcribed picture asset with its fenced summary card. */
    public static long doneImage(JdbcTemplate jdbc, long documentId, String heading, String summary) {
        String sha = java.util.UUID.nameUUIDFromBytes(heading.getBytes()).toString().replace("-", "")
                + java.util.UUID.nameUUIDFromBytes((heading + "-x").getBytes()).toString().replace("-", "");
        Long id = jdbc.query(
                "INSERT INTO tp_document_image (document_id, file_name, media_type, sha256,"
                        + " byte_size, anchor_heading, transcribe_status, transcript_summary)"
                        + " VALUES (?,?,?,?,1024,?,'done',?) RETURNING id",
                rs -> rs.next() ? rs.getLong(1) : null,
                documentId, heading + ".png", "image/png", sha, heading, summary);
        Assertions.assertNotNull(id, "image asset row must be planted");
        return id;
    }

    /** Project-owned docx row (file_hash unique per plant). */
    public static long newDocument(JdbcTemplate jdbc, long projectId, String namePrefix) {
        String rnd = java.util.UUID.randomUUID().toString().replace("-", "");
        Long id = jdbc.query(
                "INSERT INTO tp_document (project_id, name, file_type, file_hash)"
                        + " VALUES (?,?,'docx',?) RETURNING id",
                rs -> rs.next() ? rs.getLong(1) : null,
                projectId, namePrefix + rnd, rnd + rnd);
        Assertions.assertNotNull(id, "document row must be planted");
        return id;
    }

    /** Removes every document asset tree (links, images, chunks, document). */
    public static void sweepDocuments(JdbcTemplate jdbc, long projectId) {
        jdbc.update("DELETE FROM tp_document_image_link WHERE document_id IN "
                + "(SELECT id FROM tp_document WHERE project_id = ?)", projectId);
        jdbc.update("DELETE FROM tp_document_image WHERE document_id IN "
                + "(SELECT id FROM tp_document WHERE project_id = ?)", projectId);
        jdbc.update("DELETE FROM tp_document_chunk WHERE document_id IN "
                + "(SELECT id FROM tp_document WHERE project_id = ?)", projectId);
    }

    /** Chapter chunk of the document with one effective 'linked' row. */
    public static long linkedChunkViaDoc(JdbcTemplate jdbc, long documentId, long imageId) {
        Long chunkId = jdbc.query(
                "INSERT INTO tp_document_chunk (document_id, chapter, seq, content)"
                        + " VALUES (?, '登录', 999, '登录页正文') RETURNING id",
                rs -> rs.next() ? rs.getLong(1) : null, documentId);
        Assertions.assertNotNull(chunkId, "chunk row must be planted");
        jdbc.update(
                "INSERT INTO tp_document_image_link (image_id, chunk_id, document_id,"
                        + " channel, confidence, status) VALUES (?,?,?,'semantic',0.9,'linked')",
                imageId, chunkId, documentId);
        return chunkId;
    }

    /** Requirement planted with an anchors-style source anchor on one chunk. */
    public static long anchoredRequirement(JdbcTemplate jdbc, long projectId, long chunkId) {
        Long id = jdbc.query(
                "INSERT INTO tp_requirement (project_id, source, source_id, title, status, chapter)"
                        + " VALUES (?, 2, ?, '联动入账需求点', 1, '登录') RETURNING id",
                rs -> rs.next() ? rs.getLong(1) : null,
                projectId, "doc:" + projectId);
        Assertions.assertNotNull(id, "requirement row must be planted");
        jdbc.update(
                "UPDATE tp_requirement SET source_anchor = ?::jsonb WHERE id = ?",
                "{\"anchors\":[{\"documentId\":0,\"chunkIds\":[" + chunkId + "]}]}", id);
        return id;
    }
}
