package com.sixbean.testpike.aiservice.knowledge.domain.service.impl;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.knowledge.api.dto.KnowledgeOversizedSkip;
import com.sixbean.testpike.aiservice.knowledge.api.dto.KnowledgeReconcileResult;
import com.sixbean.testpike.aiservice.knowledge.api.dto.KnowledgeSplitDoc;
import com.sixbean.testpike.aiservice.knowledge.domain.component.KnowledgeChunkDocumentFactory;
import com.sixbean.testpike.aiservice.knowledge.domain.component.KnowledgeContentChunker;
import com.sixbean.testpike.aiservice.knowledge.domain.component.KnowledgeLangResolver;
import com.sixbean.testpike.aiservice.knowledge.domain.component.KnowledgeMetadataFields;
import com.sixbean.testpike.aiservice.knowledge.domain.component.KnowledgeRebuildSplitSettings;
import com.sixbean.testpike.aiservice.knowledge.domain.service.KnowledgeReconcileService;
import com.sixbean.testpike.aiservice.llm.api.dto.LlmAuditRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.BatchingStrategy;
import org.springframework.ai.embedding.TokenCountBatchingStrategy;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;


@Service
public class KnowledgeReconcileServiceImpl implements KnowledgeReconcileService {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeReconcileServiceImpl.class);

    
    static final String AUDIT_OBJECT_TYPE = "knowledge_reconcile";

    /** Substring of the token-cap rejection thrown by the embedding batching
     * strategy for a single over-cap document (KB-REBUILD-OVERSIZE). */
    private static final String TOKEN_CAP_MESSAGE = "exceeds the maximum number of allowed input tokens";

    /** Same default strategy the PgVectorStore builds internally, so the probe
     * verdict is the store verdict (no second token-count implementation). */
    private final BatchingStrategy oversizeProbe = new TokenCountBatchingStrategy();

    private final VectorStore vectorStore;
    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final CoreGateway coreGateway;
    private final KnowledgeLangResolver langResolver;
    private final KnowledgeContentChunker chunker;
    private final KnowledgeRebuildSplitSettings splitSettings;

    public KnowledgeReconcileServiceImpl(VectorStore vectorStore,
                                         NamedParameterJdbcTemplate jdbcTemplate,
                                         CoreGateway coreGateway,
                                         KnowledgeLangResolver langResolver) {
        this.vectorStore = vectorStore;
        this.jdbcTemplate = jdbcTemplate;
        this.coreGateway = coreGateway;
        this.langResolver = langResolver;
        this.chunker = new KnowledgeContentChunker();
        this.splitSettings = new KnowledgeRebuildSplitSettings(coreGateway);
    }

    @Override
    public KnowledgeReconcileResult reconcile() {
        return repair(false);
    }

    @Override
    public KnowledgeReconcileResult rebuildAll() {
        return repair(true);
    }

    
    private KnowledgeReconcileResult repair(boolean fullRebuild) {
        List<Map<String, Object>> ledgerRows = jdbcTemplate.queryForList(
                "SELECT id, project_id, source_type, source_ref, title, content"
                        + " FROM tp_knowledge_doc WHERE status = '" + KnowledgeMetadataFields.ACTIVE + "' ORDER BY id",
                new MapSqlParameterSource());
        Set<Long> vectorDocIds = listVectorDocIds();

        List<Long> missingDocIds = ledgerRows.stream()
                .map(row -> ((Number) row.get("id")).longValue())
                .filter(id -> !vectorDocIds.contains(id))
                .collect(Collectors.toList());

        Set<Long> ledgerActiveIds = ledgerRows.stream()
                .map(row -> ((Number) row.get("id")).longValue())
                .collect(Collectors.toSet());
        List<Long> orphanDocIds = vectorDocIds.stream()
                .filter(id -> !ledgerActiveIds.contains(id))
                .collect(Collectors.toList());

        List<Long> targets = fullRebuild
                ? ledgerRows.stream().map(row -> ((Number) row.get("id")).longValue()).toList()
                : missingDocIds;
        List<Long> repairedDocIds = new ArrayList<>();
        List<KnowledgeOversizedSkip> skippedOversized = new ArrayList<>();
        List<KnowledgeSplitDoc> splitDocs = new ArrayList<>();

        for (Long docId : targets) {
            Map<String, Object> row = ledgerRows.stream()
                    .filter(r -> ((Number) r.get("id")).longValue() == docId)
                    .findFirst().orElseThrow();
            repairOne(row, repairedDocIds, splitDocs, skippedOversized);
        }
        for (Long docId : orphanDocIds) {
            vectorStore.delete(KnowledgeMetadataFields.DOC_ID + " == " + docId);
        }

        KnowledgeReconcileResult result = new KnowledgeReconcileResult(
                repairedDocIds, orphanDocIds, ledgerRows.size(), countVectorRows(),
                skippedOversized, splitDocs);
        if (!result.clean() || (fullRebuild && !skippedOversized.isEmpty())) {
            audit(fullRebuild, result);
        }
        log.info("G1 knowledge {} finished: ledgerActive={} missingReembed={} orphanDeleted={} splitDocs={} skippedOversized={} vectorRows={}",
                fullRebuild ? "full rebuild" : "reconcile", ledgerRows.size(),
                missingDocIds.size(), orphanDocIds.size(), splitDocs.size(),
                skippedOversized.size(), result.vectorRowsAfter());
        return result;
    }

    
    /**
     * Re-embeds one ledger row, appending its outcome to the run lists.
     * Content over the embedding single-document token cap is auto-split into
     * chunk documents and re-embedded (KB-REBUILD-SPLIT), so oversized rows
     * repair with zero user intervention; the store's own batching strategy
     * probes every chunk before the row's old vectors are deleted (probe-first:
     * delete never precedes failure). The skip report stays for the K8
     * kill-switch off case and as the defensive fallback when a split chunk
     * still fails the probe. Any other batching error propagates.
     */
    private void repairOne(Map<String, Object> ledgerRow, List<Long> repairedDocIds,
                           List<KnowledgeSplitDoc> splitDocs,
                           List<KnowledgeOversizedSkip> skippedOversized) {
        long docId = ((Number) ledgerRow.get("id")).longValue();
        long projectId = ((Number) ledgerRow.get("project_id")).longValue();
        String sourceType = String.valueOf(ledgerRow.get("source_type"));
        Object sourceRef = ledgerRow.get("source_ref");
        long caseId = KnowledgeMetadataFields.SOURCE_TYPE_TEST_CASE.equals(sourceType) && sourceRef != null
                ? ((Number) sourceRef).longValue() : 0L;
        String title = String.valueOf(ledgerRow.get("title"));
        String content = String.valueOf(ledgerRow.get("content"));
        String lang = resolveProjectLang(projectId);
        Document whole = KnowledgeChunkDocumentFactory.create(docId, projectId, 1,
                title, content, lang, sourceType, caseId, false);
        boolean oversized;
        try {
            oversizeProbe.batch(List.of(whole));
            oversized = false;
        } catch (IllegalArgumentException tokenCapRejected) {
            if (!isTokenCapRejection(tokenCapRejected)) {
                throw tokenCapRejected;
            }
            oversized = true;
        }
        if (!oversized) {
            vectorStore.delete(KnowledgeMetadataFields.DOC_ID + " == " + docId);
            vectorStore.add(List.of(whole));
            repairedDocIds.add(docId);
            return;
        }
        if (!splitSettings.autoSplitEnabled()) {
            log.warn("knowledge ledger row skipped as oversized (auto split off via K8 {}) "
                            + "id={} title={} chars={}",
                    KnowledgeRebuildSplitSettings.KEY_AUTO_SPLIT, docId, title, content.length());
            skippedOversized.add(new KnowledgeOversizedSkip(docId, title, content.length()));
            return;
        }
        List<String> chunkTexts = chunker.split(content,
                splitSettings.chunkMaxTokens(), splitSettings.chunkOverlapTokens());
        List<Document> chunks = new ArrayList<>(chunkTexts.size());
        for (int seq = 0; seq < chunkTexts.size(); seq++) {
            chunks.add(KnowledgeChunkDocumentFactory.create(docId, projectId, seq + 1,
                    title, chunkTexts.get(seq), lang, sourceType, caseId, false));
        }
        for (Document chunk : chunks) {
            try {
                oversizeProbe.batch(List.of(chunk));
            } catch (IllegalArgumentException tokenCapRejected) {
                if (!isTokenCapRejection(tokenCapRejected)) {
                    throw tokenCapRejected;
                }
                log.warn("knowledge ledger row skipped: split chunk {} of {} still over the "
                                + "embedding single-document cap id={} title={} chars={}",
                        chunk.getMetadata().get(KnowledgeMetadataFields.CHUNK_INDEX),
                        chunks.size(), docId, title, content.length());
                skippedOversized.add(new KnowledgeOversizedSkip(docId, title, content.length()));
                return;
            }
        }
        vectorStore.delete(KnowledgeMetadataFields.DOC_ID + " == " + docId);
        vectorStore.add(chunks);
        repairedDocIds.add(docId);
        splitDocs.add(new KnowledgeSplitDoc(docId, title, content.length(), chunks.size()));
        log.info("knowledge oversized row auto-split and re-embedded id={} title={} chars={} chunks={}",
                docId, title, content.length(), chunks.size());
    }

    private static boolean isTokenCapRejection(IllegalArgumentException rejection) {
        return rejection.getMessage() != null && rejection.getMessage().contains(TOKEN_CAP_MESSAGE);
    }

    private Set<Long> listVectorDocIds() {
        return new HashSet<>(jdbcTemplate.queryForList(
                "SELECT DISTINCT (metadata->>'doc_id')::bigint FROM knowledge.tp_knowledge_chunk",
                new MapSqlParameterSource(), Long.class));
    }

    private int countVectorRows() {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM knowledge.tp_knowledge_chunk",
                new MapSqlParameterSource(), Integer.class);
        return count == null ? 0 : count;
    }

    
    private String resolveProjectLang(long projectId) {
        return langResolver.resolve(projectId);
    }

    
    private void audit(boolean fullRebuild, KnowledgeReconcileResult result) {
        Map<String, Object> before = new LinkedHashMap<>();
        before.put("mode", fullRebuild ? "FULL_REBUILD" : "RECONCILE");
        before.put("missing_doc_ids", result.repairedDocIds());
        before.put("orphan_doc_ids", result.orphanDeletedDocIds());
        before.put("ledger_active_rows", result.ledgerActiveRows());
        before.put("skipped_oversized_doc_ids", result.skippedOversized().stream()
                .map(KnowledgeOversizedSkip::docId).toList());
        before.put("split_doc_ids", result.splitDocs().stream()
                .map(KnowledgeSplitDoc::docId).toList());
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("repaired", result.repairedDocIds().size());
        after.put("orphan_deleted", result.orphanDeletedDocIds().size());
        after.put("skipped_oversized", result.skippedOversized().size());
        after.put("split_docs", result.splitDocs().size());
        after.put("split_chunks_total", result.splitDocs().stream()
                .mapToInt(KnowledgeSplitDoc::chunks).sum());
        after.put("vector_rows_after", result.vectorRowsAfter());
        coreGateway.writeAudit(new LlmAuditRequest(null, 0L, AUDIT_OBJECT_TYPE,
                "knowledge-reconcile", "KB_RECONCILE", before, after));
    }
}
