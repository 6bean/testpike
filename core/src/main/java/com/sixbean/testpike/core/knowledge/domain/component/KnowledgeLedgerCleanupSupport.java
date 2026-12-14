package com.sixbean.testpike.core.knowledge.domain.component;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.List;

/**
 * Single-source physical cleanup of the knowledge ledger family
 * (tp_knowledge_doc / knowledge.tp_knowledge_chunk / tp_knowledge_hit).
 *
 * <p>Knowledge ledger rows are pure derived copies of their source object:
 * when the source object (a document, its requirement points, its cases, or
 * the whole project) goes away, the retrieval copies must go with it in the
 * same transaction, otherwise stale content keeps feeding search and
 * generation. Ledger rows, their vector rows and the hit rows are removed
 * together; ids are processed in batches so a large scope never builds an
 * unbounded IN list.
 *
 * <p>Each purge entry point is scoped by project plus the ledger source type
 * whose source_ref lives in the caller's id domain, so a colliding numeric id
 * from another domain can never be hit.
 */
@Component
public class KnowledgeLedgerCleanupSupport {

    /** Ledger source types whose source_ref is a tp_document id. */
    public static final String SOURCE_TYPE_TEST_SPEC = "TEST_SPEC";
    public static final String SOURCE_TYPE_DDL_DICT = "DDL_DICT";
    /** Ledger source type whose source_ref is a requirement id. */
    public static final String SOURCE_TYPE_REQUIREMENT = "REQUIREMENT";
    /** Ledger source type whose source_ref is a case id. */
    public static final String SOURCE_TYPE_TEST_CASE = "TEST_CASE";

    private static final int BATCH_SIZE = 500;

    private final JdbcTemplate jdbcTemplate;

    public KnowledgeLedgerCleanupSupport(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Ledger rows derived from one uploaded document inside the given project.
     * Scoped by project and source type so a foreign id domain can never be
     * hit by a colliding numeric source_ref.
     */
    private List<Long> documentLedgerIds(long projectId, long documentId) {
        return jdbcTemplate.queryForList(
                "SELECT id FROM tp_knowledge_doc WHERE project_id = ?"
                        + " AND source_type IN (?, ?) AND source_ref = ? ORDER BY id",
                Long.class, projectId, SOURCE_TYPE_TEST_SPEC, SOURCE_TYPE_DDL_DICT, documentId);
    }

    /** Number of ledger rows a document purge would remove (preview counter). */
    public long countDocumentLedgers(long projectId, long documentId) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_knowledge_doc WHERE project_id = ?"
                        + " AND source_type IN (?, ?) AND source_ref = ?",
                Long.class, projectId, SOURCE_TYPE_TEST_SPEC, SOURCE_TYPE_DDL_DICT, documentId);
        return count == null ? 0L : count;
    }

    /**
     * Removes every knowledge copy derived from one uploaded document (ledger
     * rows, their vector chunks and hit rows). Idempotent: a never-ingested
     * document is a no-op returning zero.
     *
     * @return number of ledger rows removed
     */
    public int purgeDocument(long projectId, long documentId) {
        List<Long> docIds = documentLedgerIds(projectId, documentId);
        deleteLedgerFamily(docIds);
        return docIds.size();
    }

    /**
     * Removes the knowledge copies derived from a set of requirement points
     * (requirement ledger family). Used when the requirement points themselves
     * are deleted together with their source document.
     */
    public int purgeRequirements(long projectId, List<Long> requirementIds) {
        return purgeBySourceRefs(SOURCE_TYPE_REQUIREMENT, projectId, requirementIds);
    }

    /**
     * Removes the knowledge copies derived from a set of test cases (case
     * ledger family). Used when the cases are deleted together with their
     * source document.
     */
    public int purgeCases(long projectId, List<Long> caseIds) {
        return purgeBySourceRefs(SOURCE_TYPE_TEST_CASE, projectId, caseIds);
    }

    private int purgeBySourceRefs(String sourceType, long projectId, List<Long> sourceRefs) {
        if (sourceRefs == null || sourceRefs.isEmpty()) {
            return 0;
        }
        int removed = 0;
        for (int from = 0; from < sourceRefs.size(); from += BATCH_SIZE) {
            List<Long> batch = sourceRefs.subList(from, Math.min(from + BATCH_SIZE, sourceRefs.size()));
            String placeholders = String.join(",", Collections.nCopies(batch.size(), "?"));
            Object[] args = new Object[batch.size() + 2];
            args[0] = sourceType;
            args[1] = projectId;
            for (int i = 0; i < batch.size(); i++) {
                args[i + 2] = batch.get(i);
            }
            List<Long> docIds = jdbcTemplate.queryForList(
                    "SELECT id FROM tp_knowledge_doc WHERE source_type = ? AND project_id = ?"
                            + " AND source_ref IN (" + placeholders + ") ORDER BY id",
                    Long.class, args);
            deleteLedgerFamily(docIds);
            removed += docIds.size();
        }
        return removed;
    }

    /**
     * Removes all knowledge ledger rows of a project together with their vector
     * chunks and hit rows (project purge path; same shape the purge used to
     * carry inline, now single-sourced here).
     *
     * @return number of ledger rows removed
     */
    public int purgeProject(long projectId) {
        List<Long> docIds = jdbcTemplate.queryForList(
                "SELECT id FROM tp_knowledge_doc WHERE project_id = ? ORDER BY id",
                Long.class, projectId);
        deleteLedgerFamily(docIds);
        return docIds.size();
    }

    private void deleteLedgerFamily(List<Long> docIds) {
        for (int from = 0; from < docIds.size(); from += BATCH_SIZE) {
            List<Long> batch = docIds.subList(from, Math.min(from + BATCH_SIZE, docIds.size()));
            String placeholders = String.join(",", Collections.nCopies(batch.size(), "?"));
            Object[] args = batch.toArray();
            // Chunk rows key the ledger id through metadata.doc_id; hits and
            // ledger rows carry the column directly.
            jdbcTemplate.update("DELETE FROM knowledge.tp_knowledge_chunk"
                    + " WHERE (metadata->>'doc_id')::bigint IN (" + placeholders + ")", args);
            jdbcTemplate.update("DELETE FROM tp_knowledge_hit WHERE doc_id IN (" + placeholders + ")", args);
            jdbcTemplate.update("DELETE FROM tp_knowledge_doc WHERE id IN (" + placeholders + ")", args);
        }
    }
}
