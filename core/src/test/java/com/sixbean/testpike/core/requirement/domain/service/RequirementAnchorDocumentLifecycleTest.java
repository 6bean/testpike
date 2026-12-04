package com.sixbean.testpike.core.requirement.domain.service;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.document.domain.service.DocumentService;
import com.sixbean.testpike.core.requirement.domain.service.RequirementAnchorService.SweepResult;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end lifecycle of a requirement source anchor through the real document
 * chain: the document row is deleted through {@link DocumentService#delete},
 * a same-named document is uploaded again and parsed into chunks, the project
 * sweep runs, and the requirement anchor then reads live text through
 * {@link DocumentService#chunks} - the exact read the viewer uses. A second
 * sweep must write nothing.
 *
 * Runs against the real dev database; fixtures are created with plain inserts
 * and removed by id, factory tables are never truncated.
 */
@SpringBootTest(classes = CoreApplication.class)
class RequirementAnchorDocumentLifecycleTest {

    private static final String EVIDENCE = "订单提交后系统生成待支付单并通知支付网关";

    private final List<Long> createdRequirementIds = new java.util.ArrayList<>();
    private final List<Long> createdDocumentIds = new java.util.ArrayList<>();

    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private ApplicationContext appContext;
    @Autowired
    private RequirementAnchorService anchorService;
    @Autowired
    private DocumentService documentService;

    private RequirementDedupFixture fixture;
    private long projectId;
    private long operatorId;

    @BeforeEach
    void seedProject() {
        fixture = RequirementDedupFixture.fromContext(appContext, "radl", "来源锚文档生命周期项目");
        projectId = fixture.projectA();
        operatorId = jdbcTemplate.queryForObject("SELECT min(id) FROM tp_user", Long.class);
    }

    @AfterEach
    void cleanupRows() {
        for (Long id : createdRequirementIds) {
            jdbcTemplate.update("DELETE FROM tp_requirement_anchor_audit WHERE requirement_id = ?", id);
            jdbcTemplate.update("DELETE FROM tp_requirement WHERE id = ?", id);
        }
        for (Long id : createdDocumentIds) {
            jdbcTemplate.update("DELETE FROM tp_document WHERE id = ?", id);
        }
        createdRequirementIds.clear();
        createdDocumentIds.clear();
        fixture.cleanup();
    }

    /** Delete -> re-upload under the same name -> parse -> old point reads live text again. */
    @Test
    void deletedDocumentRoundTripKeepsTheRequirementReadable() {
        long originalDocumentId = insertDocument("支付流程说明书.md");
        long originalChunkId = insertChunk(originalDocumentId, 1, "第3章 支付",
                EVIDENCE + "。");
        long pointId = insertRequirement("支付单自动生成", originalDocumentId, originalChunkId, EVIDENCE);
        jdbcTemplate.update("UPDATE tp_requirement SET source_id = ? WHERE id = ?",
                "doc:" + originalDocumentId, pointId);

        documentService.delete(operatorId, originalDocumentId);

        assertEquals(0, countChunks(originalDocumentId), "deleting the document must drop its chunks");
        assertNull(jdbcTemplate.queryForObject(
                "SELECT source_id FROM tp_requirement WHERE id = ?", String.class, pointId),
                "the requirement survives with its extraction link cleared");
        assertNull(jdbcTemplate.queryForObject(
                "SELECT resolved_at FROM tp_requirement_anchor_audit WHERE requirement_id = ?",
                Object.class, pointId), "the delete leaves the loss open for the repair path");

        long restoredDocumentId = insertDocument("支付流程说明书.md");
        long restoredChunkId = insertChunk(restoredDocumentId, 1, "第3章 支付",
                EVIDENCE + "，并回调通知相关业务方。");
        insertChunk(restoredDocumentId, 2, "第4章 对账", "日终按支付单号核对账务差异。");

        SweepResult sweep = anchorService.reanchorProject(projectId, null);

        assertEquals(1, sweep.total(), "the project sweep must see exactly the open loss");
        assertEquals(1, sweep.reanchored(), "same-named re-upload carries the evidence, so it must match");

        Map<String, Object> anchor = readAnchor(pointId);
        assertEquals(restoredDocumentId, ((Number) anchor.get("documentId")).longValue(),
                "anchor must name the restored document, actual=" + anchor);
        assertEquals(restoredChunkId, ((Number) anchor.get("chunkId")).longValue(),
                "anchor must carry the matched chunk, actual=" + anchor);
        assertNotNull(anchor.get("reanchoredFrom"), "the previous location must stay auditable");

        List<Map<String, Object>> readable = documentService.chunks(restoredDocumentId);
        Map<String, Object> anchoredChunk = readable.stream()
                .filter(row -> ((Number) row.get("id")).longValue() == restoredChunkId)
                .findFirst().orElseThrow();
        assertTrue(String.valueOf(anchoredChunk.get("content")).contains(EVIDENCE),
                "the viewer read must return the recorded evidence, actual=" + anchoredChunk.get("content"));

        assertNotNull(jdbcTemplate.queryForObject(
                "SELECT resolved_at FROM tp_requirement_anchor_audit WHERE requirement_id = ?",
                Object.class, pointId), "a successful reattachment closes the open loss");
        assertEquals(restoredDocumentId, jdbcTemplate.queryForObject(
                "SELECT reanchored_to FROM tp_requirement_anchor_audit WHERE requirement_id = ?",
                Long.class, pointId));
    }

    /** Once the loss is closed the sweep has nothing left to do: zero writes. */
    @Test
    void secondSweepAfterRecoveryWritesNothing() {
        long originalDocumentId = insertDocument("结算规则.md");
        long originalChunkId = insertChunk(originalDocumentId, 1, "第2章 结算",
                "用户在购物车提交结算后进入支付页。");
        long pointId = insertRequirement("结算进入支付", originalDocumentId, originalChunkId,
                "用户在购物车提交结算");
        documentService.delete(operatorId, originalDocumentId);
        long restoredDocumentId = insertDocument("结算规则.md");
        insertChunk(restoredDocumentId, 1, "第2章 结算", "用户在购物车提交结算后进入支付页。");

        assertEquals(1, anchorService.reanchorProject(projectId, null).reanchored());
        Object updatedAt = jdbcTemplate.queryForObject(
                "SELECT updated_at FROM tp_requirement WHERE id = ?", Object.class, pointId);

        SweepResult second = anchorService.reanchorProject(projectId, null);

        assertEquals(0, second.total(), "the recovered point must leave the open-loss set");
        assertEquals(0, second.reanchored());
        assertEquals(updatedAt, jdbcTemplate.queryForObject(
                "SELECT updated_at FROM tp_requirement WHERE id = ?", Object.class, pointId),
                "a sweep with nothing open must not touch the requirement row");
    }

    /** Auto-picked target must be reported so the viewer can re-read the new document. */
    @Test
    void reanchorWithoutAnExplicitTargetReportsWhereTheAnchorLanded() {
        long deadDocumentId = 999_900_001L;
        long restoredDocumentId = insertDocument("自动定位目标.md");
        long restoredChunkId = insertChunk(restoredDocumentId, 1, "第1章 总则",
                "报表导出需支持按项目与时间范围筛选。");
        long pointId = insertRequirement("报表导出筛选", deadDocumentId, 999_900_002L, "报表导出需支持按项目与时间范围筛选");
        insertOpenLoss(pointId, deadDocumentId);

        RequirementAnchorService.Outcome outcome = anchorService.reanchor(pointId, null);

        assertEquals(RequirementAnchorService.Status.REANCHORED, outcome.status());
        assertEquals(restoredDocumentId, outcome.targetDocumentId(),
                "the answer must name the document the anchor landed on, not the empty request");
        assertEquals(List.of(restoredChunkId), outcome.chunkIds());
    }

    private long insertDocument(String name) {
        Long id = jdbcTemplate.queryForObject(
                "INSERT INTO tp_document (project_id, name, file_type, file_hash, size_bytes, status,"
                        + " storage_key) VALUES (?, ?, 'docx', ?, 1, 1, ?) RETURNING id",
                Long.class, projectId, name, "radl-fixture-" + UUID.randomUUID(),
                "fixtures/radl/" + UUID.randomUUID() + ".docx");
        createdDocumentIds.add(id);
        return id;
    }

    private long insertChunk(long documentId, int seq, String chapter, String content) {
        return jdbcTemplate.queryForObject(
                "INSERT INTO tp_document_chunk (document_id, chapter, seq, content) "
                        + "VALUES (?, ?, ?, ?) RETURNING id",
                Long.class, documentId, chapter, seq, content);
    }

    private long insertRequirement(String title, long documentId, long chunkId, String evidence) {
        String anchor = "{\"documentId\":" + documentId + ",\"chunkIds\":[" + chunkId + "],"
                + "\"evidence\":\"" + evidence + "\"}";
        Long id = jdbcTemplate.queryForObject(
                "INSERT INTO tp_requirement (project_id, source, title, acceptance_criteria, status,"
                        + " created_by, source_anchor) VALUES (?, 1, ?, '给定前置条件', 1,"
                        + " (SELECT min(id) FROM tp_user), ?::jsonb) RETURNING id",
                Long.class, projectId, title, anchor);
        createdRequirementIds.add(id);
        return id;
    }

    private Map<String, Object> readAnchor(long requirementId) {
        String raw = jdbcTemplate.queryForObject(
                "SELECT source_anchor::text FROM tp_requirement WHERE id = ?", String.class, requirementId);
        try {
            com.fasterxml.jackson.databind.JsonNode node =
                    new com.fasterxml.jackson.databind.ObjectMapper().readTree(raw);
            long documentId = node.path("documentId").asLong();
            long chunkId = node.path("chunkIds").get(0).asLong();
            java.util.Map<String, Object> flat = new java.util.LinkedHashMap<>();
            flat.put("documentId", documentId);
            flat.put("chunkId", chunkId);
            flat.put("reanchoredFrom", node.has("reanchoredFrom") ? node.get("reanchoredFrom") : null);
            return flat;
        } catch (Exception e) {
            throw new IllegalStateException("anchor json unreadable: " + raw, e);
        }
    }

    private void insertOpenLoss(long requirementId, long anchorDocumentId) {
        jdbcTemplate.update(
                "INSERT INTO tp_requirement_anchor_audit (requirement_id, anchor_document_id, reason) "
                        + "VALUES (?, ?, 'source-document-deleted') ON CONFLICT DO NOTHING",
                requirementId, anchorDocumentId);
    }

    private long countChunks(long documentId) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_document_chunk WHERE document_id = ?", Long.class, documentId);
        return count == null ? 0 : count;
    }
}
