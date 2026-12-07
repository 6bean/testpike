package com.sixbean.testpike.aiservice.doc.domain.service.impl;

import com.sixbean.testpike.aiservice.aichat.domain.component.FailureScreenshotBytesFetcher;
import com.sixbean.testpike.aiservice.doc.api.dto.ImageTranscribeOutcome;
import com.sixbean.testpike.aiservice.doc.domain.component.VisionOutputSchema;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatCompletionRequest;
import com.sixbean.testpike.aiservice.llm.domain.LlmChatResult;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmChatHandle;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.ocr.api.dto.OcrFallbackOutcome;
import com.sixbean.testpike.aiservice.ocr.domain.service.OcrTextFallbackReader;
import com.sixbean.testpike.aiservice.llm.domain.component.AiCallLogWriter;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionFeatureRegistry;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Image-document transcriber routing contract:
 * the vision leg is the primary path with a verbatim-transcription prompt and
 * call accounting; a disabled or unconfigured vision route (and a failing
 * vision leg itself) falls back to the shared OCR reader WITHOUT any LLM call
 * on the disabled path; sparse or failed OCR produces an honest refusal that
 * names the line count and the settings keys; an over-long transcription is
 * capped with a visible truncation note; oversized pixels are downscaled
 * before crossing to the model; a non-image document never triggers a remote
 * call at all. Every run also lands a kickoff / per-leg / terminal frame trio
 * on the shared process-event door under job_kind = doc-image-parse, so the
 * row-level revisit entry can replay what happened after the run sealed.
 * <p>L2 isolation scope: transport seams (core door, storage fetch, provider
 * chain) are fakes; the routing/guarding logic under test is the real
 * implementation, the same posture as the extraction-domain unit suites.
 */
class DocumentImageTranscriberTest extends ImageTranscriberTestHarness {

    private static final long DOC_ID = 77L;
    private static final long PROJECT_ID = 9L;

    /** Verbatim-leg defaults on top of the shared vision/size defaults. */
    @BeforeEach
    void seedDocumentLegConfig() {
        config.put("ai.doc.image.transcribe-max-chars", "20000");
        config.put("ai.ocr.fallback-line-min", "3");
    }

    private void stubImageDocument(String fileType) {
        when(coreGateway.getDocument(DOC_ID)).thenReturn(Map.of("fileType", fileType));
    }

    private void stubOriginalBytes(byte[] bytes) {
        when(coreGateway.imageOriginalViewUrl(DOC_ID)).thenReturn("http://storage/presigned");
        when(bytesFetcher.fetch(anyString(), anyInt())).thenReturn(bytes);
    }

    @Test
    void visionLegTranscribesVerbatimAndLogsTheCall() throws Exception {
        stubImageDocument("png");
        stubOriginalBytes(png(8, 8));
        String markdown = "# 标题\n\n| a | b |\n|---|---|\n| 1 | 2 |";
        when(llmFallbackChain.chatHandle(any(ChatCompletionRequest.class), eq(PROJECT_ID), any()))
                .thenReturn(new LlmChatHandle(
                        new LlmChatResult(markdown, "fake-provider", "vision-x", 10, 20, 30L), null));

        ImageTranscribeOutcome outcome = transcriber.transcribe(DOC_ID, PROJECT_ID, "tok-9");

        assertTrue(outcome.success(), "vision leg should land the transcription: " + outcome.errorMsg());
        assertEquals(markdown, outcome.markdown());
        assertEquals("vision-transcribe", outcome.sourceType(),
                "a vision-leg success must book the vision provenance leg");
        ArgumentCaptor<ChatCompletionRequest> request =
                ArgumentCaptor.forClass(ChatCompletionRequest.class);
        verify(llmFallbackChain).chatHandle(request.capture(), eq(PROJECT_ID), any());
        String promptText = String.valueOf(request.getValue());
        assertTrue(promptText.contains("逐字转录"), "contract prompt must demand verbatim transcription");
        assertTrue(promptText.contains("GFM") || promptText.contains("Markdown"),
                "contract prompt must demand markdown tables");
        assertTrue(promptText.contains("【不可辨】"),
                "contract prompt must keep the illegible marker rule");
        assertTrue(promptText.contains("base64,"), "image bytes must be inlined as a data url");
        verify(aiCallLogWriter).insert(eq(PROJECT_ID), anyString(), anyString(), anyString(),
                anyInt(), anyInt(), anyLong());
    }

    @Test
    void visionLegArchivesTheExactPictureBeforeTheModelSeesIt() throws Exception {
        byte[] picture = png(8, 8);
        stubImageDocument("png");
        stubOriginalBytes(picture);
        when(llmFallbackChain.chatHandle(any(ChatCompletionRequest.class), eq(PROJECT_ID), any()))
                .thenReturn(new LlmChatHandle(
                        new LlmChatResult("verbatim", "fake-provider", "vision-x", 10, 20, 30L), null));

        transcriber.transcribe(DOC_ID, PROJECT_ID, "tok-arc");

        ArgumentCaptor<byte[]> archived = ArgumentCaptor.forClass(byte[].class);
        verify(visionMaterialArchive).archive(
                eq(VisionOutputSchema.Feature.VERBATIM_TRANSCRIPT.token()),
                eq(VisionFeatureRegistry.TARGET_DOCUMENT_IMAGE), eq(String.valueOf(DOC_ID)),
                anyString(), archived.capture());
        assertArrayEquals(picture, archived.getValue(),
                "the picture the model saw is archived byte for byte, so a re-run needs no re-upload");
    }

    @Test
    void visionDisabledRoutesToOcrWithoutAnyLlmCall() throws Exception {
        config.put("ai.vision.enabled", "0");
        stubImageDocument("png");
        stubOriginalBytes(png(8, 8));
        when(ocrFallbackReader.read(any(), eq(3))).thenReturn(OcrFallbackOutcome
                .dense("<ocr_derived>\nrow | text\n</ocr_derived>", 4));

        ImageTranscribeOutcome outcome = transcriber.transcribe(DOC_ID, PROJECT_ID, "tok-9");

        assertTrue(outcome.success(), "dense OCR fallback must transcribe: " + outcome.errorMsg());
        assertTrue(outcome.markdown().contains("<ocr_derived>"),
                "fallback markdown must keep the provenance markers");
        assertEquals("ocr-transcribe", outcome.sourceType(),
                "an OCR-leg success must book the OCR provenance leg");
        verifyNoInteractions(llmFallbackChain);
    }

    @Test
    void sparseOcrRefusesWithLineCountAndKeyGuidance() throws Exception {
        config.put("ai.vision.enabled", "0");
        stubImageDocument("png");
        stubOriginalBytes(png(8, 8));
        when(ocrFallbackReader.read(any(), eq(3))).thenReturn(OcrFallbackOutcome.sparse(1));

        ImageTranscribeOutcome outcome = transcriber.transcribe(DOC_ID, PROJECT_ID, "tok-9");

        assertFalse(outcome.success());
        assertTrue(outcome.errorMsg().contains("1 行"),
                "refusal must name the line count: " + outcome.errorMsg());
        assertTrue(outcome.errorMsg().contains(ProjectLlmRouter.MISSING_VISUAL_ROW_GUIDANCE),
                "refusal must name the settings key that enables the vision leg");
    }

    @Test
    void visionLegFailureFallsBackToOcrLeg() throws Exception {
        stubImageDocument("png");
        stubOriginalBytes(png(8, 8));
        when(llmFallbackChain.chatHandle(any(ChatCompletionRequest.class), eq(PROJECT_ID), any()))
                .thenThrow(new IllegalStateException("provider unreachable"));
        when(ocrFallbackReader.read(any(), eq(3))).thenReturn(OcrFallbackOutcome
                .dense("<ocr_derived>\nrows\n</ocr_derived>", 5));

        ImageTranscribeOutcome outcome = transcriber.transcribe(DOC_ID, PROJECT_ID, "tok-9");

        assertTrue(outcome.success(), "a dead vision leg must degrade to OCR: " + outcome.errorMsg());
        assertTrue(outcome.markdown().contains("<ocr_derived>"));
        assertEquals("ocr-transcribe", outcome.sourceType(),
                "the degraded leg books OCR provenance, not the failed vision leg");
    }

    @Test
    void overlongTranscriptionCappedWithHonestTruncationNote() throws Exception {
        config.put("ai.doc.image.transcribe-max-chars", "20000");
        stubImageDocument("png");
        stubOriginalBytes(png(8, 8));
        when(llmFallbackChain.chatHandle(any(ChatCompletionRequest.class), eq(PROJECT_ID), any()))
                .thenReturn(new LlmChatHandle(
                        new LlmChatResult("x".repeat(25000), "fake-provider", "vision-x",
                                10, 20, 30L), null));

        ImageTranscribeOutcome outcome = transcriber.transcribe(DOC_ID, PROJECT_ID, "tok-9");

        assertTrue(outcome.success());
        assertTrue(outcome.markdown().length() <= 20000,
                "capped markdown must respect the hot key: " + outcome.markdown().length());
        assertTrue(outcome.markdown().contains("截断"),
                "a cut transcription must say so on screen");
    }

    @Test
    void oversizedImageDownscaledBeforeSending() throws Exception {
        byte[] big = png(100, 60);
        byte[] scaled = DocumentImageTranscriberImpl.downscaleIfOversized(big, 10);
        BufferedImage decoded = ImageIO.read(new java.io.ByteArrayInputStream(scaled));
        assertTrue(decoded.getWidth() <= 10 && decoded.getHeight() <= 10,
                "max side must be clamped to the configured pixel bound");

        byte[] small = png(8, 8);
        byte[] untouched = DocumentImageTranscriberImpl.downscaleIfOversized(small, 10);
        assertEquals(small.length, untouched.length, "in-size images travel byte-identical");
    }

    @Test
    void nonImageDocumentRefusesWithoutAnyRemoteCall() {
        // docx: the channel serves image-family originals and (since the
        // scanned-PDF route) pdf rows only — anything else refuses upfront.
        stubImageDocument("docx");

        ImageTranscribeOutcome outcome = transcriber.transcribe(DOC_ID, PROJECT_ID, "tok-9");

        assertFalse(outcome.success());
        assertTrue(outcome.errorMsg().contains("docx"));
        verifyNoInteractions(bytesFetcher, llmFallbackChain, ocrFallbackReader);
        verify(coreGateway, never()).imageOriginalViewUrl(anyLong());
    }

    @Test
    void aVisionRunLandsKickoffLegAndTerminalFramesUnderTheImageParseJobKind()
            throws Exception {
        stubImageDocument("png");
        stubOriginalBytes(png(8, 8));
        when(llmFallbackChain.chatHandle(any(ChatCompletionRequest.class), eq(PROJECT_ID), any()))
                .thenReturn(new LlmChatHandle(
                        new LlmChatResult("# 转录正文", "fake-provider", "vision-x",
                                10, 20, 30L), null));

        transcriber.transcribe(DOC_ID, PROJECT_ID, "tok-9");

        ArgumentCaptor<String> levels = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> summaries = ArgumentCaptor.forClass(String.class);
        verify(store, org.mockito.Mockito.atLeast(3)).record(
                eq("doc-image-parse"), eq(String.valueOf(DOC_ID)), eq("tok-9"),
                levels.capture(), summaries.capture(), any());
        assertTrue(summaries.getAllValues().get(0).contains("转录启动"),
                "the first frame of a run is the kickoff: " + summaries.getAllValues());
        assertTrue(levels.getAllValues().stream().allMatch("step"::equals),
                "a clean vision run lands step frames only: " + levels.getAllValues());
        String last = summaries.getAllValues()
                .get(summaries.getAllValues().size() - 1);
        assertTrue(last.contains("转录结束"),
                "the last frame names the terminal state: " + summaries.getAllValues());
    }

    @Test
    void bothLegsFailingSealsTheRunWithErrorFrameNamingTheCause() throws Exception {
        config.put("ai.vision.enabled", "0");
        stubImageDocument("png");
        stubOriginalBytes(png(8, 8));
        when(ocrFallbackReader.read(any(), eq(3))).thenReturn(OcrFallbackOutcome.sparse(1));

        transcriber.transcribe(DOC_ID, PROJECT_ID, "tok-9");

        ArgumentCaptor<String> levels = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> summaries = ArgumentCaptor.forClass(String.class);
        verify(store, org.mockito.Mockito.atLeast(2)).record(
                eq("doc-image-parse"), eq(String.valueOf(DOC_ID)), eq("tok-9"),
                levels.capture(), summaries.capture(), any());
        int last = levels.getAllValues().size() - 1;
        assertEquals("error", levels.getAllValues().get(last),
                "a failed run seals with an error frame: " + levels.getAllValues());
        assertTrue(summaries.getAllValues().get(last).contains("转录结束"),
                "the terminal frame states the failure: " + summaries.getAllValues());
    }
}
