package com.sixbean.testpike.aiservice.doc.domain.service.impl;

import com.sixbean.testpike.aiservice.doc.api.dto.ImageTranscribeOutcome;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatCompletionRequest;
import com.sixbean.testpike.aiservice.llm.domain.LlmChatResult;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmChatHandle;
import com.sixbean.testpike.aiservice.ocr.api.dto.OcrArchiveResult;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * OCR text layer archived with the picture summary. Three postures: a real
 * read travels with the receipt; an engine failure lands a status plus the
 * named reason while the summary still books; switching the collection off
 * skips the read entirely (no hidden cost).
 */
class DocumentImageTranscriberOcrArchiveTest extends ImageTranscriberTestHarness {

    private static final long ASSET_ID = 7373L;
    private static final long PROJECT_ID = 4L;

    private void stubAssetRun(String answer) throws Exception {
        when(coreGateway.imageAssetViewUrl(ASSET_ID)).thenReturn("http://storage/asset-presigned");
        when(bytesFetcher.fetch(anyString(), anyInt())).thenReturn(png(8, 8));
        when(llmFallbackChain.chatHandle(any(ChatCompletionRequest.class), eq(PROJECT_ID), any()))
                .thenReturn(new LlmChatHandle(
                        new LlmChatResult(answer, "fake-provider", "vision-x", 10, 20, 30L), null));
    }

    @Test
    void archivedTextTravelsWithTheReceipt() throws Exception {
        config.put("ai.doc.image.ocr-archive", "1");
        stubAssetRun("## 页面名：订单管理\n- 操作：新建订单");
        when(ocrFallbackReader.archive(any())).thenReturn(
                OcrArchiveResult.read("订单管理 | 新建订单\n状态 | 待支付", 2));

        ImageTranscribeOutcome outcome = transcriber.transcribeAsset(ASSET_ID, PROJECT_ID, "tok-ocr-1");

        assertTrue(outcome.success(), "the summary must book regardless of the archive leg");
        assertEquals(ImageTranscribeOutcome.OCR_ARCHIVED, outcome.ocrStatus(),
                "an engine read with text must land the archived status");
        assertNotNull(outcome.ocrText(), "the read text must travel with the receipt");
        assertTrue(outcome.ocrText().contains("待支付"), "the grid text must survive rendering");
        assertEquals("native-ocr-worker", outcome.ocrEngine(), "the reading engine must name itself");
        assertNull(outcome.ocrError(), "an archived read carries no error");
    }

    @Test
    void engineFailureKeepsTheSummaryAndNamesTheReason() throws Exception {
        config.put("ai.doc.image.ocr-archive", "1");
        stubAssetRun("## 页面名：登录页\n- 字段清单：账号、密码");
        when(ocrFallbackReader.archive(any())).thenReturn(
                OcrArchiveResult.failed("ocr worker not found: set TP_OCR_WORKER_PATH"));

        ImageTranscribeOutcome outcome = transcriber.transcribeAsset(ASSET_ID, PROJECT_ID, "tok-ocr-2");

        assertTrue(outcome.success(), "an archive failure must never invalidate the summary");
        assertEquals(ImageTranscribeOutcome.OCR_FAILED, outcome.ocrStatus(),
                "a failed read must land the failed status, not silence");
        assertNull(outcome.ocrText(), "no text may be invented for a failed read");
        assertTrue(outcome.ocrError().contains("TP_OCR_WORKER_PATH"),
                "the reason must name the actionable key: " + outcome.ocrError());
    }

    @Test
    void switchOffSkipsTheReadEntirely() throws Exception {
        stubAssetRun("## 页面名：首页\n- 操作：查询");

        ImageTranscribeOutcome outcome = transcriber.transcribeAsset(ASSET_ID, PROJECT_ID, "tok-ocr-3");

        assertTrue(outcome.success());
        assertNull(outcome.ocrStatus(), "a switched-off collection books no archive status");
        verify(ocrFallbackReader, never()).archive(any());
    }
}
