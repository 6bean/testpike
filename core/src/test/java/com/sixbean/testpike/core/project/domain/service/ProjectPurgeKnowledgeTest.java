package com.sixbean.testpike.core.project.domain.service;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.support.FixtureInserts;
import com.sixbean.testpike.core.support.KnowledgeChunkEmbeddingFixture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A project purge owns every project-scoped asset, including the knowledge
 * ledger: tp_knowledge_doc anchors its project through a plain column with no
 * foreign key, and vector rows reference the document only through
 * metadata.doc_id. The live slot carried 1122 orphan documents under 1066
 * purged projects because the purge did not know about this family.
 */
@SpringBootTest(classes = CoreApplication.class)
class ProjectPurgeKnowledgeTest {

    @Autowired
    private ProjectService projectService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private long projectId;

    @AfterEach
    void cleanup() {
        if (projectId > 0) {
            jdbcTemplate.update("DELETE FROM tp_knowledge_hit WHERE doc_id IN"
                    + " (SELECT id FROM tp_knowledge_doc WHERE project_id = ?)", projectId);
            jdbcTemplate.update("DELETE FROM tp_knowledge_doc WHERE project_id = ?", projectId);
            jdbcTemplate.update("DELETE FROM tp_project WHERE id = ?", projectId);
        }
    }

    @Test
    void purge_removes_knowledge_documents_their_vectors_and_hits() {
        String code = "T925KB" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        jdbcTemplate.update("INSERT INTO tp_project (name, code) VALUES (?, ?)", "knowledge purge fixture", code);
        projectId = jdbcTemplate.queryForObject("SELECT id FROM tp_project WHERE code = ?", Long.class, code);

        long docId = FixtureInserts.insertReturningId(jdbcTemplate,
                "INSERT INTO tp_knowledge_doc (project_id, pack_id, source_type, source_ref, title, content, status)"
                        + " VALUES (?, 0, 'TEST_CASE', 1, 'purge fixture doc', 'purge fixture body', 'ACTIVE')",
                projectId);
        jdbcTemplate.update("INSERT INTO knowledge.tp_knowledge_chunk (content, metadata, embedding)"
                        + " VALUES ('chunk body', jsonb_build_object('doc_id', ?, 'project_id', ?),"
                        + KnowledgeChunkEmbeddingFixture.zeroVectorSql(jdbcTemplate) + ")",
                docId, projectId);
        jdbcTemplate.update("INSERT INTO tp_knowledge_hit (doc_id, scene, chunk_ids)"
                + " VALUES (?, 'CASE_GEN', '[]'::jsonb)", docId);

        projectService.purge(1L, projectId, true);

        assertEquals(0, count("SELECT count(*) FROM tp_knowledge_doc WHERE project_id = ?", projectId),
                "knowledge documents must follow the project");
        assertEquals(0, count("SELECT count(*) FROM knowledge.tp_knowledge_chunk"
                + " WHERE (metadata->>'doc_id')::bigint = ?", docId), "vector rows must follow the document");
        assertEquals(0, count("SELECT count(*) FROM tp_knowledge_hit WHERE doc_id = ?", docId),
                "hit ledger rows must follow the document");
        projectId = 0;
    }

    private int count(String sql, Object arg) {
        Integer n = jdbcTemplate.queryForObject(sql, Integer.class, arg);
        return n == null ? 0 : n;
    }
}
