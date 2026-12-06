package com.sixbean.testpike.aiservice.knowledge.domain.service.impl;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.knowledge.api.dto.KnowledgeOversizedSkip;
import com.sixbean.testpike.aiservice.knowledge.api.dto.KnowledgeReconcileResult;
import com.sixbean.testpike.aiservice.knowledge.api.dto.KnowledgeSplitDoc;
import com.sixbean.testpike.aiservice.knowledge.domain.component.KnowledgeChunkDocumentFactory;
import com.sixbean.testpike.aiservice.knowledge.domain.component.KnowledgeContentChunker;
import com.sixbean.testpike.aiservice.knowledge.domain.component.KnowledgeLangResolver;
import com.sixbean.testpike.aiservice.knowledge.domain.component.KnowledgeMetadataFields;
import com.sixbean.testpike.aiservice.knowledge.domain.component.KnowledgeRebuildListener;
import com.sixbean.testpike.aiservice.knowledge.domain.component.KnowledgeRebuildSplitSettings;
import com.sixbean.testpike.aiservice.knowledge.domain.service.KnowledgeReconcileService;
import com.sixbean.testpike.aiservice.llm.api.dto.LlmAuditRequest;
import com.sixbean.testpike.aiservice.llm.domain.component.EmbeddingProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.BatchingStrategy;
import org.springframework.ai.embedding.TokenCountBatchingStrategy;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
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
    private final EmbeddingProperties embeddingProperties;

    public KnowledgeReconcileServiceImpl(VectorStore vectorStore,
                                         NamedParameterJdbcTemplate jdbcTemplate,
                                         CoreGateway coreGateway,
                                         KnowledgeLangResolver langResolver,
                                         EmbeddingProperties embeddingProperties) {
        this.vectorStore = vectorStore;
        this.jdbcTemplate = jdbcTemplate;
        this.coreGateway = coreGateway;
        this.langResolver = langResolver;
        this.chunker = new KnowledgeContentChunker();
        this.splitSettings = new KnowledgeRebuildSplitSettings(coreGateway);
        this.embeddingProperties = embeddingProperties;
    }

    @Override
    public KnowledgeReconcileResult reconcile() {
        return repair(false, KnowledgeRebuildListener.NONE, false);
    }

    @Override
    public KnowledgeReconcileResult rebuildAll() {
        return repair(true, KnowledgeRebuildListener.NONE, false);
    }

    @Override
    public KnowledgeReconcileResult rebuildAll(KnowledgeRebuildListener listener) {
        return repair(true, listener == null ? KnowledgeRebuildListener.NONE : listener, false);
    }

    @Override
    public KnowledgeReconcileResult rebuildAll(boolean forceAll, KnowledgeRebuildListener listener) {
        return repair(true, listener == null ? KnowledgeRebuildListener.NONE : listener, forceAll);
    }

    
    private KnowledgeReconcileResult repair(boolean fullRebuild, KnowledgeRebuildListener listener,
                                            boolean forceAll) {
        List<Map<String, Object>> ledgerRows = jdbcTemplate.queryForList(
                "SELECT id, project_id, source_type, source_ref, title, content,"
                        + " content_hash, embedding_signature"
                        + " FROM tp_knowledge_doc WHERE status = '" + KnowledgeMetadataFields.ACTIVE + "' ORDER BY id",
                new MapSqlParameterSource());
        Set<Long> vectorDocIds = listVectorDocIds();
        Set<Long> existingProjectIds = listProjectIds();
        String currentSignature = currentEmbeddingSignature();

        // Documents whose owning project was purged are permanent orphans: they
        // can never resolve a language, can never be reached through a project
        // scope, and every rebuild would re-embed them forever. Skip them as one
        // aggregate count; the project purge itself removes the rows from now on.
        List<Map<String, Object>> liveRows = new ArrayList<>(ledgerRows.size());
        int orphanSkipped = 0;
        for (Map<String, Object> row : ledgerRows) {
            long projectId = ((Number) row.get("project_id")).longValue();
            if (existingProjectIds.contains(projectId)) {
                liveRows.add(row);
            } else {
                orphanSkipped++;
            }
        }

        List<Long> missingDocIds = liveRows.stream()
                .map(row -> ((Number) row.get("id")).longValue())
                .filter(id -> !vectorDocIds.contains(id))
                .collect(Collectors.toList());

        Set<Long> ledgerActiveIds = liveRows.stream()
                .map(row -> ((Number) row.get("id")).longValue())
                .collect(Collectors.toSet());
        List<Long> orphanDocIds = vectorDocIds.stream()
                .filter(id -> !ledgerActiveIds.contains(id))
                .collect(Collectors.toList());

        List<Long> targets;
        if (!fullRebuild) {
            targets = missingDocIds;
        } else if (forceAll) {
            targets = liveRows.stream().map(row -> ((Number) row.get("id")).longValue()).toList();
        } else {
            targets = liveRows.stream()
                    .filter(row -> needsReembed(row, vectorDocIds, currentSignature))
                    .map(row -> ((Number) row.get("id")).longValue())
                    .collect(Collectors.toList());
        }
        int skippedUnchanged = fullRebuild ? liveRows.size() - targets.size() : 0;
        List<Long> repairedDocIds = new ArrayList<>();
        List<KnowledgeOversizedSkip> skippedOversized = new ArrayList<>();
        List<KnowledgeSplitDoc> splitDocs = new ArrayList<>();
        int walked = 0;

        for (Long docId : targets) {
            Map<String, Object> row = ledgerRows.stream()
                    .filter(r -> ((Number) r.get("id")).longValue() == docId)
                    .findFirst().orElseThrow();
            repairOne(row, repairedDocIds, splitDocs, skippedOversized, currentSignature);
            walked++;
            listener.onDocumentProcessed(walked, targets.size());
        }
        for (Long docId : orphanDocIds) {
            vectorStore.delete(KnowledgeMetadataFields.DOC_ID + " == " + docId);
        }

        KnowledgeReconcileResult result = new KnowledgeReconcileResult(
                repairedDocIds, orphanDocIds, ledgerRows.size(), countVectorRows(),
                skippedOversized, splitDocs, skippedUnchanged, orphanSkipped);
        if (!result.clean() || (fullRebuild && !skippedOversized.isEmpty())) {
            audit(fullRebuild, result);
        }
        log.info("G1 knowledge {} finished: ledgerActive={} missingReembed={} orphanDeleted={} splitDocs={}"
                        + " skippedOversized={} skippedUnchanged={} orphanSkipped={} vectorRows={}",
                fullRebuild ? "full rebuild" : "reconcile", ledgerRows.size(),
                missingDocIds.size(), orphanDocIds.size(), splitDocs.size(),
                skippedOversized.size(), skippedUnchanged, orphanSkipped, result.vectorRowsAfter());
        return result;
    }

    /**
     * A row is re-embedded unless the vector row exists, its stored content
     * hash matches the current content, and its stored embedding signature
     * matches the model/dimension/chunking parameters in force right now.
     * Rows stamped before this column existed carry no hash and rebuild once.
     */
    private boolean needsReembed(Map<String, Object> row, Set<Long> vectorDocIds, String signature) {
        long docId = ((Number) row.get("id")).longValue();
        if (!vectorDocIds.contains(docId)) {
            return true;
        }
        Object storedHash = row.get("content_hash");
        Object storedSignature = row.get("embedding_signature");
        if (storedHash == null || storedSignature == null) {
            return true;
        }
        return !String.valueOf(storedHash).equals(contentHash(String.valueOf(row.get("content"))))
                || !String.valueOf(storedSignature).equals(signature);
    }

    /** Digest of the embedding model, dimension and chunking knobs in force. */
    private String currentEmbeddingSignature() {
        String raw = embeddingProperties == null ? "unknown"
                : embeddingProperties.getModel() + "|" + embeddingProperties.getDimension()
                + "|" + splitSettings.chunkMaxTokens() + "|" + splitSettings.chunkOverlapTokens();
        return sha256Hex(raw);
    }

    private static String contentHash(String content) {
        return sha256Hex(content == null ? "" : content);
    }

    private static String sha256Hex(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                hex.append(Character.forDigit((b >> 4) & 0xF, 16));
                hex.append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    private void stampVectorized(long docId, String content, String signature) {
        jdbcTemplate.update(
                "UPDATE tp_knowledge_doc SET content_hash = :contentHash,"
                        + " embedding_signature = :signature, vectorized_at = now() WHERE id = :docId",
                new MapSqlParameterSource()
                        .addValue("contentHash", contentHash(content))
                        .addValue("signature", signature)
                        .addValue("docId", docId));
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
                           List<KnowledgeOversizedSkip> skippedOversized,
                           String embeddingSignature) {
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
            stampVectorized(docId, content, embeddingSignature);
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
        stampVectorized(docId, content, embeddingSignature);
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

    /**
     * Ids of every project that still exists. Ledger rows anchor their project
     * through a plain column, so existence is checked in one set here instead
     * of one remote call per row.
     */
    private Set<Long> listProjectIds() {
        return new HashSet<>(jdbcTemplate.queryForList(
                "SELECT id FROM tp_project", new MapSqlParameterSource(), Long.class));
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
        after.put("skipped_unchanged", result.skippedUnchanged());
        after.put("orphan_skipped", result.orphanSkipped());
        after.put("vector_rows_after", result.vectorRowsAfter());
        coreGateway.writeAudit(new LlmAuditRequest(null, 0L, AUDIT_OBJECT_TYPE,
                "knowledge-reconcile", "KB_RECONCILE", before, after));
    }
}
