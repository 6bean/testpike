package com.sixbean.testpike.aiservice.doc.domain.component;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.knowledge.api.dto.KnowledgeSearchItem;
import com.sixbean.testpike.aiservice.knowledge.api.dto.KnowledgeSearchRequest;
import com.sixbean.testpike.aiservice.knowledge.domain.component.KnowledgeChunkDocumentFactory;
import com.sixbean.testpike.aiservice.knowledge.domain.component.KnowledgeLedgerLocator;
import com.sixbean.testpike.aiservice.knowledge.domain.component.KnowledgeMetadataFields;
import com.sixbean.testpike.aiservice.knowledge.domain.service.KnowledgeSearchService;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Matching-stage contracts. Vectors are ingested in the ledger id space:
 * the metadata doc_id and the deterministic chunk-vector id both derive from
 * the tp_knowledge_doc row, whose source_ref points back at the picture's own
 * tp_document. The matcher must translate through that mapping (single-source
 * locator) before comparing anything, and drop foreign-document, unindexed
 * and stale-vector rows before the confirmation queue. Blank summaries touch
 * neither door; retrieval failures propagate to the fail-soft call site.
 */
class ImageTextSemanticMatcherTest {

    private static final long DOC = 7L;
    private static final long PROJECT = 3L;
    private static final long ASSET = 55L;
    private static final long LEDGER = 45L;

    private final KnowledgeSearchService searchService = mock(KnowledgeSearchService.class);
    private final CoreGateway coreGateway = mock(CoreGateway.class);
    private final KnowledgeLedgerLocator ledgerLocator = mock(KnowledgeLedgerLocator.class);
    private final ImageTextSemanticMatcher matcher =
            new ImageTextSemanticMatcher(searchService, coreGateway, ledgerLocator);

    @Test
    void mapsLedgerSpaceHitsBackToTheSourceDocumentChunks() {
        when(ledgerLocator.activeId(KnowledgeMetadataFields.SOURCE_TYPE_TEST_SPEC, PROJECT, DOC))
                .thenReturn(LEDGER);
        String ownSeq1 = KnowledgeChunkDocumentFactory.chunkVectorId(LEDGER, 1).toString();
        String ownSeq0 = KnowledgeChunkDocumentFactory.chunkVectorId(LEDGER, 0).toString();
        String foreignVector = KnowledgeChunkDocumentFactory.chunkVectorId(9L, 0).toString();
        when(searchService.search(any())).thenReturn(List.of(
                hit(foreignVector, 9L, 0.95),
                hit(ownSeq1, LEDGER, 0.80),
                hit("c0ffee00-0000-0000-0000-000000000000", LEDGER, 0.90),
                hit(ownSeq0, LEDGER, 0.70)));
        when(coreGateway.getDocumentChunks(DOC)).thenReturn(List.of(
                chunk(101L, 0), chunk(102L, 1)));
        when(coreGateway.bookImageSemanticCandidates(eq(DOC), eq(ASSET), any()))
                .thenReturn(Map.of("booked", 2, "belowFloor", 0, "alreadyBooked", 0, "rejected", 0));

        matcher.matchAndBook(DOC, PROJECT, ASSET, "prototype page summary");

        ArgumentCaptor<KnowledgeSearchRequest> sceneCaptor =
                ArgumentCaptor.forClass(KnowledgeSearchRequest.class);
        verify(searchService).search(sceneCaptor.capture());
        assertEquals("IMAGE_MATCH", sceneCaptor.getValue().scene());
        assertEquals(PROJECT, sceneCaptor.getValue().projectId());

        ArgumentCaptor<List<Map<String, Object>>> captor = ArgumentCaptor.forClass(List.class);
        verify(coreGateway).bookImageSemanticCandidates(eq(DOC), eq(ASSET), captor.capture());
        assertEquals(List.of(
                Map.of("chunkId", 102L, "confidence", 0.80),
                Map.of("chunkId", 101L, "confidence", 0.70)), captor.getValue());
    }

    @Test
    void ledgerlessPictureWithOpenSwitchStillRunsTheRetrievalAndBooksNothing() {
        // Amended by the cross-document driver ruling: with the switch open a
        // ledger-less picture DOES reach the retrieval (the zero-skip covered
        // here was a dead door for standalone pictures). An empty project-wide
        // result set must still answer the honest zero without any booking.
        when(ledgerLocator.activeId(KnowledgeMetadataFields.SOURCE_TYPE_TEST_SPEC, PROJECT, DOC))
                .thenReturn(null);
        when(coreGateway.getSysConfig("doc.image.crossdoc.enabled")).thenReturn("true");
        when(searchService.search(any())).thenReturn(List.of());

        Map<String, Object> receipt = matcher.matchAndBook(DOC, PROJECT, ASSET, "summary");

        verify(searchService).search(any());
        assertEquals(0, receipt.get("booked"));
        verify(coreGateway, never()).bookImageSemanticCandidates(
                org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.anyLong(), any());
        verify(coreGateway, never()).bookCrossDocumentCandidates(
                org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.anyLong(), any());
    }

    @Test
    void blankSummarySkipsBothDoors() {
        Map<String, Object> receipt = matcher.matchAndBook(DOC, PROJECT, ASSET, "   ");

        assertEquals(0, receipt.get("booked"));
        verifyNoInteractions(searchService, coreGateway, ledgerLocator);
    }

    @Test
    void unmappableHitsBookNothing() {
        when(ledgerLocator.activeId(KnowledgeMetadataFields.SOURCE_TYPE_TEST_SPEC, PROJECT, DOC))
                .thenReturn(LEDGER);
        when(searchService.search(any())).thenReturn(List.of(
                hit("c0ffee00-0000-0000-0000-000000000000", LEDGER, 0.90)));
        when(coreGateway.getDocumentChunks(DOC)).thenReturn(List.of(chunk(101L, 0)));

        Map<String, Object> receipt = matcher.matchAndBook(DOC, PROJECT, ASSET, "summary");

        assertEquals(0, receipt.get("booked"));
        verify(coreGateway, never()).bookImageSemanticCandidates(
                org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.anyLong(), any());
    }

    @Test
    void searchFailurePropagatesForFailSoftCaller() {
        when(ledgerLocator.activeId(KnowledgeMetadataFields.SOURCE_TYPE_TEST_SPEC, PROJECT, DOC))
                .thenReturn(LEDGER);
        when(searchService.search(any())).thenThrow(
                new ServiceException("embedding unavailable", BizErrorCode.AI_PROVIDER_ERROR));

        assertThrows(ServiceException.class,
                () -> matcher.matchAndBook(DOC, PROJECT, ASSET, "summary"));
    }

    @Test
    void foreignLedgerHitsRouteToTheCrossDocumentDoor() {
        when(ledgerLocator.activeId(KnowledgeMetadataFields.SOURCE_TYPE_TEST_SPEC, PROJECT, DOC))
                .thenReturn(LEDGER);
        String foreignSeq2 = KnowledgeChunkDocumentFactory.chunkVectorId(9L, 2).toString();
        String foreignSeq1 = KnowledgeChunkDocumentFactory.chunkVectorId(9L, 1).toString();
        when(searchService.search(any())).thenReturn(List.of(
                hit(foreignSeq2, 9L, 0.88),
                hit(foreignSeq1, 9L, 0.72),
                hit("c0ffee00-0000-0000-0000-000000000000", 9L, 0.66)));
        when(coreGateway.getDocumentChunks(DOC)).thenReturn(List.of());
        when(ledgerLocator.documentRefForLedger(9L)).thenReturn(8L);
        when(coreGateway.getDocumentChunks(8L)).thenReturn(List.of(chunk(201L, 1), chunk(202L, 2)));
        when(coreGateway.bookCrossDocumentCandidates(org.mockito.ArgumentMatchers.eq(ASSET),
                org.mockito.ArgumentMatchers.eq(8L), any()))
                .thenReturn(Map.of("booked", 1, "belowFloor", 1, "alreadyBooked", 0, "rejected", 0));

        Map<String, Object> receipt = matcher.matchAndBook(DOC, PROJECT, ASSET, "prototype card");

        ArgumentCaptor<List<Map<String, Object>>> captor = ArgumentCaptor.forClass(List.class);
        verify(coreGateway).bookCrossDocumentCandidates(
                org.mockito.ArgumentMatchers.eq(ASSET), org.mockito.ArgumentMatchers.eq(8L),
                captor.capture());
        assertEquals(List.of(
                Map.of("chunkId", 202L, "confidence", 0.88),
                Map.of("chunkId", 201L, "confidence", 0.72)), captor.getValue());
        verify(coreGateway, never()).bookImageSemanticCandidates(
                org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.anyLong(), any());
        assertEquals(1L, ((Number) receipt.get("booked")).longValue());
        assertEquals(1L, ((Number) receipt.get("belowFloor")).longValue());
    }

    @Test
    void crossdocSwitchOffKeepsTheSameDocumentPassOnly() {
        when(ledgerLocator.activeId(KnowledgeMetadataFields.SOURCE_TYPE_TEST_SPEC, PROJECT, DOC))
                .thenReturn(LEDGER);
        String ownSeq1 = KnowledgeChunkDocumentFactory.chunkVectorId(LEDGER, 1).toString();
        String foreignSeq2 = KnowledgeChunkDocumentFactory.chunkVectorId(9L, 2).toString();
        when(searchService.search(any())).thenReturn(List.of(
                hit(ownSeq1, LEDGER, 0.80), hit(foreignSeq2, 9L, 0.95)));
        when(coreGateway.getDocumentChunks(DOC)).thenReturn(List.of(chunk(102L, 1)));
        when(coreGateway.getSysConfig("doc.image.crossdoc.enabled")).thenReturn("false");
        when(coreGateway.bookImageSemanticCandidates(
                org.mockito.ArgumentMatchers.eq(DOC),
                org.mockito.ArgumentMatchers.eq(ASSET), any()))
                .thenReturn(Map.of("booked", 1, "belowFloor", 0, "alreadyBooked", 0, "rejected", 0));

        matcher.matchAndBook(DOC, PROJECT, ASSET, "prototype card");

        verify(coreGateway, never()).bookCrossDocumentCandidates(
                org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.anyLong(), any());
        verify(ledgerLocator, never()).documentRefForLedger(
                org.mockito.ArgumentMatchers.anyLong());
    }

    @Test
    void aPictureDocumentWithNoLedgerStillBooksForeignLedgerHits() {
        // Standalone prototype pictures carry no chapters and never own a
        // knowledge ledger: the missing own-side ledger must not short-circuit
        // the cross-document channel, which retrieves project-wide and books
        // through the core stratified door anyway.
        when(ledgerLocator.activeId(KnowledgeMetadataFields.SOURCE_TYPE_TEST_SPEC, PROJECT, DOC))
                .thenReturn(null);
        when(coreGateway.getSysConfig("doc.image.crossdoc.enabled")).thenReturn("true");
        String foreignSeq2 = KnowledgeChunkDocumentFactory.chunkVectorId(9L, 2).toString();
        String foreignSeq0 = KnowledgeChunkDocumentFactory.chunkVectorId(9L, 0).toString();
        when(searchService.search(any())).thenReturn(List.of(
                hit(foreignSeq2, 9L, 0.91), hit(foreignSeq0, 9L, 0.60)));
        when(ledgerLocator.documentRefForLedger(9L)).thenReturn(12L);
        when(coreGateway.getDocumentChunks(12L)).thenReturn(List.of(
                chunk(201L, 0), chunk(202L, 2)));
        when(coreGateway.bookCrossDocumentCandidates(org.mockito.ArgumentMatchers.eq(ASSET),
                org.mockito.ArgumentMatchers.eq(12L), any()))
                .thenReturn(Map.of("booked", 1, "belowFloor", 1, "alreadyBooked", 0, "rejected", 0));

        Map<String, Object> receipt =
                matcher.matchAndBook(DOC, PROJECT, ASSET, "standalone prototype card");

        verify(searchService).search(any());
        ArgumentCaptor<List<Map<String, Object>>> captor = ArgumentCaptor.forClass(List.class);
        verify(coreGateway).bookCrossDocumentCandidates(
                org.mockito.ArgumentMatchers.eq(ASSET),
                org.mockito.ArgumentMatchers.eq(12L), captor.capture());
        assertEquals(List.of(
                Map.of("chunkId", 202L, "confidence", 0.91),
                Map.of("chunkId", 201L, "confidence", 0.60)), captor.getValue(),
                "the matcher forwards every resolved hit; tiering is the core door's");
        assertEquals(1L, ((Number) receipt.get("booked")).longValue(),
                "the cross-document receipt flows back");
        assertEquals(1L, ((Number) receipt.get("belowFloor")).longValue(),
                "the below-floor count merges from the cross-document door");
        verify(coreGateway, never()).bookImageSemanticCandidates(
                org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.anyLong(), any());
    }

    @Test
    void aPictureDocumentWithNoLedgerAndCrossdocOffSkipsTheRetrieval() {
        // With the cross-document switch closed a ledger-less picture has no
        // channel at all: the pass must not spend a retrieval round-trip and
        // answers the zero receipt, exactly as it did before this driver.
        when(ledgerLocator.activeId(KnowledgeMetadataFields.SOURCE_TYPE_TEST_SPEC, PROJECT, DOC))
                .thenReturn(null);
        when(coreGateway.getSysConfig("doc.image.crossdoc.enabled")).thenReturn("false");

        Map<String, Object> receipt =
                matcher.matchAndBook(DOC, PROJECT, ASSET, "standalone prototype card");

        verifyNoInteractions(searchService);
        verify(coreGateway, never()).bookCrossDocumentCandidates(
                org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.anyLong(), any());
        assertEquals(0, receipt.get("booked"));
    }

    @Test
    void foreignLedgerResolvingBackToTheOwnDocumentIsNotRebooked() {
        when(ledgerLocator.activeId(KnowledgeMetadataFields.SOURCE_TYPE_TEST_SPEC, PROJECT, DOC))
                .thenReturn(LEDGER);
        String staleOwnLedger = KnowledgeChunkDocumentFactory.chunkVectorId(9L, 0).toString();
        when(searchService.search(any())).thenReturn(List.of(hit(staleOwnLedger, 9L, 0.90)));
        when(coreGateway.getDocumentChunks(DOC)).thenReturn(List.of());
        when(ledgerLocator.documentRefForLedger(9L)).thenReturn(DOC);

        Map<String, Object> receipt = matcher.matchAndBook(DOC, PROJECT, ASSET, "prototype card");

        verify(coreGateway, never()).bookCrossDocumentCandidates(
                org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.anyLong(), any());
        assertEquals(0, receipt.get("booked"));
    }

    private static KnowledgeSearchItem hit(String vectorId, long docId, double similarity) {
        return new KnowledgeSearchItem(vectorId, docId, null,
                KnowledgeMetadataFields.SOURCE_TYPE_TEST_SPEC,
                "chapter", "content", similarity, similarity);
    }

    private static Map<String, Object> chunk(long id, int seq) {
        return Map.of("id", id, "seq", seq);
    }
}
