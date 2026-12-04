package com.sixbean.testpike.aiservice.doc.domain.service.impl;

import com.sixbean.testpike.aiservice.doc.api.dto.ImageTranscribeOutcome;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatCompletionRequest;
import com.sixbean.testpike.aiservice.llm.domain.LlmChatResult;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmChatHandle;
import com.sixbean.testpike.aiservice.ocr.api.dto.OcrFallbackOutcome;
import com.sixbean.testpike.aiservice.vision.api.dto.VisionRunFinishRequest;
import com.sixbean.testpike.aiservice.vision.api.dto.VisionRunOpenRequest;
import com.sixbean.testpike.aiservice.vision.api.dto.VisionRunView;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionRunLedger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The vision ledger must see the real runs: every model call on a document
 * picture books one row before it starts and seals it with the billed numbers
 * on success, or with the named reason on failure. A refused booking changes
 * nothing about the transcription itself.
 */
class VisionLedgerTranscribeWiringTest extends ImageTranscriberTestHarness {

    private static final long DOC_ID = 77L;
    private static final long PROJECT_ID = 9L;

    @BeforeEach
    void seedDocumentLegConfig() {
        config.put("ai.doc.image.transcribe-max-chars", "20000");
        config.put("ai.ocr.fallback-line-min", "3");
        when(visionRunService.open(any(VisionRunOpenRequest.class)))
                .thenReturn(bookedRow(42L, "verbatim-transcript"));
        when(coreGateway.getDocument(DOC_ID)).thenReturn(Map.of("fileType", "png"));
        when(coreGateway.imageOriginalViewUrl(DOC_ID)).thenReturn("http://storage/presigned");
    }

    @Test
    void visionTranscriptionBooksOneRowAndSealsItWithTheBilledNumbers() throws Exception {
        when(bytesFetcher.fetch(anyString(), anyInt())).thenReturn(png(8, 8));
        when(llmFallbackChain.chatHandle(any(ChatCompletionRequest.class), eq(PROJECT_ID), any()))
                .thenReturn(new LlmChatHandle(
                        new LlmChatResult("# t\n\nbody", "fake-provider", "vision-x", 10, 20, 30L), null));

        ImageTranscribeOutcome outcome = transcriber.transcribe(DOC_ID, PROJECT_ID, "tok-9");

        assertTrue(outcome.success(), "the vision leg should land the transcription");
        ArgumentCaptor<VisionRunOpenRequest> booking = ArgumentCaptor.forClass(VisionRunOpenRequest.class);
        verify(visionRunService).open(booking.capture());
        assertEquals("verbatim-transcript", booking.getValue().feature(),
                "the document leg must book the verbatim-transcript face");
        assertEquals("document-image", booking.getValue().targetType());
        assertEquals(String.valueOf(DOC_ID), booking.getValue().targetId(),
                "the row must name the document it analysed");
        assertEquals("vision-x", booking.getValue().model());
        assertEquals(64, booking.getValue().inputDigest().length(),
                "the booking must hash the exact bytes the model saw");

        ArgumentCaptor<VisionRunFinishRequest> sealing = ArgumentCaptor.forClass(VisionRunFinishRequest.class);
        verify(visionRunService).finish(eq(42L), sealing.capture());
        assertEquals(VisionRunLedger.STATUS_SUCCEEDED, sealing.getValue().status());
        assertEquals(10, sealing.getValue().promptTokens());
        assertEquals(20, sealing.getValue().completionTokens());
        assertEquals(30, sealing.getValue().durationMs());
    }

    @Test
    void visionFailureSealsTheRowAsFailedAndTheOcrFallbackStillAnswers() throws Exception {
        when(bytesFetcher.fetch(anyString(), anyInt())).thenReturn(png(8, 8));
        when(llmFallbackChain.chatHandle(any(ChatCompletionRequest.class), eq(PROJECT_ID), any()))
                .thenThrow(new IllegalStateException("provider timeout"));
        when(ocrFallbackReader.read(any(), eq(3))).thenReturn(OcrFallbackOutcome
                .dense("<ocr_derived>\nrow | text\n</ocr_derived>", 4));

        ImageTranscribeOutcome outcome = transcriber.transcribe(DOC_ID, PROJECT_ID, "tok-9");

        assertTrue(outcome.success(), "the OCR fallback answers when the vision leg fails");
        ArgumentCaptor<VisionRunFinishRequest> sealing = ArgumentCaptor.forClass(VisionRunFinishRequest.class);
        verify(visionRunService).finish(eq(42L), sealing.capture());
        assertEquals(VisionRunLedger.STATUS_FAILED, sealing.getValue().status());
        assertEquals("vision.transcribe.failed", sealing.getValue().errorKey(),
                "the sealed failure must carry the reason key, not a free sentence");
        assertEquals("provider timeout", sealing.getValue().errorText());
    }

    @Test
    void refusedBookingLeavesTheTranscriptionUntouched() throws Exception {
        when(visionRunService.open(any(VisionRunOpenRequest.class)))
                .thenReturn(VisionRunView.refused("verbatim-transcript", "document-image", "77",
                        "vision.run.already_running", "a live run exists"));
        when(bytesFetcher.fetch(anyString(), anyInt())).thenReturn(png(8, 8));
        when(llmFallbackChain.chatHandle(any(ChatCompletionRequest.class), eq(PROJECT_ID), any()))
                .thenReturn(new LlmChatHandle(
                        new LlmChatResult("# t\n\nbody", "fake-provider", "vision-x", 10, 20, 30L), null));

        ImageTranscribeOutcome outcome = transcriber.transcribe(DOC_ID, PROJECT_ID, "tok-9");

        assertTrue(outcome.success(), "a refused ledger booking must not block the analysis");
        org.mockito.Mockito.verify(visionRunService, org.mockito.Mockito.never())
                .finish(org.mockito.ArgumentMatchers.anyLong(), any(VisionRunFinishRequest.class));
    }

    private static VisionRunView bookedRow(long id, String feature) {
        return new VisionRunView(id, feature, "document-image", String.valueOf(DOC_ID), "digest",
                null, "vision-x", VisionRunLedger.STATUS_RUNNING, null, null, null,
                null, null, null, null, null);
    }
}
