package com.sixbean.testpike.core.requirement.domain.service;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.requirement.api.dto.RequirementInfo;
import com.sixbean.testpike.core.requirement.api.dto.RequirementQuery;
import com.sixbean.testpike.core.support.RequirementDedupFixture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Read-side contract for the source-document-missing flag on requirement points
 * (traceability repair, detail face). The flag mirrors the orphan-anchor ledger
 * classification exactly: no anchor document id answers null (hand-written
 * point), an anchor whose document row is gone answers true, an anchor that
 * still resolves answers false. A probe that cannot answer must leave the flag
 * null rather than pretend the document exists or was deleted.
 *
 * Runs against the real dev database - no mocks; fixtures are created through
 * plain inserts and removed by id, factory tables are never truncated.
 */
@SpringBootTest(classes = CoreApplication.class)
class RequirementSourceDocumentMissingTest {

    private final List<Long> createdRequirementIds = new java.util.ArrayList<>();
    private final List<Long> createdDocumentIds = new java.util.ArrayList<>();

    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private ApplicationContext appContext;
    @Autowired
    private RequirementService requirementService;

    private RequirementDedupFixture dedupFixture;
    private long projectId;

    @BeforeEach
    void seedProject() {
        dedupFixture = RequirementDedupFixture.fromContext(appContext, "rsdm", "源文档存在性契约项目");
        projectId = dedupFixture.projectA();
    }

    @AfterEach
    void cleanupRows() {
        for (Long id : createdRequirementIds) {
            jdbcTemplate.update("DELETE FROM tp_requirement WHERE id = ?", id);
        }
        for (Long id : createdDocumentIds) {
            jdbcTemplate.update("DELETE FROM tp_document WHERE id = ?", id);
        }
        createdRequirementIds.clear();
        createdDocumentIds.clear();
        dedupFixture.cleanup();
    }

    /** Detail and list reads answer the same three states for the same project. */
    @Test
    void detailAndListAnswerLiveOrphanAndManualStates() {
        long liveDocumentId = insertDocument("源文档仍在");
        long livePoint = insertRequirement("锚指向仍在的文档",
                "{\"documentId\":" + liveDocumentId + ",\"chunkIds\":[],\"evidence\":null}");
        long orphanPoint = insertRequirement("锚指向已删文档",
                "{\"documentId\":999999999,\"chunkIds\":[],\"evidence\":null}");
        long manualPoint = insertRequirement("无锚手工点", null);

        assertEquals(Boolean.FALSE, requirementService.get(livePoint).sourceDocumentMissing(),
                "an anchor that still resolves must not be reported as missing");
        assertEquals(Boolean.TRUE, requirementService.get(orphanPoint).sourceDocumentMissing(),
                "an anchor pointing at a removed document must be reported as missing");
        assertNull(requirementService.get(manualPoint).sourceDocumentMissing(),
                "a point without an anchor document id has nothing to check");

        Map<Long, RequirementInfo> byId = requirementService
                .list(new RequirementQuery(projectId, null, null, 1, 200, null, null, null))
                .list().stream()
                .collect(Collectors.toMap(RequirementInfo::id, Function.identity()));
        assertTrue(byId.containsKey(livePoint) && byId.containsKey(orphanPoint)
                        && byId.containsKey(manualPoint),
                "list read must expose every seeded point of the project");
        assertEquals(Boolean.FALSE, byId.get(livePoint).sourceDocumentMissing());
        assertEquals(Boolean.TRUE, byId.get(orphanPoint).sourceDocumentMissing());
        assertNull(byId.get(manualPoint).sourceDocumentMissing());
    }

    /** Deleting the anchored document flips the same point from live to missing. */
    @Test
    void deletingTheSourceDocumentFlipsTheFlag() {
        long documentId = insertDocument("待删除的源文档");
        long pointId = insertRequirement("锚指向文档",
                "{\"documentId\":" + documentId + ",\"chunkIds\":[],\"evidence\":null}");
        assertEquals(Boolean.FALSE, requirementService.get(pointId).sourceDocumentMissing());

        jdbcTemplate.update("DELETE FROM tp_document WHERE id = ?", documentId);
        createdDocumentIds.remove(documentId);

        assertEquals(Boolean.TRUE, requirementService.get(pointId).sourceDocumentMissing(),
                "after the source document is removed the flag must turn to missing");
    }

    private long insertDocument(String name) {
        Long id = jdbcTemplate.queryForObject(
                "INSERT INTO tp_document (project_id, name, file_type, file_hash, size_bytes, status) "
                        + "VALUES (?, ?, 'docx', ?, 1, 1) RETURNING id",
                Long.class, projectId, name, "source-doc-fixture-" + UUID.randomUUID());
        createdDocumentIds.add(id);
        return id;
    }

    private long insertRequirement(String title, String anchorJson) {
        Long id = jdbcTemplate.queryForObject(
                "INSERT INTO tp_requirement (project_id, source, title, acceptance_criteria, status, "
                        + "created_by, source_anchor) VALUES (?, 1, ?, '给定前置条件', 1, "
                        + "(SELECT min(id) FROM tp_user), ?::jsonb) RETURNING id",
                Long.class, projectId, title, anchorJson);
        createdRequirementIds.add(id);
        return id;
    }
}
