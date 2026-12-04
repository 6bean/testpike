package com.sixbean.testpike.aiservice.doc.domain.service.impl;

import com.sixbean.testpike.aiservice.doc.api.dto.ImageTranscribeOutcome;
import com.sixbean.testpike.aiservice.ocr.api.dto.OcrFallbackOutcome;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Scanned-PDF raster transcription leg (batch DOCX/IMG, picture-only PDF
 * auto-transcription): a PDF that arrived on the image-parse channel is
 * rendered page by page, every page rides the shared two-level leg (vision
 * verbatim first, OCR fallback second), and the stitched markdown books
 * provenance {@code raster-pdf} on the write-back receipt.
 * Both fake seams come from the shared harness (R40) — the same core door,
 * fetch gate, provider chain and event store the image suites exercise, so a
 * seam change cannot silently split behavior between the two suites.
 */
class ScannedPdfRasterTranscribeTest extends ImageTranscriberTestHarness {

    private static final long DOC_ID = 7L;
    private static final long PROJECT_ID = 42L;
    private static final String TOKEN = "tok-raster-1";

    @BeforeEach
    void routePdfThroughTheTranscriptionChannel() throws Exception {
        // The row claims to be a PDF: the routing gate sent it here because
        // its text layer came back near-empty.
        when(coreGateway.getDocument(DOC_ID)).thenReturn(Map.of("fileType", "pdf"));
        when(coreGateway.imageOriginalViewUrl(DOC_ID)).thenReturn("http://core/fake-original.pdf");
        config.put("ai.doc.pdf.raster-max-pages", "100");
        config.put("ai.doc.pdf.raster-dpi", "96");
        config.put("ai.doc.pdf.raster-max-mb", "50");
        // Vision off: every page must fall to the shared OCR leg, which the
        // fake answers with a dense text sheet.
        config.put("ai.vision.enabled", "0");
    }

    /** A genuine blank-page PDF built at runtime (no binary fixture in git). */
    private static byte[] blankPdf(int pages) throws Exception {
        try (PDDocument document = new PDDocument()) {
            for (int i = 0; i < pages; i++) {
                document.addPage(new PDPage());
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            return out.toByteArray();
        }
    }

    @Test
    void everyPageRidesTheSharedLegAndBooksRasterPdfProvenance() throws Exception {
        when(bytesFetcher.fetch(anyString(), anyInt())).thenReturn(blankPdf(2));
        when(ocrFallbackReader.read(any(), anyInt()))
                .thenReturn(OcrFallbackOutcome.dense("第一页正文", 4))
                .thenReturn(OcrFallbackOutcome.dense("第二页正文", 4));

        ImageTranscribeOutcome outcome = transcriber.transcribe(DOC_ID, PROJECT_ID, TOKEN);

        assertTrue(outcome.success(), () -> "unexpected refusal: " + outcome.errorMsg());
        assertEquals("raster-pdf", outcome.sourceType());
        assertTrue(outcome.markdown().contains("## 第 1 页"), outcome.markdown());
        assertTrue(outcome.markdown().contains("## 第 2 页"), outcome.markdown());
        assertTrue(outcome.markdown().contains("第一页正文"), outcome.markdown());
        assertTrue(outcome.markdown().contains("第二页正文"), outcome.markdown());
        // One shared-leg OCR round per page — no second transcription
        // implementation sneaks in alongside the image leg.
        verify(ocrFallbackReader, times(2)).read(any(), anyInt());
    }

    @Test
    void overCapRefusesNamingTheRealCountAndTheTunableLimit() throws Exception {
        config.put("ai.doc.pdf.raster-max-pages", "2");
        when(bytesFetcher.fetch(anyString(), anyInt())).thenReturn(blankPdf(3));

        ImageTranscribeOutcome outcome = transcriber.transcribe(DOC_ID, PROJECT_ID, TOKEN);

        assertFalse(outcome.success());
        assertNotNull(outcome.errorMsg());
        assertTrue(outcome.errorMsg().contains("3 页"), outcome.errorMsg());
        assertTrue(outcome.errorMsg().contains("上限 2"), outcome.errorMsg());
        // Refusal happens before any model/OCR spend.
        verify(ocrFallbackReader, never()).read(any(), anyInt());
    }

    @Test
    void allPagesRefusingIsAnHonestFailureNotAnEmptyDocument() throws Exception {
        when(bytesFetcher.fetch(anyString(), anyInt())).thenReturn(blankPdf(2));
        when(ocrFallbackReader.read(any(), anyInt()))
                .thenReturn(OcrFallbackOutcome.sparse(0))
                .thenReturn(OcrFallbackOutcome.sparse(1));

        ImageTranscribeOutcome outcome = transcriber.transcribe(DOC_ID, PROJECT_ID, TOKEN);

        assertFalse(outcome.success());
        assertTrue(outcome.errorMsg().contains("全部 2 页均未转录成功"), outcome.errorMsg());
    }

    @Test
    void partialFailureStaysSuccessWithHonestGapLine() throws Exception {
        when(bytesFetcher.fetch(anyString(), anyInt())).thenReturn(blankPdf(2));
        when(ocrFallbackReader.read(any(), anyInt()))
                .thenReturn(OcrFallbackOutcome.dense("第一页正文", 4))
                .thenReturn(OcrFallbackOutcome.sparse(0));

        ImageTranscribeOutcome outcome = transcriber.transcribe(DOC_ID, PROJECT_ID, TOKEN);

        assertTrue(outcome.success(), () -> "unexpected refusal: " + outcome.errorMsg());
        assertEquals("raster-pdf", outcome.sourceType());
        assertTrue(outcome.markdown().contains("第一页正文"), outcome.markdown());
        assertTrue(outcome.markdown().contains("第 2 页未能转录"), outcome.markdown());
    }
}
