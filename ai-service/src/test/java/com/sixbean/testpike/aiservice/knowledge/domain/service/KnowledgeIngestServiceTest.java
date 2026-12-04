package com.sixbean.testpike.aiservice.knowledge.domain.service;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.knowledge.domain.component.FakeEmbeddingModel;
import com.sixbean.testpike.aiservice.knowledge.domain.component.KnowledgeChunkMetadataUpdater;
import com.sixbean.testpike.aiservice.knowledge.domain.component.KnowledgeMetadataFields;
import com.sixbean.testpike.aiservice.knowledge.domain.component.KnowledgeVectorStoreTestConfig;
import com.sixbean.testpike.common.mq.AiKbIngestMessage;
import com.sixbean.testpike.common.mq.CaseIngestEventMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;


@SpringBootTest
@Import(KnowledgeVectorStoreTestConfig.class)
class KnowledgeIngestServiceTest {

    
    private static final long PROJECT_ID = 987_654_321L;
    private static final long DOCUMENT_ID = 987_000_001L;

    @Autowired
    private KnowledgeIngestService ingestService;

    @Autowired
    private VectorStore vectorStore;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private CoreGateway coreGateway;

    @AfterEach
    void cleanup() {
        jdbcTemplate.update("DELETE FROM knowledge.tp_knowledge_chunk WHERE metadata->>'project_id' = ?",
                String.valueOf(PROJECT_ID));
        jdbcTemplate.update("DELETE FROM public.tp_knowledge_doc WHERE project_id = ?", PROJECT_ID);
    }

    private void stubChunks(List<Map<String, Object>> chunks) {
        when(coreGateway.getDocumentChunks(DOCUMENT_ID)).thenReturn(chunks);
        when(coreGateway.getDocument(DOCUMENT_ID)).thenReturn(
                Map.of("id", DOCUMENT_ID, "projectId", PROJECT_ID, "name", "登录模块测试规范"));
        when(coreGateway.getProject(anyLong()))
                .thenReturn(new CoreGateway.ProjectBrief(PROJECT_ID, "kb-test", "zh-CN", 1));
    }

    private AiKbIngestMessage message() {
        return new AiKbIngestMessage(DOCUMENT_ID, PROJECT_ID, 1L, 1L, null);
    }


    private static final long REQUIREMENT_ID = 987_000_050L;

    private void stubRequirement(String acceptanceCriteria) {
        when(coreGateway.getRequirement(REQUIREMENT_ID)).thenReturn(
                new CoreGateway.RequirementBrief(REQUIREMENT_ID, "登录验证码需求", acceptanceCriteria));
        when(coreGateway.getProject(anyLong()))
                .thenReturn(new CoreGateway.ProjectBrief(PROJECT_ID, "kb-test", "zh-CN", 1));
    }

    private CaseIngestEventMessage requirementMessage(String eventType, int version) {
        return new CaseIngestEventMessage(eventType, null, PROJECT_ID, 1L, null,
                null, null, null, null, 1_700_000_000_000L, null, REQUIREMENT_ID, version);
    }

    @Test
    void requirementIngestMarksLedgerAsRequirementAndMasksAcceptanceCriteria() {
        stubRequirement("手机号 13812345678 收取验证码，邮箱 zhangsan@example.com 通知");

        ingestService.ingestRequirement(requirementMessage("REVIEW_PASSED", 1));

        String ledgerType = jdbcTemplate.queryForObject(
                "select source_type from tp_knowledge_doc where project_id = ? and source_ref = ?",
                String.class, PROJECT_ID, REQUIREMENT_ID);
        assertEquals("REQUIREMENT", ledgerType, "ledger source type REQUIREMENT for requirement ingest");
        String content = jdbcTemplate.queryForObject(
                "select content from tp_knowledge_doc where project_id = ? and source_ref = ?",
                String.class, PROJECT_ID, REQUIREMENT_ID);
        assertTrue(content.contains("138****5678"), "acceptance criteria masked before ingest (E5 rule)");
        assertFalse(content.contains("13812345678"), "raw phone number must not remain");
        Integer vectorRows = jdbcTemplate.queryForObject(
                "select count(*) from knowledge.tp_knowledge_chunk where metadata->>'project_id' = ?"
                        + " and metadata->>'source_type' = 'REQUIREMENT'",
                Integer.class, String.valueOf(PROJECT_ID));
        assertEquals(1, vectorRows, "one requirement = one vector chunk per granularity table");
    }

    @Test
    void requirementReIngestUpsertsLedgerAndReplacesVectorRow() {
        stubRequirement("第一版验收标准");
        ingestService.ingestRequirement(requirementMessage("REVIEW_PASSED", 1));
        Long firstId = jdbcTemplate.queryForObject(
                "select id from tp_knowledge_doc where project_id = ? and source_ref = ?",
                Long.class, PROJECT_ID, REQUIREMENT_ID);

        stubRequirement("第二版验收标准 更细");
        ingestService.ingestRequirement(requirementMessage("REVIEW_PASSED", 2));

        Integer rows = jdbcTemplate.queryForObject(
                "select count(*) from tp_knowledge_doc where project_id = ? and source_ref = ?",
                Integer.class, PROJECT_ID, REQUIREMENT_ID);
        assertEquals(1, rows, "re-ingest of same source keeps one ledger row (upsert single source)");
        String latest = jdbcTemplate.queryForObject(
                "select content from tp_knowledge_doc where id = ?", String.class, firstId);
        assertTrue(latest.contains("第二版"), "re-ingest keeps the newest content"); // no-cjk-keep: second-edition marker is the CJK corpus fixture
        Integer revision = jdbcTemplate.queryForObject(
                "select revision from tp_knowledge_doc where id = ?", Integer.class, firstId);
        assertEquals(2, revision, "content rewrite advances the ledger revision");
        Integer vectorRows = jdbcTemplate.queryForObject(
                "select count(*) from knowledge.tp_knowledge_chunk where metadata->>'doc_id' = ?",
                Integer.class, String.valueOf(firstId));
        assertEquals(1, vectorRows, "vector rows replaced per doc_id, always exactly one (residue is a defect)");
    }

    @Test
    void requirementRetireSoftMarksLedgerAndPurgesVectors() {
        stubRequirement("待下线验收标准");
        ingestService.ingestRequirement(requirementMessage("REVIEW_PASSED", 1));
        Long docId = jdbcTemplate.queryForObject(
                "select id from tp_knowledge_doc where project_id = ? and source_ref = ?",
                Long.class, PROJECT_ID, REQUIREMENT_ID);

        ingestService.retireRequirement(REQUIREMENT_ID);

        String status = jdbcTemplate.queryForObject(
                "select status from tp_knowledge_doc where id = ?", String.class, docId);
        assertEquals("INACTIVE", status, "retire soft-marks the ledger row (same baseline as cleanupCase)");
        Integer vectorRows = jdbcTemplate.queryForObject(
                "select count(*) from knowledge.tp_knowledge_chunk where metadata->>'doc_id' = ?",
                Integer.class, String.valueOf(docId));
        assertEquals(0, vectorRows, "retire deletes vectors physically (search-unreachable, blocks AI self-poisoning)");
    }

    @Test
    void retireUnknownRequirementIsIdempotentNoOp() {
        ingestService.retireRequirement(987_000_099L);

        Integer rows = jdbcTemplate.queryForObject(
                "select count(*) from tp_knowledge_doc where project_id = ? and source_ref = ?",
                Integer.class, PROJECT_ID, 987_000_099L);
        assertEquals(0, rows, "no ledger row means zero writes");
    }

    
    @Test
    void ddlDictCategoryPassesSourceTypeThroughLedgerAndVector() {
        stubChunks(List.of(Map.of("chapter", "订单库", "seq", 1,
                "content", "orders 表 status 列枚举 0=待支付")));

        ingestService.ingest(new AiKbIngestMessage(DOCUMENT_ID, PROJECT_ID, 1L, 1L, "DDL_DICT"));

        String ledgerType = jdbcTemplate.queryForObject(
                "select source_type from tp_knowledge_doc where project_id = ? and source_ref = ?",
                String.class, PROJECT_ID, DOCUMENT_ID);
        assertEquals("DDL_DICT", ledgerType, "ledger source type passes through (not hardcoded TEST_SPEC)");
        String vectorType = jdbcTemplate.queryForObject(
                "select metadata->>'source_type' from knowledge.tp_knowledge_chunk"
                        + " where metadata->>'project_id' = ?",
                String.class, String.valueOf(PROJECT_ID));
        assertEquals("DDL_DICT", vectorType, "vector metadata passes through");
    }

    
    @Test
    void nullCategoryFallsBackToTestSpec() {
        stubChunks(List.of(Map.of("chapter", "登录", "seq", 1, "content", "错误提示须为人话中文")));

        ingestService.ingest(message());

        String ledgerType = jdbcTemplate.queryForObject(
                "select source_type from tp_knowledge_doc where project_id = ? and source_ref = ?",
                String.class, PROJECT_ID, DOCUMENT_ID);
        assertEquals("TEST_SPEC", ledgerType, "null category falls back to TEST_SPEC (legacy message compatible)");
    }

    
    @Test
    void requirementDocCategoryMapsOntoTestSpecWithoutNewLedgerValue() {
        stubChunks(List.of(Map.of("chapter", "订单需求", "seq", 1,
                "content", "下单后 30 分钟未支付自动关闭")));

        ingestService.ingest(new AiKbIngestMessage(DOCUMENT_ID, PROJECT_ID, 1L, 1L,
                "REQUIREMENT_DOC"));

        String ledgerType = jdbcTemplate.queryForObject(
                "select source_type from tp_knowledge_doc where project_id = ? and source_ref = ?",
                String.class, PROJECT_ID, DOCUMENT_ID);
        assertEquals("TEST_SPEC", ledgerType,
                "requirement docs share the test-spec retrieval surface (mapping, not unknown fallback)");
        String vectorType = jdbcTemplate.queryForObject(
                "select metadata->>'source_type' from knowledge.tp_knowledge_chunk"
                        + " where metadata->>'project_id' = ?",
                String.class, String.valueOf(PROJECT_ID));
        assertEquals("TEST_SPEC", vectorType, "vector metadata maps to the same side");
    }

    @Test
    void twoChunkIngestWritesActiveLedgerAndCompleteVectorMetadata() {
        stubChunks(List.of(
                Map.of("chapter", "登录模块", "seq", 1, "content", "接口命名须用动宾结构"),
                Map.of("chapter", "登录模块", "seq", 2, "content", "错误提示须为人话中文")));

        ingestService.ingest(message());

        Integer ledgerRows = jdbcTemplate.queryForObject(
                "select count(*) from tp_knowledge_doc where project_id = ? and source_ref = ?"
                        + " and source_type = 'TEST_SPEC' and status = 'ACTIVE'",
                Integer.class, PROJECT_ID, DOCUMENT_ID);
        assertEquals(1, ledgerRows, "single ledger entry row (uq_kb_doc_entity key shape)");

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "select content, metadata->>'doc_id' as doc_id,"
                        + " metadata->>'chunk_index' as chunk_index,"
                        + " metadata->>'title' as title, metadata->>'lang' as lang,"
                        + " metadata->>'source_type' as source_type,"
                        + " metadata->>'status' as status, metadata->>'excellent' as excellent,"
                        + " metadata->>'pack_id' as pack_id, metadata->>'case_id' as case_id"
                        + " from knowledge.tp_knowledge_chunk"
                        + " where metadata->>'project_id' = ?"
                        + " order by (metadata->>'chunk_index')::int",
                String.valueOf(PROJECT_ID));
        assertEquals(2, rows.size(), "two chunks produce two vector rows (chunk boundary reuses F1 block)");
        Long ledgerId = jdbcTemplate.queryForObject(
                "select id from tp_knowledge_doc where project_id = ?", Long.class, PROJECT_ID);
        Map<String, Object> meta = rows.get(0);
        assertEquals(String.valueOf(ledgerId), meta.get("doc_id"),
                "vector doc_id links to the ledger row, not tp_document.id");
        assertEquals("1", meta.get("chunk_index"));
        assertEquals("登录模块", meta.get("title"));
        assertEquals("zh-CN", meta.get("lang"), "lang carries the project default language");
        assertEquals("TEST_SPEC", meta.get("source_type"));
        assertEquals(KnowledgeMetadataFields.ACTIVE, meta.get("status"));
        assertEquals("false", meta.get("excellent"), "document-sourced rows keep excellent false");
        assertEquals("0", meta.get("pack_id"));
        assertEquals("0", meta.get("case_id"));

        List<org.springframework.ai.document.Document> hits = vectorStore.similaritySearch(
                SearchRequest.builder()
                        .query("命名")
                        .filterExpression("project_id == " + PROJECT_ID
                                + " && status == '" + KnowledgeMetadataFields.ACTIVE + "'")
                        .topK(10).build());
        assertEquals(2, hits.size(), "filterExpression search reaches both rows (write path matches filter keys)");
    }

    @Test
    void phoneAndEmailAreMaskedPerChunkBeforeIngest() {
        stubChunks(List.of(Map.of("chapter", "联系人", "seq", 1,
                "content", "如有疑问联系 13812345678 或 zhangsan@example.com")));

        ingestService.ingest(message());

        String content = jdbcTemplate.queryForObject(
                "select content from knowledge.tp_knowledge_chunk where metadata->>'project_id' = ?",
                String.class, String.valueOf(PROJECT_ID));
        assertTrue(content.contains("138****5678"), "phone number masked before vector write (E5 rule)");
        assertTrue(content.contains("z***@example.com"), "email masked before vector write (E5 rule)");
        assertFalse(content.contains("13812345678"), "raw value must not remain");
        String ledgerContent = jdbcTemplate.queryForObject(
                "select content from tp_knowledge_doc where project_id = ?", String.class, PROJECT_ID);
        assertFalse(ledgerContent.contains("13812345678"), "ledger content is masked too (rebuild authority)");
    }

    @Test
    void repeatedIngestKeepsOneLedgerRowAndLatestVector() {
        stubChunks(List.of(Map.of("chapter", "登录模块", "seq", 1, "content", "旧内容")));
        ingestService.ingest(message());

        stubChunks(List.of(Map.of("chapter", "登录模块", "seq", 1, "content", "新内容升级")));
        ingestService.ingest(message());

        Integer ledgerRows = jdbcTemplate.queryForObject(
                "select count(*) from tp_knowledge_doc where project_id = ?", Integer.class, PROJECT_ID);
        assertEquals(1, ledgerRows, "re-ingest of the same document never adds a second ledger row");
        String ledgerContent = jdbcTemplate.queryForObject(
                "select content from tp_knowledge_doc where project_id = ?", String.class, PROJECT_ID);
        assertEquals("新内容升级", ledgerContent, "ledger content overwritten with the latest"); // no-cjk-keep: latest-content marker is the CJK corpus fixture

        List<Map<String, Object>> vectorRows = jdbcTemplate.queryForList(
                "select content from knowledge.tp_knowledge_chunk where metadata->>'project_id' = ?",
                String.valueOf(PROJECT_ID));
        assertEquals(1, vectorRows.size(), "old vector row removed with zero residue");
        assertEquals("新内容升级", vectorRows.get(0).get("content"));
    }

    @Test
    void ingestWithZeroChunksIsHarmlessNoOp() {
        stubChunks(List.of());
        ingestService.ingest(message());
        Integer ledgerRows = jdbcTemplate.queryForObject(
                "select count(*) from tp_knowledge_doc where project_id = ?", Integer.class, PROJECT_ID);
        assertEquals(0, ledgerRows, "no chunk means no action (document not final yet, redelivery suffices)");
    }


    private static final long CASE_ID = 987_000_002L;

    private void stubCase(Map<String, Object> detail, List<Map<String, Object>> tags) {
        when(coreGateway.getCase(CASE_ID)).thenReturn(detail);
        when(coreGateway.getCaseTags(CASE_ID)).thenReturn(tags);
        when(coreGateway.getProject(anyLong()))
                .thenReturn(new CoreGateway.ProjectBrief(PROJECT_ID, "kb-test", "zh-CN", 1));
    }

    private CaseIngestEventMessage caseMessage(int version) {
        return new CaseIngestEventMessage("REVIEW_CHANGED", CASE_ID, PROJECT_ID, 1L, "PASS",
                null, null, null, null, 1_700_000_000_000L, version);
    }

    private Map<String, Object> caseDetail() {
        return Map.of("id", CASE_ID, "caseNo", "TC-LOGIN-001", "projectId", PROJECT_ID,
                "title", "登录成功用例", "precondition", "用户已注册",
                "expectedResult", "跳转首页", "version", 3,
                "steps", List.of(
                        Map.of("id", 1L, "stepNo", 1, "description", "输入账号 admin", "isAssert", 0),
                        Map.of("id", 2L, "stepNo", 2, "description", "提示欢迎回来", "isAssert", 1)));
    }

    @Test
    void caseIngestWritesTestCaseLedgerAndSingleChunkWithTagsAndSteps() {
        stubCase(caseDetail(), List.of(Map.of("id", 10L, "name", "冒烟"),
                Map.of("id", 11L, "name", "登录")));

        ingestService.ingestCase(caseMessage(3));

        Integer ledgerRows = jdbcTemplate.queryForObject(
                "select count(*) from tp_knowledge_doc where project_id = ? and source_ref = ?"
                        + " and source_type = 'TEST_CASE' and status = 'ACTIVE'",
                Integer.class, PROJECT_ID, CASE_ID);
        assertEquals(1, ledgerRows, "case ledger row (uq_kb_doc_entity key = TEST_CASE+project+caseId)");

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "select content, metadata->>'doc_id' as doc_id,"
                        + " metadata->>'case_id' as case_id,"
                        + " metadata->>'chunk_index' as chunk_index,"
                        + " metadata->>'source_type' as source_type,"
                        + " metadata->>'excellent' as excellent,"
                        + " metadata->>'status' as status"
                        + " from knowledge.tp_knowledge_chunk"
                        + " where metadata->>'project_id' = ?",
                String.valueOf(PROJECT_ID));
        assertEquals(1, rows.size(), "whole accepted case = one chunk per granularity table");
        Map<String, Object> row = rows.get(0);
        assertEquals(String.valueOf(CASE_ID), row.get("case_id"));
        assertEquals("1", row.get("chunk_index"));
        assertEquals("TEST_CASE", row.get("source_type"));
        assertEquals("false", row.get("excellent"), "fresh ingest seeds excellent false (D3 wording)");
        String content = String.valueOf(row.get("content"));
        assertTrue(content.contains("输入账号 admin"), "step text lands in the chunk"); // no-cjk-keep: step text is the CJK corpus fixture
        assertTrue(content.contains("提示欢迎回来（断言）") || content.contains("断言"),
                "assertion step gets the assertion marker");
        assertTrue(content.contains("冒烟、登录"), "tags joined from the getCaseTags chain (not degraded)"); // no-cjk-keep: tag names are the CJK corpus fixture
    }

    @Test
    void caseReIngestReplacesVectorKeepingOneLedgerRow() {
        stubCase(caseDetail(), List.of(Map.of("id", 10L, "name", "冒烟")));
        ingestService.ingestCase(caseMessage(3));

        Map<String, Object> edited = new java.util.HashMap<>(caseDetail());
        edited.put("title", "登录成功用例V2");
        edited.put("steps", List.of(Map.of("id", 1L, "stepNo", 1, "description", "新内容步骤", "isAssert", 0)));
        stubCase(edited, List.of());
        ingestService.ingestCase(caseMessage(4));

        Integer ledgerRows = jdbcTemplate.queryForObject(
                "select count(*) from tp_knowledge_doc where project_id = ?", Integer.class, PROJECT_ID);
        assertEquals(1, ledgerRows, "newer version of the same case never adds a ledger row");
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "select content from knowledge.tp_knowledge_chunk where metadata->>'project_id' = ?",
                String.valueOf(PROJECT_ID));
        assertEquals(1, rows.size(), "old vector row removed, newest passed version kept");
        assertTrue(String.valueOf(rows.get(0).get("content")).contains("新内容步骤"));
    }

    @Test
    void caseBodyPhoneIsMaskedBeforeIngest() {
        Map<String, Object> detail = new java.util.HashMap<>(caseDetail());
        detail.put("precondition", "测试账号 13812345678 已注册");
        stubCase(detail, List.of());

        ingestService.ingestCase(caseMessage(3));

        String content = jdbcTemplate.queryForObject(
                "select content from knowledge.tp_knowledge_chunk where metadata->>'project_id' = ?",
                String.class, String.valueOf(PROJECT_ID));
        assertTrue(content.contains("138****5678"), "E5 masking applied before write (same rule)");
        assertFalse(content.contains("13812345678"), "raw value must not remain");
    }

    @Test
    void unreachableTagSourceDegradesToEmptyTagsWithoutBlockingIngest() {
        when(coreGateway.getCase(CASE_ID)).thenReturn(caseDetail());
        when(coreGateway.getCaseTags(CASE_ID)).thenThrow(new IllegalStateException("core 不可达"));
        when(coreGateway.getProject(anyLong()))
                .thenReturn(new CoreGateway.ProjectBrief(PROJECT_ID, "kb-test", "zh-CN", 1));

        ingestService.ingestCase(caseMessage(3));

        Integer rows = jdbcTemplate.queryForObject(
                "select count(*) from knowledge.tp_knowledge_chunk where metadata->>'project_id' = ?",
                Integer.class, String.valueOf(PROJECT_ID));
        assertEquals(1, rows, "tag fetch failure degrades to empty tags without blocking ingest (warn, not silent)");
    }

    @Test
    void excellentFlagUpdatePatchesMetadataWithoutReEmbedding() {
        stubCase(caseDetail(), List.of(Map.of("id", 10L, "name", "冒烟")));
        ingestService.ingestCase(caseMessage(3));

        KnowledgeChunkMetadataUpdater updater =
                new KnowledgeChunkMetadataUpdater(new NamedParameterJdbcTemplate(jdbcTemplate));
        int updated = updater.updateCaseMetadata(
                KnowledgeMetadataFields.EXCELLENT, "true", CASE_ID);
        assertEquals(1, updated, "excellent direct update hits exactly one row");

        Map<String, Object> row = jdbcTemplate.queryForMap(
                "select content, metadata->>'excellent' as excellent"
                        + " from knowledge.tp_knowledge_chunk where metadata->>'case_id' = ?",
                String.valueOf(CASE_ID));
        assertEquals("true", row.get("excellent"));
        assertTrue(String.valueOf(row.get("content")).contains("输入账号 admin"),
                "only metadata updated, content not re-vectorized (no second row produced)");

        Integer rowCount = jdbcTemplate.queryForObject(
                "select count(*) from knowledge.tp_knowledge_chunk where metadata->>'project_id' = ?",
                Integer.class, String.valueOf(PROJECT_ID));
        assertEquals(1, rowCount, "direct patch never adds vector rows");

        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> updater.updateCaseMetadata("title", "\"x\"", CASE_ID),
                "non-whitelist metadata key rejected (blocks arbitrary metadata injection)");
    }


    private Map<String, Object> caseDetailWith(int excellent, int status) {
        Map<String, Object> detail = new java.util.HashMap<>(caseDetail());
        detail.put("excellent", excellent);
        detail.put("status", status);
        return detail;
    }

    private String excellentMetadataValue() {
        return jdbcTemplate.queryForObject(
                "select metadata->>'excellent' from knowledge.tp_knowledge_chunk where metadata->>'case_id' = ?",
                String.class, String.valueOf(CASE_ID));
    }

    @Test
    void passedAndExcellentCaseIngestCarriesTrueExcellentMetadata() {
        stubCase(caseDetailWith(1, 3), List.of());
        ingestService.ingestCase(caseMessage(3));

        assertEquals("true", excellentMetadataValue(), "passed+excellent ingest carries the true value into metadata");
    }

    @Test
    void excellentFlagTogglesPatchActiveLedgerMetadataInPlace() {
        stubCase(caseDetailWith(0, 3), List.of());
        ingestService.ingestCase(caseMessage(3));

        stubCase(caseDetailWith(1, 3), List.of());
        ingestService.applyExcellentFlag(new CaseIngestEventMessage("REVIEW_CHANGED", CASE_ID,
                PROJECT_ID, 1L, "EXCELLENT", null, null, null, null, 1_700_000_000_000L, 4));

        assertEquals("true", excellentMetadataValue(), "ACTIVE ledger hit patched via jsonb_set in place");
        Integer vectorRows = jdbcTemplate.queryForObject(
                "select count(*) from knowledge.tp_knowledge_chunk where metadata->>'case_id' = ?",
                Integer.class, String.valueOf(CASE_ID));
        assertEquals(1, vectorRows, "in-place patch never produces a second vector row");

        stubCase(caseDetailWith(0, 3), List.of());
        ingestService.applyExcellentFlag(new CaseIngestEventMessage("REVIEW_CHANGED", CASE_ID,
                PROJECT_ID, 1L, "EXCELLENT", null, null, null, null, 1_700_000_000_000L, 5));
        assertEquals("false", excellentMetadataValue(), "unmark toggles back to false on the same in-place path");
    }

    @Test
    void excellentFlagFallsBackToReIngestWhenNoActiveLedger() {
        stubCase(caseDetailWith(0, 3), List.of());
        ingestService.ingestCase(caseMessage(3));
        ingestService.cleanupCase(CASE_ID);

        stubCase(caseDetailWith(1, 3), List.of());
        ingestService.applyExcellentFlag(new CaseIngestEventMessage("REVIEW_CHANGED", CASE_ID,
                PROJECT_ID, 1L, "EXCELLENT", null, null, null, null, 1_700_000_000_000L, 4));

        String ledgerStatus = jdbcTemplate.queryForObject(
                "select status from tp_knowledge_doc where source_type = 'TEST_CASE' and source_ref = ?",
                String.class, CASE_ID);
        assertEquals("ACTIVE", ledgerStatus, "fallback re-ingest revives the ledger row");
        Integer vectorRows = jdbcTemplate.queryForObject(
                "select count(*) from knowledge.tp_knowledge_chunk where metadata->>'case_id' = ?",
                Integer.class, String.valueOf(CASE_ID));
        assertEquals(1, vectorRows, "fallback re-ingest restores the vector row");
        assertEquals("true", excellentMetadataValue(), "fallback path carries the true value too (factory arg = detail excellent)");
    }

    @Test
    void excellentFlagSkipsWhenNoLedgerAndNotPassed() {
        stubCase(caseDetailWith(1, 1), List.of());
        ingestService.applyExcellentFlag(new CaseIngestEventMessage("REVIEW_CHANGED", CASE_ID,
                PROJECT_ID, 1L, "EXCELLENT", null, null, null, null, 1_700_000_000_000L, 2));

        Integer ledgerRows = jdbcTemplate.queryForObject(
                "select count(*) from tp_knowledge_doc where project_id = ?", Integer.class, PROJECT_ID);
        assertEquals(0, ledgerRows, "not-passed with no ledger means no target: log skip, no fallback ingest");
    }

    @Test
    void ingestSwitchOffBlocksFallbackReIngestWithoutActiveLedger() {
        stubCase(caseDetailWith(1, 3), List.of());
        when(coreGateway.getProject(anyLong()))
                .thenReturn(new CoreGateway.ProjectBrief(PROJECT_ID, "kb-test", "zh-CN", 0));
        ingestService.applyExcellentFlag(new CaseIngestEventMessage("REVIEW_CHANGED", CASE_ID,
                PROJECT_ID, 1L, "EXCELLENT", null, null, null, null, 1_700_000_000_000L, 3));

        Integer ledgerRows = jdbcTemplate.queryForObject(
                "select count(*) from tp_knowledge_doc where project_id = ?", Integer.class, PROJECT_ID);
        assertEquals(0, ledgerRows, "switch off with no row keeps the gate closed (no bypass ingest)");
    }

    @Test
    void ingestSwitchOffStillUpdatesActiveLedgerMetadataForUnmark() {
        stubCase(caseDetailWith(0, 3), List.of());
        ingestService.ingestCase(caseMessage(3));
        when(coreGateway.getProject(anyLong()))
                .thenReturn(new CoreGateway.ProjectBrief(PROJECT_ID, "kb-test", "zh-CN", 0));

        stubCase(caseDetailWith(1, 3), List.of());
        ingestService.applyExcellentFlag(new CaseIngestEventMessage("REVIEW_CHANGED", CASE_ID,
                PROJECT_ID, 1L, "EXCELLENT", null, null, null, null, 1_700_000_000_000L, 4));

        assertEquals("true", excellentMetadataValue(), "switch off still patches ACTIVE ledger metadata (historical marks stay removable)");
    }


    @Test
    void caseCleanupPurgesVectorsAndSoftMarksLedgerWithContent() {
        stubCase(caseDetail(), List.of(Map.of("id", 10L, "name", "冒烟")));
        ingestService.ingestCase(caseMessage(3));

        ingestService.cleanupCase(CASE_ID);

        Integer vectorRows = jdbcTemplate.queryForObject(
                "select count(*) from knowledge.tp_knowledge_chunk where metadata->>'case_id' = ?",
                Integer.class, String.valueOf(CASE_ID));
        assertEquals(0, vectorRows, "leaving passed state cleans vectors immediately");
        Map<String, Object> ledger = jdbcTemplate.queryForMap(
                "select status, content from tp_knowledge_doc where project_id = ?"
                        + " and source_type = 'TEST_CASE' and source_ref = ?",
                PROJECT_ID, CASE_ID);
        assertEquals("INACTIVE", ledger.get("status"), "ledger soft-retained for rebuild/audit");
        assertTrue(String.valueOf(ledger.get("content")).contains("输入账号 admin"),
                "ledger content preserved (rebuild path is purely ledger-driven)");
    }

    @Test
    void reIngestAfterCleanupRevivesLedgerAndVectors() {
        stubCase(caseDetail(), List.of());
        ingestService.ingestCase(caseMessage(3));
        ingestService.cleanupCase(CASE_ID);

        ingestService.ingestCase(caseMessage(4));

        String status = jdbcTemplate.queryForObject(
                "select status from tp_knowledge_doc where project_id = ?"
                        + " and source_type = 'TEST_CASE' and source_ref = ?",
                String.class, PROJECT_ID, CASE_ID);
        assertEquals("ACTIVE", status, "re-ingest revives the ledger keeping the newest passed version");
        Integer vectorRows = jdbcTemplate.queryForObject(
                "select count(*) from knowledge.tp_knowledge_chunk where metadata->>'case_id' = ?",
                Integer.class, String.valueOf(CASE_ID));
        assertEquals(1, vectorRows);
    }

    @Test
    void cleanupUnknownCaseIsHarmlessNoOp() {
        ingestService.cleanupCase(987_999_999L);

        Integer ledgerRows = jdbcTemplate.queryForObject(
                "select count(*) from tp_knowledge_doc where project_id = ?",
                Integer.class, PROJECT_ID);
        assertEquals(0, ledgerRows);
    }


    @Autowired
    private EmbeddingModel embeddingModel;

    private FakeEmbeddingModel fakeModel() {
        return (FakeEmbeddingModel) embeddingModel;
    }

    @Test
    void batchEmbeddingFailureKeepsLedgerStatusAndOldVectors() {
        stubChunks(List.of(Map.of("chapter", "登录模块", "seq", 1, "content", "旧内容基线")));
        ingestService.ingest(message());

        FakeEmbeddingModel holder = fakeModel();
        try {
            holder.failOnMarker = "批内失败标记";
            stubChunks(List.of(
                    Map.of("chapter", "登录模块", "seq", 1, "content", "新内容甲"),
                    Map.of("chapter", "登录模块", "seq", 2, "content", "新内容乙批内失败标记")));
            org.junit.jupiter.api.Assertions.assertThrows(Exception.class,
                    () -> ingestService.ingest(message()),
                    "in-batch embedding failure must propagate (MQ requeue/DLX basis, silent swallow forbidden)");

            Map<String, Object> ledger = jdbcTemplate.queryForMap(
                    "select status, content from tp_knowledge_doc where project_id = ?", PROJECT_ID);
            assertEquals("ACTIVE", ledger.get("status"), "existing ledger status never drifts on a failed round");
            assertEquals("旧内容基线", ledger.get("content"),
                    "ledger content never half-written to the new batch (all-or-nothing)");
            List<Map<String, Object>> vectorRows = jdbcTemplate.queryForList(
                    "select content from knowledge.tp_knowledge_chunk where metadata->>'project_id' = ?",
                    String.valueOf(PROJECT_ID));
            assertEquals(1, vectorRows.size(), "old vector rows survive the failed round (delete+insert share one atomic scope)");
            assertEquals("旧内容基线", vectorRows.get(0).get("content"));
        } finally {
            holder.failOnMarker = null;
        }
    }

    @Test
    void retryAfterBatchFailureConvergesIdempotently() {
        stubChunks(List.of(Map.of("chapter", "登录模块", "seq", 1, "content", "旧内容基线")));
        ingestService.ingest(message());

        FakeEmbeddingModel holder = fakeModel();
        try {
            holder.failOnMarker = "批内失败标记";
            stubChunks(List.of(
                    Map.of("chapter", "登录模块", "seq", 1, "content", "新内容甲"),
                    Map.of("chapter", "登录模块", "seq", 2, "content", "带批内失败标记的块")));
            org.junit.jupiter.api.Assertions.assertThrows(Exception.class,
                    () -> ingestService.ingest(message()));
        } finally {
            holder.failOnMarker = null;
        }

        stubChunks(List.of(
                Map.of("chapter", "登录模块", "seq", 1, "content", "新内容甲"),
                Map.of("chapter", "登录模块", "seq", 2, "content", "修复后的块")))
        ;
        ingestService.ingest(message());

        Integer ledgerRows = jdbcTemplate.queryForObject(
                "select count(*) from tp_knowledge_doc where project_id = ?", Integer.class, PROJECT_ID);
        assertEquals(1, ledgerRows, "retry converges the whole batch without adding a ledger row (idempotent key path)");
        String ledgerContent = jdbcTemplate.queryForObject(
                "select content from tp_knowledge_doc where project_id = ?", String.class, PROJECT_ID);
        assertTrue(ledgerContent.contains("新内容甲") && ledgerContent.contains("修复后的块"),
                "ledger holds the newest complete batch");
        List<Map<String, Object>> vectorRows = jdbcTemplate.queryForList(
                "select content from knowledge.tp_knowledge_chunk where metadata->>'project_id' = ?"
                        + " order by (metadata->>'chunk_index')::int",
                String.valueOf(PROJECT_ID));
        assertEquals(2, vectorRows.size(), "retry writes exactly two rows with zero residue");
        assertEquals("新内容甲", vectorRows.get(0).get("content"));
        assertEquals("修复后的块", vectorRows.get(1).get("content"));
    }
    
    @Test
    void projectCleanupRetiresBothLedgersAndDeletesAllVectors() {
        stubChunks(List.of(Map.of("chapter", "登录模块", "seq", 1, "content", "接口命名规范")));
        ingestService.ingest(message());
        stubCase(caseDetail(), List.of());
        ingestService.ingestCase(caseMessage(3));

        ingestService.cleanupProject(PROJECT_ID);

        Integer vectorRows = jdbcTemplate.queryForObject(
                "select count(*) from knowledge.tp_knowledge_chunk where metadata->>'project_id' = ?",
                Integer.class, String.valueOf(PROJECT_ID));
        assertEquals(0, vectorRows, "project cleanup deletes vectors of both document and case paths");
        Integer activeRows = jdbcTemplate.queryForObject(
                "select count(*) from tp_knowledge_doc where project_id = ? and status = 'ACTIVE'",
                Integer.class, PROJECT_ID);
        assertEquals(0, activeRows, "both ledger paths soft-retired");
        Integer ledgerRows = jdbcTemplate.queryForObject(
                "select count(*) from tp_knowledge_doc where project_id = ?", Integer.class, PROJECT_ID);
        assertEquals(2, ledgerRows, "retired rows kept for rebuild/audit");
    }

    /**
 * Ledger revision counter : the first ingest seeds
 * revision 1 and re-ingesting the same source must bump the UPDATE
 * branch by exactly one, so a citation can name the version it stood on.
 */
    @Test
    void repeatedIngestBumpsLedgerRevisionFromOneToTwo() {
        stubChunks(List.of(Map.of("chapter", "登录", "seq", 1,
                "content", "接口命名须用动宾结构")));

        ingestService.ingest(message());
        Integer first = jdbcTemplate.queryForObject(
                "select revision from tp_knowledge_doc where project_id = ? and source_ref = ?",
                Integer.class, PROJECT_ID, DOCUMENT_ID);

        ingestService.ingest(message());
        Integer second = jdbcTemplate.queryForObject(
                "select revision from tp_knowledge_doc where project_id = ? and source_ref = ?",
                Integer.class, PROJECT_ID, DOCUMENT_ID);

        assertEquals(1, first, "first ingest seeds revision 1");
        assertEquals(2, second, "re-ingest must bump the ledger revision (UPDATE branch +1)");
    }
}
