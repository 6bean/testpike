package com.sixbean.testpike.core.requirement.domain.service;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.requirement.domain.service.RequirementAnchorService.Outcome;
import com.sixbean.testpike.core.requirement.domain.service.RequirementAnchorService.Status;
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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Real-database contract for reattaching a requirement anchor after its source
 * document was deleted or replaced: the anchor moves onto live chunks of the
 * target document, the disposition ledger row closes, a second run writes
 * nothing, and an anchor that names chunks of another document is refused.
 *
 * Runs against the real dev database - no mocks; fixtures are created through
 * plain inserts and removed by id, factory tables are never truncated.
 */
@SpringBootTest(classes = CoreApplication.class)
class RequirementAnchorReanchorTest {

    private final List<Long> createdRequirementIds = new java.util.ArrayList<>();
    private final List<Long> createdDocumentIds = new java.util.ArrayList<>();

    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private ApplicationContext appContext;
    @Autowired
    private RequirementAnchorService anchorService;

    private RequirementDedupFixture fixture;
    private long projectId;

    @BeforeEach
    void seedProject() {
        fixture = RequirementDedupFixture.fromContext(appContext, "rar", "来源锚重挂契约项目");
        projectId = fixture.projectA();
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

    /** The anchor leaves the vanished document and now reads back chunks of the target. */
    @Test
    void reanchorPointsTheAnchorAtLiveChunksOfTheTargetDocument() throws Exception {
        long replacedDocumentId = insertDocument("已被替换的源文档");
        long restoredDocumentId = insertDocument("重新上传的同名文档");
        long chunkId = insertChunk(restoredDocumentId, 1, "支付",
                "提交订单后系统自动生成支付单，并回调通知相关业务方。");
        long pointId = insertRequirement("支付单自动生成",
                "{\"documentId\":" + replacedDocumentId + ",\"chunkIds\":[999999999],"
                        + "\"evidence\":\"提交订单后系统自动生成支付单\"}");
        insertOpenLoss(pointId, replacedDocumentId);

        Outcome outcome = anchorService.reanchor(pointId, restoredDocumentId);

        assertEquals(Status.REANCHORED, outcome.status(),
                "evidence text lives verbatim in the target document, so the anchor must move");
        assertEquals(List.of(chunkId), outcome.chunkIds());
        assertEquals(replacedDocumentId, outcome.previousDocumentId());

        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT source_anchor::text AS anchor FROM tp_requirement WHERE id = ?", pointId);
        com.fasterxml.jackson.databind.JsonNode anchor =
                new com.fasterxml.jackson.databind.ObjectMapper().readTree((String) row.get("anchor"));
        assertEquals(restoredDocumentId, anchor.path("documentId").asLong(),
                "anchor must name the restored document, actual=" + anchor);
        assertEquals(chunkId, anchor.path("chunkIds").get(0).asLong(),
                "anchor must carry the matched chunk id, actual=" + anchor);
        assertTrue(anchor.path("reanchoredFrom").isObject(),
                "the previous location must stay auditable on the anchor, actual=" + anchor);
        assertEquals(replacedDocumentId, anchor.path("reanchoredFrom").path("documentId").asLong());

        Map<String, Object> loss = jdbcTemplate.queryForMap(
                "SELECT resolved_at, reanchored_to, reanchor_reason FROM tp_requirement_anchor_audit "
                        + "WHERE requirement_id = ?", pointId);
        assertNotNull(loss.get("resolved_at"), "a successful reattachment must close the open loss");
        assertEquals(restoredDocumentId, ((Number) loss.get("reanchored_to")).longValue());
        assertNotNull(loss.get("reanchor_reason"));
    }

    /** A second run over the same target is a no-op: nothing is rewritten. */
    @Test
    void reanchorTwiceWritesNothingTheSecondTime() {
        long replacedDocumentId = insertDocument("原文档");
        long restoredDocumentId = insertDocument("替换文档");
        insertChunk(restoredDocumentId, 1, "下单",
                "用户在购物车选择商品并提交结算，系统生成待支付订单。");
        long pointId = insertRequirement("结算生成订单",
                "{\"documentId\":" + replacedDocumentId + ",\"chunkIds\":[999999999],"
                        + "\"evidence\":\"用户在购物车选择商品并提交结算\"}");
        insertOpenLoss(pointId, replacedDocumentId);

        assertEquals(Status.REANCHORED,
                anchorService.reanchor(pointId, restoredDocumentId).status());
        Object firstUpdatedAt = jdbcTemplate.queryForObject(
                "SELECT updated_at FROM tp_requirement WHERE id = ?", Object.class, pointId);
        Object firstResolvedAt = jdbcTemplate.queryForObject(
                "SELECT resolved_at FROM tp_requirement_anchor_audit WHERE requirement_id = ?",
                Object.class, pointId);

        Outcome second = anchorService.reanchor(pointId, restoredDocumentId);

        assertEquals(Status.UNCHANGED, second.status(),
                "the anchor already reads live chunks, the second run must not claim a change");
        assertEquals(firstUpdatedAt, jdbcTemplate.queryForObject(
                "SELECT updated_at FROM tp_requirement WHERE id = ?", Object.class, pointId),
                "an unchanged run must not touch the requirement row");
        assertEquals(firstResolvedAt, jdbcTemplate.queryForObject(
                "SELECT resolved_at FROM tp_requirement_anchor_audit WHERE requirement_id = ?",
                Object.class, pointId),
                "an unchanged run must not rewrite the ledger row");
    }

    /** Nothing matches: the loss stays open and the answer names where to recover. */
    @Test
    void unmatchedEvidenceKeepsTheLossOpenWithAPointer() {
        long replacedDocumentId = insertDocument("原文档");
        long unrelatedDocumentId = insertDocument("无关文档");
        insertChunk(unrelatedDocumentId, 1, "登录",
                "用户在登录页输入账号密码后进入工作台。");
        long pointId = insertRequirement("支付单自动生成",
                "{\"documentId\":" + replacedDocumentId + ",\"chunkIds\":[999999999],"
                        + "\"evidence\":\"提交订单后系统自动生成支付单\"}");
        insertOpenLoss(pointId, replacedDocumentId);

        Outcome outcome = anchorService.reanchor(pointId, unrelatedDocumentId);

        assertEquals(Status.NOT_FOUND, outcome.status());
        assertTrue(outcome.detail().contains("重新提取"),
                "the refusal must point at the recovery entry, actual=" + outcome.detail());
        assertNull(jdbcTemplate.queryForObject(
                "SELECT resolved_at FROM tp_requirement_anchor_audit WHERE requirement_id = ?",
                Object.class, pointId), "an unresolved loss must stay open in the ledger");
    }

    /** One pass close every open loss of the project and reports what is left. */
    @Test
    void projectSweepClosesOpenLossesAndReportsTheRemainder() {
        long replacedDocumentId = insertDocument("原文档");
        long restoredDocumentId = insertDocument("替换文档");
        insertChunk(restoredDocumentId, 1, "支付",
                "提交订单后系统自动生成支付单，并回调通知相关业务方。");
        long recoverable = insertRequirement("支付单自动生成",
                "{\"documentId\":" + replacedDocumentId + ",\"chunkIds\":[999999999],"
                        + "\"evidence\":\"提交订单后系统自动生成支付单\"}");
        long unmatched = insertRequirement("口令强度校验",
                "{\"documentId\":" + replacedDocumentId + ",\"chunkIds\":[999999999],"
                        + "\"evidence\":\"口令必须包含大小写字母与数字\"}");
        insertOpenLoss(recoverable, replacedDocumentId);
        insertOpenLoss(unmatched, replacedDocumentId);

        SweepResult sweep = anchorService.reanchorProject(projectId, restoredDocumentId);

        assertEquals(2, sweep.total());
        assertEquals(1, sweep.reanchored());
        assertEquals(1, sweep.notFound());
        assertEquals(0, sweep.unchanged());
        assertEquals(unmatched, sweep.unresolved().get(0).requirementId(),
                "the row that could not be matched must come back for a human");
        assertNotNull(sweep.unresolved().get(0).detail());
    }

    /** A mixed-source anchor (the declared document differs from the document
     *  that owns the recorded chunk) must not be answered as unchanged: the
     *  user-facing chunk door cannot render that chunk, so the single relink
     *  has to move the anchor onto a chunk that does read back. */
    @Test
    void mixedSourceAnchorIsRelocatedInsteadOfReportedUnchanged() {
        long declaredDocumentId = insertDocument("声明文档");
        long actualDocumentId = insertDocument("分块实际所属文档");
        long liveChunkId = insertChunk(actualDocumentId, 1, "支付",
                "提交订单后系统自动生成支付单，并回调通知相关业务方。");
        long pointId = insertRequirement("支付单自动生成",
                "{\"documentId\":" + declaredDocumentId + ",\"chunkIds\":[" + liveChunkId + "],"
                        + "\"evidence\":\"提交订单后系统自动生成支付单\"}");

        Outcome outcome = anchorService.reanchor(pointId, null);

        assertEquals(Status.REANCHORED, outcome.status(),
                "the chunk row lives in another document, so the anchor does not read back, actual="
                        + outcome.detail());
        assertEquals(actualDocumentId, outcome.targetDocumentId(),
                "the anchor must end on the document that owns the readable chunk");
        assertEquals(List.of(liveChunkId), outcome.chunkIds());
    }

    /** An anchor whose declared document row is gone must be relocated even
     *  when its recorded chunk ids still exist elsewhere: that is the exact
     *  state the user saw as "already readable, not changed" next to the
     *  unreadable-chunk fallback. */
    @Test
    void anchorWhoseDocumentRowIsGoneIsRelocatedInsteadOfReportedUnchanged() {
        long vanishedDocumentId = 987654321L;
        long restoredDocumentId = insertDocument("现有文档");
        long liveChunkId = insertChunk(restoredDocumentId, 1, "登录",
                "用户在登录页输入账号密码后进入工作台。");
        long pointId = insertRequirement("登录进入工作台",
                "{\"documentId\":" + vanishedDocumentId + ",\"chunkIds\":[" + liveChunkId + "],"
                        + "\"evidence\":\"用户在登录页输入账号密码后进入工作台\"}");

        Outcome outcome = anchorService.reanchor(pointId, null);

        assertEquals(Status.REANCHORED, outcome.status(),
                "a vanished document row cannot render any chunk, actual=" + outcome.detail());
        assertEquals(restoredDocumentId, outcome.targetDocumentId());
        assertEquals(List.of(liveChunkId), outcome.chunkIds());
    }

    /** The read-back gate stays the idempotency gate: an anchor that really does
     *  read back keeps answering unchanged, so a repeat run writes nothing. */
    @Test
    void readableAnchorAnswersUnchangedWithItsOwnDocument() {
        long documentId = insertDocument("现行文档");
        long chunkId = insertChunk(documentId, 1, "支付",
                "提交订单后系统自动生成支付单，并回调通知相关业务方。");
        long pointId = insertRequirement("支付单自动生成",
                "{\"documentId\":" + documentId + ",\"chunkIds\":[" + chunkId + "],"
                        + "\"evidence\":\"提交订单后系统自动生成支付单\"}");

        Outcome outcome = anchorService.reanchor(pointId, null);

        assertEquals(Status.UNCHANGED, outcome.status(), "actual=" + outcome.detail());
        assertEquals(documentId, outcome.targetDocumentId(),
                "an unchanged answer must name the document the anchor reads from");
        assertEquals(List.of(chunkId), outcome.chunkIds());
    }

    /** Write-side gate: chunks of another document are a mixed source and refused. */
    @Test
    void mixedSourceAnchorIsRefusedAndDanglingChunkIdsPass() {
        long declaredDocumentId = insertDocument("声明文档");
        long otherDocumentId = insertDocument("别的文档");
        long foreignChunkId = insertChunk(otherDocumentId, 1, "登录", "登录页说明。");

        ServiceException refused = assertThrows(ServiceException.class,
                () -> anchorService.assertAnchorOwnership(declaredDocumentId, List.of(foreignChunkId)));
        assertEquals("requirement.anchor.mixed_source", refused.getMessageKey());
        assertTrue(refused.getMessage().contains(String.valueOf(foreignChunkId)),
                "the refusal must name the offending chunk, actual=" + refused.getMessage());

        anchorService.assertAnchorOwnership(declaredDocumentId, List.of(999999999L));
        anchorService.assertAnchorOwnership(declaredDocumentId, List.of());
        anchorService.assertAnchorOwnership(null, List.of(foreignChunkId));
    }

    private long insertDocument(String name) {
        Long id = jdbcTemplate.queryForObject(
                "INSERT INTO tp_document (project_id, name, file_type, file_hash, size_bytes, status) "
                        + "VALUES (?, ?, 'docx', ?, 1, 1) RETURNING id",
                Long.class, projectId, name, "reanchor-fixture-" + UUID.randomUUID());
        createdDocumentIds.add(id);
        return id;
    }

    private long insertChunk(long documentId, int seq, String chapter, String content) {
        return jdbcTemplate.queryForObject(
                "INSERT INTO tp_document_chunk (document_id, chapter, seq, content) "
                        + "VALUES (?, ?, ?, ?) RETURNING id",
                Long.class, documentId, chapter, seq, content);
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

    private void insertOpenLoss(long requirementId, long anchorDocumentId) {
        jdbcTemplate.update(
                "INSERT INTO tp_requirement_anchor_audit (requirement_id, anchor_document_id, reason) "
                        + "VALUES (?, ?, 'source-document-deleted') ON CONFLICT DO NOTHING",
                requirementId, anchorDocumentId);
    }
}
