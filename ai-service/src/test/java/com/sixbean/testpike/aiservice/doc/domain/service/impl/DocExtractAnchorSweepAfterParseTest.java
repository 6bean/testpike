package com.sixbean.testpike.aiservice.doc.domain.service.impl;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The quiet anchor sweep that follows a successful extraction.
 * <p>
 * A document that parsed again is usually a re-upload, so the project's open
 * source-anchor losses can often be reattached to the fresh chunks without any
 * human step. The pinned contract: the sweep fires right after the landing
 * write of the same run, its failure never turns a good extraction into a
 * failed one (losses simply stay open for the manual relink door), and a run
 * that never reached the landing write never sweeps.
 * <p>
 * L2 isolation on the infrastructure seams through the shared doc-extraction
 * fixture; the real chain behaviour lives in the live-db contract suite.
 */
class DocExtractAnchorSweepAfterParseTest {

    private static final long DOC_ID = 96L;
    private static final long PROJECT_ID = 86L;
    private static final String TOKEN = "gen-token-anchor-sweep-001";

    private final DocExtractTestFixtures fixtures =
            new DocExtractTestFixtures(DOC_ID, PROJECT_ID, TOKEN);
    private final CoreGateway coreGateway = fixtures.coreGateway();
    private final DocExtractServiceImpl service = fixtures.pipeline();

    @Test
    void sweepRunsRightAfterTheLandingWrite() {
        fixtures.stubHappyChain();

        service.extract(fixtures.message());

        InOrder order = inOrder(coreGateway);
        order.verify(coreGateway).writeExtractionResult(eq(DOC_ID), anyList(), eq(TOKEN));
        order.verify(coreGateway).reanchorRequirementAnchors(PROJECT_ID);
    }

    @Test
    void sweepFailureNeverBreaksTheExtraction() {
        fixtures.stubHappyChain();
        when(coreGateway.reanchorRequirementAnchors(PROJECT_ID))
                .thenThrow(new RuntimeException("core unreachable"));

        assertDoesNotThrow(() -> service.extract(fixtures.message()),
                "sweep failure must stay a warning: the extraction result is already written");

        verify(coreGateway).writeExtractionResult(eq(DOC_ID), any(), eq(TOKEN));
        verify(coreGateway, never()).markExtractionFailed(anyLong(), any(), any());
    }

    @Test
    void runWithoutChunksDoesNotSweep() {
        when(fixtures.llmRouter().route(PROJECT_ID)).thenReturn(DocExtractTestFixtures.endpoint());
        when(coreGateway.getDocumentChunks(DOC_ID)).thenReturn(List.of());

        assertThrows(RuntimeException.class, () -> service.extract(fixtures.message()));

        verify(coreGateway, never()).reanchorRequirementAnchors(anyLong());
    }
}
