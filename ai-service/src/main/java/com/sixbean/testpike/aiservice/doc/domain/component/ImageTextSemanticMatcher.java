package com.sixbean.testpike.aiservice.doc.domain.component;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.knowledge.api.dto.KnowledgeSearchItem;
import com.sixbean.testpike.aiservice.knowledge.api.dto.KnowledgeSearchRequest;
import com.sixbean.testpike.aiservice.knowledge.domain.component.KnowledgeChunkDocumentFactory;
import com.sixbean.testpike.aiservice.knowledge.domain.component.KnowledgeLedgerLocator;
import com.sixbean.testpike.aiservice.knowledge.domain.component.KnowledgeMetadataFields;
import com.sixbean.testpike.aiservice.knowledge.domain.component.KnowledgeSearchScene;
import com.sixbean.testpike.aiservice.knowledge.domain.service.KnowledgeSearchService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Semantic matching stage of the picture-text matching channels: turns one
 * transcribed prototype picture's structured summary into ranked chapter
 * candidates and books them into the core confirmation queue.
 * <p>Vector hits are emitted in the ledger id space: both the metadata
 * {@code doc_id} and the deterministic chunk vector id
 * ({@link KnowledgeChunkDocumentFactory#chunkVectorId}) derive from the
 * tp_knowledge_doc row, whose source_ref points back at the tp_document.
 * Comparing a hit against the picture's document id without that step drops
 * every candidate (the acceptance window booked a zero receipt this way), so
 * the document's ledger row is resolved first through the single-source
 * {@link KnowledgeLedgerLocator} and all matching happens in the ledger
 * space. The ledger books by the numeric chunk row id, so every hit is
 * re-identified by forward recomputation over the document's own chunk rows.
 * A hit whose vector row no longer exists in the chunk ledger is dropped and
 * never reaches the queue. A hit owned by ANOTHER ledger is the
 * cross-document channel: the ledger id is resolved back to its owning
 * document through the locator and booked through the core stratified door,
 * which decides tiers, scope and the feature switch; a ledger that resolves
 * to no active document is dropped here, never guessed. With the switch off
 * foreign hits stay dropped, keeping the same-document pass byte-identical.
 * <p>This stage is fail-soft at its call site: a retrieval or booking fault
 * must never invalidate the transcription receipt. The core-side idempotent
 * scanner re-sweeps pictures that stayed pending, so a dropped pass is a
 * retry, not a loss.
 */
@Component
public class ImageTextSemanticMatcher {

    private static final Map<String, Object> ZERO_RECEIPT = Map.of(
            "booked", 0, "belowFloor", 0, "alreadyBooked", 0, "rejected", 0);

    /** Core hot key; the ledger door re-checks it, this read only skips
     * booking against a door known to be closed. */
    private static final String CROSSDOC_ENABLED_KEY = "doc.image.crossdoc.enabled";

    private final KnowledgeSearchService searchService;
    private final CoreGateway coreGateway;
    private final KnowledgeLedgerLocator ledgerLocator;

    public ImageTextSemanticMatcher(KnowledgeSearchService searchService,
                                    CoreGateway coreGateway,
                                    KnowledgeLedgerLocator ledgerLocator) {
        this.searchService = searchService;
        this.coreGateway = coreGateway;
        this.ledgerLocator = ledgerLocator;
    }

    /**
     * Ranks chapter candidates for one transcribed picture and books them.
     * A blank summary (no structured card to search with) answers the zero
     * receipt without touching either door, and a picture with neither own
     * chapters nor an open cross-document channel skips the retrieval call
     * too — spending an embedding round-trip on a document that cannot own
     * or reach a hit is waste, not a signal. A picture that is a document
     * of its own has no ledger
     * at all: with the cross-document switch open it still runs the
     * project-wide retrieval, because every hit there belongs to another
     * ledger and the same-document pass simply has nothing to map. With
     * the switch closed that picture keeps the old zero receipt untouched.
     */
    public Map<String, Object> matchAndBook(long documentId, long projectId,
                                            long imageAssetId, String summary) {
        if (summary == null || summary.isBlank()) {
            return ZERO_RECEIPT;
        }
        Long ledgerId = ledgerLocator.activeId(
                KnowledgeMetadataFields.SOURCE_TYPE_TEST_SPEC, projectId, documentId);
        if (ledgerId == null && !crossdocEnabled()) {
            return ZERO_RECEIPT;
        }
        List<KnowledgeSearchItem> hits = searchService.search(new KnowledgeSearchRequest(
                projectId, summary, KnowledgeSearchScene.IMAGE_MATCH.name(), null, null));
        if (hits == null || hits.isEmpty()) {
            return ZERO_RECEIPT;
        }
        Map<String, Long> chunkIdsByVectorId = ledgerId == null
                ? Map.of()
                : forwardRecomputedIds(documentId, ledgerId);
        List<Map<String, Object>> ownCandidates = new ArrayList<>();
        Map<Long, List<KnowledgeSearchItem>> foreignHits = new LinkedHashMap<>();
        for (KnowledgeSearchItem hit : hits) {
            if (hit.docId() == null) {
                continue;
            }
            if (ledgerId != null && hit.docId().longValue() == ledgerId) {
                Long chunkId = hit.chunkId() == null ? null : chunkIdsByVectorId.get(hit.chunkId());
                if (chunkId == null) {
                    continue;
                }
                ownCandidates.add(rankedCandidate(chunkId, hit.similarity()));
            } else {
                foreignHits.computeIfAbsent(hit.docId().longValue(), k -> new ArrayList<>()).add(hit);
            }
        }
        Map<String, Object> receipt = ownCandidates.isEmpty()
                ? new LinkedHashMap<>(ZERO_RECEIPT)
                : coreGateway.bookImageSemanticCandidates(documentId, imageAssetId, ownCandidates);
        if (foreignHits.isEmpty() || !crossdocEnabled()) {
            return receipt;
        }
        for (Map.Entry<Long, List<KnowledgeSearchItem>> group : foreignHits.entrySet()) {
            long foreignLedger = group.getKey();
            Long targetDocumentId = ledgerLocator.documentRefForLedger(foreignLedger);
            if (targetDocumentId == null || targetDocumentId == documentId) {
                continue; // unbacked or retired ledger: drop, never guess an identity
            }
            Map<String, Long> targetChunkIds = forwardRecomputedIds(targetDocumentId, foreignLedger);
            List<Map<String, Object>> candidates = new ArrayList<>();
            for (KnowledgeSearchItem hit : group.getValue()) {
                Long chunkId = hit.chunkId() == null ? null : targetChunkIds.get(hit.chunkId());
                if (chunkId != null) {
                    candidates.add(rankedCandidate(chunkId, hit.similarity()));
                }
            }
            if (!candidates.isEmpty()) {
                receipt = mergeReceipt(receipt, coreGateway.bookCrossDocumentCandidates(
                        imageAssetId, targetDocumentId, candidates));
            }
        }
        return receipt;
    }

    private static Map<String, Object> rankedCandidate(long chunkId, double confidence) {
        Map<String, Object> candidate = new LinkedHashMap<>();
        candidate.put("chunkId", chunkId);
        candidate.put("confidence", confidence);
        return candidate;
    }

    /**
     * The feature switch lives in the core ledger (its door re-checks it and
     * refuses naming the parameter); this read only avoids booking against a
     * door known to be closed. Absent or blank config keeps the factory
     * posture — on.
     */
    private boolean crossdocEnabled() {
        String enabled = coreGateway.getSysConfig(CROSSDOC_ENABLED_KEY);
        return !"false".equalsIgnoreCase(String.valueOf(enabled).trim());
    }

    /** Sum of per-outcome counts across booking doors (same + cross). */
    private static Map<String, Object> mergeReceipt(Map<String, Object> into,
                                                    Map<String, Object> more) {
        Map<String, Object> sum = new LinkedHashMap<>(into);
        for (Map.Entry<String, Object> entry : more.entrySet()) {
            sum.merge(entry.getKey(), entry.getValue(), (a, b) ->
                    ((Number) a).longValue() + ((Number) b).longValue());
        }
        return sum;
    }

    /**
     * Forward recomputation map chunk-UUID-string -> tp_document_chunk.id for
     * the picture's own document, keyed in the ledger id space the vectors
     * were ingested under. Rebuilt per call on purpose: chunk rows are small,
     * the map must reflect the ledger as it stands after extraction, and a
     * cached map is exactly the stale-mapping failure this avoids.
     */
    private Map<String, Long> forwardRecomputedIds(long documentId, long ledgerId) {
        List<Map<String, Object>> rows = coreGateway.getDocumentChunks(documentId);
        Map<String, Long> byVectorId = new HashMap<>();
        if (rows == null) {
            return byVectorId;
        }
        for (Map<String, Object> row : rows) {
            Object seq = row.get("seq");
            Object id = row.get("id");
            if (seq instanceof Number seqNumber && id instanceof Number idNumber) {
                byVectorId.put(KnowledgeChunkDocumentFactory
                        .chunkVectorId(ledgerId, seqNumber.intValue()).toString(),
                        idNumber.longValue());
            }
        }
        return byVectorId;
    }
}
