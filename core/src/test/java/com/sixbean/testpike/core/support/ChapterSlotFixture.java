package com.sixbean.testpike.core.support;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Single-source fixture for pinning one named chapter slot of a parsed
 * document: replaces the sequence slot and returns the fresh chunk id so
 * picture-text ledger doors have a deterministic chapter to target.
 */
public final class ChapterSlotFixture {

    private ChapterSlotFixture() {
    }

    public static long replaceSlot(JdbcTemplate jdbc, long documentId, String chapter, int seq) {
        jdbc.update("DELETE FROM tp_document_chunk WHERE document_id = ? AND seq = ?",
                documentId, seq);
        jdbc.update("INSERT INTO tp_document_chunk (document_id, chapter, seq, content, token_est)"
                        + " VALUES (?, ?, ?, ?, ?)",
                documentId, chapter, seq, "steps of " + chapter, 40);
        return jdbc.queryForObject(
                "SELECT id FROM tp_document_chunk WHERE document_id = ? AND seq = ?",
                Long.class, documentId, seq);
    }
}
