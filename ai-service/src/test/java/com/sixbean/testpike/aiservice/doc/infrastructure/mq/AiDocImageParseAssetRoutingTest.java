package com.sixbean.testpike.aiservice.doc.infrastructure.mq;

import com.sixbean.testpike.aiservice.doc.api.dto.ImageTranscribeOutcome;
import com.sixbean.testpike.aiservice.doc.domain.service.DocumentImageTranscriber;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.idempotent.ImageParseDedupKeys;
import com.sixbean.testpike.common.mq.AiDocImageParseMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Asset-branch routing of the image-parse consumption seam. An embedded
 * picture message carries {@code imageAssetId > 0} and must run the semantic
 * summary leg, booking the receipt on the ASSET door (summary field), while a
 * legacy document message keeps the verbatim document door byte-identically —
 * one queue, one consumer, two write-back doors (R40: no second pipeline).
 * Dedup grammar: the asset dimension keeps two asset messages of one
 * generation distinct, and the document spelling never changes.
 */
class AiDocImageParseAssetRoutingTest {

    private static final long DOC_ID = 77L;
    private static final long ASSET_ID = 4242L;
    private static final long PROJECT_ID = 9L;

    private DocumentImageTranscriber transcriber;
    private CoreGateway coreGateway;
    private AiDocImageParseIdempotentRunner runner;

    @BeforeEach
    void setUp() {
        transcriber = mock(DocumentImageTranscriber.class);
        coreGateway = mock(CoreGateway.class);
        runner = new AiDocImageParseIdempotentRunner(transcriber, coreGateway,
                org.mockito.Mockito.mock(
                        com.sixbean.testpike.aiservice.doc.domain.component.ImageTextSemanticMatcher.class));
    }

    @Test
    void assetMessageRunsSummaryLegAndBooksAssetDoorOnly() {
        AiDocImageParseMessage message =
                new AiDocImageParseMessage(DOC_ID, PROJECT_ID, 1L, "tok-a", ASSET_ID);
        when(transcriber.transcribeAsset(ASSET_ID, PROJECT_ID, "tok-a"))
                .thenReturn(ImageTranscribeOutcome.ok("## 页面名\n标签页管理", "vision-summary"));

        runner.run(message, "lease-1", 60L);

        verify(transcriber).transcribeAsset(ASSET_ID, PROJECT_ID, "tok-a");
        verify(transcriber, never()).transcribe(anyLong(), anyLong(), anyString());
        ArgumentCaptor<Map<String, Object>> body = ArgumentCaptor.forClass(Map.class);
        verify(coreGateway).writeImageAssetParseResult(eq(ASSET_ID), body.capture());
        verify(coreGateway, never()).writeImageParseResult(anyLong(), any());
        assertEquals(Boolean.TRUE, body.getValue().get("success"));
        assertEquals("vision-summary", body.getValue().get("sourceType"));
        assertTrue(String.valueOf(body.getValue().get("summary")).contains("页面名"),
                "the summary card travels on the asset door under the summary field");
    }

    @Test
    void assetDoorTerminalConflictIsAnExpectedNoOp() {
        AiDocImageParseMessage message =
                new AiDocImageParseMessage(DOC_ID, PROJECT_ID, 1L, "tok-a", ASSET_ID);
        when(transcriber.transcribeAsset(ASSET_ID, PROJECT_ID, "tok-a"))
                .thenReturn(ImageTranscribeOutcome.ok("card", "vision-summary"));
        org.mockito.Mockito.doThrow(new ServiceException("terminal", BizErrorCode.RESOURCE_CONFLICT))
                .when(coreGateway).writeImageAssetParseResult(eq(ASSET_ID), any());

        assertEquals("lease-1", runner.run(message, "lease-1", 60L),
                "a booked asset row superseding this receipt must ack, not retry forever");
    }

    @Test
    void documentMessageKeepsTheLegacyDoorUnchanged() {
        AiDocImageParseMessage legacy = new AiDocImageParseMessage(DOC_ID, PROJECT_ID, 1L, "tok-d");
        assertEquals(0L, legacy.imageAssetId(),
                "the four-arg spelling is the document branch by definition");
        when(transcriber.transcribe(DOC_ID, PROJECT_ID, "tok-d"))
                .thenReturn(ImageTranscribeOutcome.ok("markdown", "vision-transcribe"));

        runner.run(legacy, "lease-2", 60L);

        verify(transcriber, never()).transcribeAsset(anyLong(), anyLong(), anyString());
        ArgumentCaptor<Map<String, Object>> body = ArgumentCaptor.forClass(Map.class);
        verify(coreGateway).writeImageParseResult(eq(DOC_ID), body.capture());
        verify(coreGateway, never()).writeImageAssetParseResult(anyLong(), any());
        assertEquals("tok-d", body.getValue().get("parseToken"),
                "the document door keeps its generation-token guard body");
    }

    @Test
    void dedupGrammarSeparatesAssetsAndKeepsDocumentSpelling() {
        AiDocImageParseMessage doc = new AiDocImageParseMessage(DOC_ID, PROJECT_ID, 1L, "tok");
        AiDocImageParseMessage first = new AiDocImageParseMessage(DOC_ID, PROJECT_ID, 1L, "tok", 11L);
        AiDocImageParseMessage second = new AiDocImageParseMessage(DOC_ID, PROJECT_ID, 1L, "tok", 22L);

        assertEquals(ImageParseDedupKeys.dedupKey(DOC_ID, "tok"),
                ImageParseDedupKeys.dedupKey(doc),
                "the legacy two-arg spelling must stay byte-identical for in-flight messages");
        assertNotEquals(ImageParseDedupKeys.dedupKey(first), ImageParseDedupKeys.dedupKey(second),
                "two assets of one generation must never dedup each other away");
        assertNotEquals(ImageParseDedupKeys.dedupKey(doc), ImageParseDedupKeys.dedupKey(first));
        assertTrue(ImageParseDedupKeys.lockKeyPrefixFor(first).startsWith(
                ImageParseDedupKeys.lockKeyPrefix(DOC_ID)),
                "asset audit rows stay under the document prefix family");
    }
}
