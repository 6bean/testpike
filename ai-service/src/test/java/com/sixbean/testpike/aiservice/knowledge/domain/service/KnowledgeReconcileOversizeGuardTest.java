package com.sixbean.testpike.aiservice.knowledge.domain.service;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.knowledge.api.dto.KnowledgeReconcileResult;
import com.sixbean.testpike.aiservice.knowledge.domain.component.FakeEmbeddingModel;
import com.sixbean.testpike.aiservice.knowledge.domain.component.KnowledgeVectorStoreTestConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

/**
 * Oversize handling for the knowledge reconcile/rebuild run (KB-REBUILD-SPLIT
 * on top of KB-REBUILD-OVERSIZE): a ledger row over the embedding
 * single-document cap is auto-split into budgeted chunks and re-embedded
 * instead of being skipped, with the skip path still reported (never batch-
 * aborting) when the K8 kill-switch turns auto split off. Unrelated provider
 * failures still propagate (fail-closed boundary of the guard).
 */
@SpringBootTest
@Import(KnowledgeVectorStoreTestConfig.class)
class KnowledgeReconcileOversizeGuardTest {

    private static final long PROJECT_ID = 987_654_401L;
    /** 4000 repetitions ≈ 24k tokens, far above the 8191 single-document cap. */
    private static final String FILLER_UNIT = "knowledge segment payload text block ";

    @Autowired
    private KnowledgeReconcileService reconcileService;

    @Autowired
    private VectorStore vectorStore;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EmbeddingModel embeddingModel;

    @MockitoBean
    private CoreGateway coreGateway;

    @BeforeEach
    void seedOwningProject() {
        jdbcTemplate.update("INSERT INTO tp_project (id, name, code) OVERRIDING SYSTEM VALUE"
                        + " VALUES (?, 'recon-oversize-project', 'RECON_OVERSIZE_P') ON CONFLICT (id) DO NOTHING",
                PROJECT_ID);
    }

    @AfterEach
    void cleanup() {
        jdbcTemplate.update("DELETE FROM knowledge.tp_knowledge_chunk WHERE metadata->>'project_id' = ?",
                String.valueOf(PROJECT_ID));
        jdbcTemplate.update("DELETE FROM public.tp_knowledge_doc WHERE project_id = ?", PROJECT_ID);
        jdbcTemplate.update("DELETE FROM tp_project WHERE id = ?", PROJECT_ID);
    }

    private long insertLedger(String sourceType, long sourceRef, String title, String content) {
        Long id = jdbcTemplate.queryForObject(
                "INSERT INTO tp_knowledge_doc (project_id, pack_id, source_type, source_ref,"
                        + " title, content, status) VALUES (?, 0, ?, ?, ?, ?, 'ACTIVE') RETURNING id",
                Long.class, PROJECT_ID, sourceType, sourceRef, title, content);
        return id == null ? -1 : id;
    }

    private void insertVectorRow(long docId, String content) {
        vectorStore.add(List.of(Document.builder()
                .id(UUID.nameUUIDFromBytes(("oversize-guard:" + docId).getBytes(StandardCharsets.UTF_8)).toString())
                .text(content)
                .metadata(Map.of("doc_id", docId, "project_id", PROJECT_ID, "pack_id", 0L,
                        "source_type", "TEST_SPEC", "case_id", 0L, "chunk_index", 1,
                        "title", "oversize guard row", "lang", "zh-CN", "excellent", false,
                        "status", "ACTIVE"))
                .build()));
    }

    private int vectorRowsOf(long docId) {
        Integer n = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM knowledge.tp_knowledge_chunk WHERE metadata->>'doc_id' = ?",
                Integer.class, String.valueOf(docId));
        return n == null ? 0 : n;
    }

    @Test
    void reconcileAutoSplitsOversizedRowInsteadOfSkippingIt() {
        long small = insertLedger("TEST_CASE", 911L, "Small active entry",
                "expected result login success");
        long oversized = insertLedger("TEST_SPEC", 912L, "Oversize spec document",
                FILLER_UNIT.repeat(4000));

        KnowledgeReconcileResult result = assertDoesNotThrow(reconcileService::reconcile,
                "one oversized ledger row must not abort the whole reconcile run");

        assertEquals(1, vectorRowsOf(small), "normal rows still repaired in the same run");
        int oversizedChunks = vectorRowsOf(oversized);
        assertTrue(oversizedChunks > 1,
                "oversized row is auto-split into budgeted chunks, got " + oversizedChunks);
        assertTrue(result.repairedDocIds().contains(oversized),
                "the split row counts as repaired, not skipped");
        assertTrue(result.skippedOversized().isEmpty(), "no row is skipped while auto split is on");
        var split = result.splitDocs().stream().filter(s -> s.docId() == oversized)
                .findFirst().orElse(null);
        assertTrue(split != null, "the split row is reported in the split list");
        assertEquals("Oversize spec document", split.title());
        assertEquals(FILLER_UNIT.length() * 4000, split.contentChars());
        assertEquals(oversizedChunks, split.chunks());
    }

    @Test
    void splitChunksCarrySequentialIndexesAndDeepTailContent() {
        String content = FILLER_UNIT.repeat(4000) + "\nTAIL-MARKER-deep-section";
        long oversized = insertLedger("TEST_SPEC", 915L, "Deep tail document", content);

        assertDoesNotThrow((org.junit.jupiter.api.function.Executable) () -> reconcileService.rebuildAll());

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT (metadata->>'chunk_index')::int as chunk_index, content"
                        + " FROM knowledge.tp_knowledge_chunk WHERE metadata->>'doc_id' = ?"
                        + " ORDER BY (metadata->>'chunk_index')::int",
                String.valueOf(oversized));
        assertEquals(rows.size(), vectorRowsOf(oversized));
        for (int i = 0; i < rows.size(); i++) {
            assertEquals(i + 1, rows.get(i).get("chunk_index"),
                    "chunk_index runs 1..N without gaps");
        }
        StringBuilder rejoined = new StringBuilder();
        for (Map<String, Object> row : rows) {
            rejoined.append(row.get("content"));
        }
        assertEquals(content, rejoined.toString(), "chunk concatenation is lossless");
        String lastChunkText = String.valueOf(rows.get(rows.size() - 1).get("content"));
        assertTrue(lastChunkText.contains("TAIL-MARKER-deep-section"),
                "the document tail lands in the final chunk whole, so deep content stays searchable");
    }

    @Test
    void killSwitchOffRestoresSkipAndKeepsExistingVectorRows() {
        when(coreGateway.getSysConfig("kb.rebuild.auto-split")).thenReturn("false");
        try {
            long oversized = insertLedger("TEST_SPEC", 913L, "Oversize rebuilt entry",
                    FILLER_UNIT.repeat(4000));
            insertVectorRow(oversized, "previous good vector content");

            KnowledgeReconcileResult result = assertDoesNotThrow(
                    (org.junit.jupiter.api.function.ThrowingSupplier<KnowledgeReconcileResult>)
                            () -> reconcileService.rebuildAll(),
                    "full rebuild must not die on one oversized row");
            assertEquals(1, vectorRowsOf(oversized),
                    "skip happens before delete: the previously embedded row stays searchable");
            assertTrue(result.skippedOversized().stream().anyMatch(s -> s.docId() == oversized),
                    "the row is named in the skip list while auto split is off");
            assertTrue(result.splitDocs().isEmpty(), "no split is reported while the switch is off");
        } finally {
            org.mockito.Mockito.reset(coreGateway);
        }
    }

    @Test
    void unrelatedProviderFailureStillPropagates() {
        FakeEmbeddingModel fake = (FakeEmbeddingModel) embeddingModel;
        String marker = "poison-" + UUID.randomUUID();
        long docId = insertLedger("TEST_CASE", 914L, "Poisoned entry", marker + " login flow text");
        fake.failOnMarker = marker;
        try {
            assertThrows(IllegalStateException.class, reconcileService::reconcile,
                    "the oversize guard only absorbs the token-cap rejection, not real provider outages");
        } finally {
            fake.failOnMarker = null;
        }
        assertEquals(0, vectorRowsOf(docId), "failed repair leaves no half-written vector row");
    }
}
