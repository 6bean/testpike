package com.sixbean.testpike.aiservice.knowledge.domain.component;

import com.sixbean.testpike.aiservice.llm.domain.component.EmbeddingProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.pgvector.PgVectorStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;


@SpringBootTest
@Import(KnowledgeVectorStoreTestConfig.class)
class KnowledgeVectorStoreTest {

    @Autowired
    private PgVectorStore store;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EmbeddingProperties embeddingProperties;

    private final List<String> createdIds = new ArrayList<>();

    @AfterEach
    void cleanupCreatedChunks() {
        if (!createdIds.isEmpty()) {
            store.delete(createdIds);
            createdIds.clear();
        }
    }

    private Document chunk(long projectId, String status, String title, String content) {
        String id = UUID.randomUUID().toString();
        createdIds.add(id);
        Map<String, Object> metadata = new HashMap<>();
        metadata.put(KnowledgeMetadataFields.DOC_ID, 1L);
        metadata.put(KnowledgeMetadataFields.PROJECT_ID, projectId);
        metadata.put(KnowledgeMetadataFields.PACK_ID, 0L);
        metadata.put(KnowledgeMetadataFields.SOURCE_TYPE, "TEST_SPEC");
        metadata.put(KnowledgeMetadataFields.CASE_ID, 0L);
        metadata.put(KnowledgeMetadataFields.CHUNK_INDEX, 0);
        metadata.put(KnowledgeMetadataFields.TITLE, title);
        metadata.put(KnowledgeMetadataFields.LANG, "zh");
        metadata.put(KnowledgeMetadataFields.EXCELLENT, false);
        metadata.put(KnowledgeMetadataFields.STATUS, status);
        return Document.builder().id(id).text(content).metadata(metadata).build();
    }

    @Test
    void vectorTableStructureFactsArePinned() {
        String embeddingType = jdbcTemplate.queryForObject(
                "select format_type(atttypid, atttypmod) from pg_attribute"
                        + " where attrelid = 'knowledge.tp_knowledge_chunk'::regclass"
                        + " and attname = 'embedding'", String.class);
        assertEquals("vector(" + embeddingProperties.getDimension() + ")", embeddingType,
                "vector column width equals the configured embedding dimension "
                        + "(the store bean guard cross-checks both at assembly)");

        String metadataType = jdbcTemplate.queryForObject(
                "select atttypid::regtype::text from pg_attribute"
                        + " where attrelid = 'knowledge.tp_knowledge_chunk'::regclass"
                        + " and attname = 'metadata'", String.class);
        assertEquals("jsonb", metadataType,
                "metadata column is jsonb (Spring AI auto-DDL would create json, "
                        + "which is why table creation ownership lives in the migration)");

        // pgvector (0.8.x) cannot build an HNSW index above 2000 dimensions, so
        // the vector-index contract is width-aware: below the cap the pinned
        // index must exist; at/above it the honest state is "no vector index,
        // exact brute-force scan", and search reachability is covered by the
        // add/search cases in this class.
        Integer hnswCount = jdbcTemplate.queryForObject(
                "select count(*) from pg_indexes where schemaname='knowledge'"
                        + " and tablename='tp_knowledge_chunk' and indexname='idx_knowledge_chunk_hnsw'",
                Integer.class);
        if (embeddingProperties.getDimension() <= 2000) {
            assertEquals(1, hnswCount, "HNSW index exists for widths pgvector can index");
            String hnswDef = jdbcTemplate.queryForObject(
                    "select indexdef from pg_indexes where schemaname='knowledge'"
                            + " and tablename='tp_knowledge_chunk' and indexname='idx_knowledge_chunk_hnsw'",
                    String.class);
            assertTrue(hnswDef.contains("hnsw") && hnswDef.contains("m='16'")
                            && hnswDef.contains("ef_construction='64'"),
                    "HNSW index build parameters are pinned: " + hnswDef);
        } else {
            assertEquals(0, hnswCount,
                    "width " + embeddingProperties.getDimension()
                            + " exceeds the pgvector HNSW limit (2000), so the index must be absent"
                            + " (search falls back to exact scan)");
        }

        String ginDef = jdbcTemplate.queryForObject(
                "select indexdef from pg_indexes where schemaname='knowledge'"
                        + " and tablename='tp_knowledge_chunk' and indexname='idx_knowledge_chunk_meta'",
                String.class);
        assertTrue(ginDef.contains("gin") && ginDef.contains("jsonb_path_ops"),
                "metadata GIN index with jsonb_path_ops is present: " + ginDef);

        Integer legacyUnique = jdbcTemplate.queryForObject(
                "select count(*) from pg_constraint where conrelid='public.tp_knowledge_doc'::regclass"
                        + " and conname='uq_knowledge_doc_pack_title'", Integer.class);
        assertEquals(0, legacyUnique, "legacy full-column UNIQUE(pack_id,title) must be dropped");
        Integer entityIndex = jdbcTemplate.queryForObject(
                "select count(*) from pg_indexes where schemaname='public'"
                        + " and tablename='tp_knowledge_doc' and indexname='uq_kb_doc_entity'", Integer.class);
        assertEquals(1, entityIndex,
                "partial unique uq_kb_doc_entity(source_type,project_id,source_ref) for non-null source refs");
        Integer titleIndex = jdbcTemplate.queryForObject(
                "select count(*) from pg_indexes where schemaname='public'"
                        + " and tablename='tp_knowledge_doc' and indexname='uq_kb_doc_title'", Integer.class);
        assertEquals(1, titleIndex,
                "partial unique uq_kb_doc_title(pack_id,project_id,title) for null source refs");
    }

    @Test
    void addChunksFilterExpressionScopesSearchByProjectAndStatus() {
        store.add(List.of(
                chunk(0L, KnowledgeMetadataFields.ACTIVE, "通用规范A", "接口命名须用动宾结构"), // no-cjk-keep: Chinese corpus is the retrieval input under test
                chunk(7L, KnowledgeMetadataFields.ACTIVE, "项目B私有", "本项目金额保留两位小数"), // no-cjk-keep: Chinese corpus is the retrieval input under test
                chunk(0L, KnowledgeMetadataFields.INACTIVE, "已下线文档", "旧版命名规范"))); // no-cjk-keep: Chinese corpus is the retrieval input under test

        List<Document> hits = store.similaritySearch(SearchRequest.builder()
                .query("接口命名") // no-cjk-keep: retrieval query pairs with the Chinese corpus above
                .topK(10)
                .similarityThreshold(0.9)
                .filterExpression("project_id == 0 && status == 'ACTIVE'")
                .build());

        String targetTitle = "通用规范A"; // no-cjk-keep: literal pairs with the Chinese corpus fixture above
        assertTrue(hits.stream().anyMatch(d -> targetTitle.equals(
                d.getMetadata().get(KnowledgeMetadataFields.TITLE))), "the target chunk must be hit");
        assertTrue(hits.stream().allMatch(d -> Long.valueOf(0L).equals(toLong(
                        d.getMetadata().get(KnowledgeMetadataFields.PROJECT_ID)))
                        && KnowledgeMetadataFields.ACTIVE.equals(
                        d.getMetadata().get(KnowledgeMetadataFields.STATUS))),
                "filter leaks nothing: other projects and offline docs must not enter the result set: "
                        + hits.stream().map(d -> d.getMetadata().get(KnowledgeMetadataFields.TITLE)).toList());
    }

    private static Long toLong(Object v) {
        return v instanceof Number n ? n.longValue() : null;
    }

    @Test
    void assertEmbeddingColumnDimensionMismatchFailsFastWithRebuildGuidance() {
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> KnowledgeVectorStoreConfig.assertEmbeddingColumnDimension(
                        jdbcTemplate, "knowledge", "tp_knowledge_chunk", 999));
        assertTrue(e.getMessage().contains("knowledge.tp_knowledge_chunk")
                        && e.getMessage().contains("999")
                        && e.getMessage().contains(String.valueOf(embeddingProperties.getDimension()))
                        && e.getMessage().contains("rebuild")
                        && e.getMessage().contains("chain_slot.py align-vector"),
                "fail-fast names table/expected/actual/rebuild guidance plus the on-disk repair"
                        + " channel (a pointer to the endpoint would be a fake path while"
                        + " startup is blocked): " + e.getMessage());

        KnowledgeVectorStoreConfig.assertEmbeddingColumnDimension(
                jdbcTemplate, "knowledge", "tp_knowledge_chunk", embeddingProperties.getDimension());
    }

    @Test
    void repeatedAddWithSameIdUpsertsSingleRow() {
        Document first = chunk(0L, KnowledgeMetadataFields.ACTIVE, "dup-first", "first-version-content");
        store.add(List.of(first));
        store.add(List.of(Document.builder().id(first.getId()).text("second-version-content")
                .metadata(first.getMetadata()).build()));

        Integer rows = jdbcTemplate.queryForObject(
                "select count(*) from knowledge.tp_knowledge_chunk where id = ?",
                Integer.class, UUID.fromString(first.getId()));
        assertEquals(1, rows, "re-adding the same id upserts a single row (storage precondition "
                + "for delete-then-insert keep-the-latest semantics)");
        String content = jdbcTemplate.queryForObject(
                "select content from knowledge.tp_knowledge_chunk where id = ?",
                String.class, UUID.fromString(first.getId()));
        assertEquals("second-version-content", content, "last write wins");
    }

    @Test
    void deleteRemovesVectorRowAndSearchReachability() {
        Document doomed = chunk(0L, KnowledgeMetadataFields.ACTIVE, "doomed-doc", "will-be-physically-deleted");
        store.add(List.of(doomed));

        store.delete(List.of(doomed.getId()));

        Integer rows = jdbcTemplate.queryForObject(
                "select count(*) from knowledge.tp_knowledge_chunk where id = ?",
                Integer.class, UUID.fromString(doomed.getId()));
        assertEquals(0, rows, "the vector row is physically deleted (rebuildable-content semantics)");
        List<Document> hits = store.similaritySearch(SearchRequest.builder()
                .query("will-be-physically-deleted").topK(5).similarityThreshold(0.9)
                .filterExpression("title == 'doomed-doc'").build());
        assertTrue(hits.isEmpty(), "a deleted document must be unreachable via search");
    }

    @Test
    void storeIsWiredAsRealPgVectorStoreWithTableGuard() {
        assertTrue(store instanceof VectorStore,
                "bean is wired and the table check passes with initializeSchema=false");
    }
}
