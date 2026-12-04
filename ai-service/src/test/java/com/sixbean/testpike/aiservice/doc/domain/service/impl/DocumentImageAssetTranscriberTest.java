package com.sixbean.testpike.aiservice.doc.domain.service.impl;

import com.sixbean.testpike.aiservice.aichat.domain.component.FailureScreenshotBytesFetcher;
import com.sixbean.testpike.aiservice.doc.api.dto.ImageTranscribeOutcome;
import com.sixbean.testpike.aiservice.doc.domain.component.VisionOutputSchema;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatCompletionRequest;
import com.sixbean.testpike.aiservice.llm.domain.LlmChatResult;
import com.sixbean.testpike.aiservice.llm.domain.component.AiCallLogWriter;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmChatHandle;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.ocr.domain.service.OcrTextFallbackReader;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionFeatureRegistry;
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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Prototype-picture semantic leg of the embedded-asset transcriber. Unlike
 * the verbatim document-image transcription, an embedded prototype page is
 * summarized into a structured card (page name / navigation / field list /
 * actions / validation hints) so a large figure bundle stays budget-friendly.
 * The card is produced by the vision model ONLY: OCR lines cannot express
 * page structure, so a disabled, unconfigured or empty vision answer must be
 * an honest refusal naming the settings key and the operator entry point —
 * never a raw OCR dump disguised as a summary card.
 * <p>L2 isolation scope: transport seams (core door, storage fetch, provider
 * chain) are fakes; the routing/guarding logic under test is real, matching
 * the posture of {@link DocumentImageTranscriberTest}.
 */
class DocumentImageAssetTranscriberTest extends ImageTranscriberTestHarness {

    private static final long ASSET_ID = 4242L;
    private static final long PROJECT_ID = 9L;

    /** Summary-leg defaults on top of the shared vision/size defaults. */
    @BeforeEach
    void seedAssetLegConfig() {
        config.put("ai.doc.image.summary-max-chars", "4000");
    }

    private void stubAssetBytes(byte[] bytes) {
        when(coreGateway.imageAssetViewUrl(ASSET_ID)).thenReturn("http://storage/asset-presigned");
        when(bytesFetcher.fetch(anyString(), anyInt())).thenReturn(bytes);
    }

    @Test
    void summaryLegArchivesTheExactPictureBeforeTheModelSeesIt() throws Exception {
        byte[] picture = png(8, 8);
        stubAssetBytes(picture);
        when(llmFallbackChain.chatHandle(any(ChatCompletionRequest.class), eq(PROJECT_ID), any()))
                .thenReturn(new LlmChatHandle(
                        new LlmChatResult("## 页面名\n列表", "fake-provider", "vision-x", 10, 20, 30L), null));

        transcriber.transcribeAsset(ASSET_ID, PROJECT_ID, "tok-arc");

        ArgumentCaptor<byte[]> archived = ArgumentCaptor.forClass(byte[].class);
        verify(visionMaterialArchive).archive(
                eq(VisionOutputSchema.Feature.PROTOTYPE_SUMMARY.token()),
                eq(VisionFeatureRegistry.TARGET_DOCUMENT_IMAGE), eq("asset-" + ASSET_ID),
                anyString(), archived.capture());
        assertArrayEquals(picture, archived.getValue(),
                "the prototype picture the model saw is archived byte for byte for a re-run");
    }

    @Test
    void visionLegBooksStructuredSummaryCardNotVerbatim() throws Exception {
        stubAssetBytes(png(8, 8));
        String card = "## 页面名\n标签页管理\n## 字段清单\n- 名称（必填）";
        when(llmFallbackChain.chatHandle(any(ChatCompletionRequest.class), eq(PROJECT_ID), any()))
                .thenReturn(new LlmChatHandle(
                        new LlmChatResult(card, "fake-provider", "vision-x", 10, 20, 30L), null));

        ImageTranscribeOutcome outcome = transcriber.transcribeAsset(ASSET_ID, PROJECT_ID, "tok-a");

        assertTrue(outcome.success(), "vision leg should book the card: " + outcome.errorMsg());
        assertEquals(card, outcome.markdown());
        assertEquals("vision-summary", outcome.sourceType(),
                "an asset-leg success must book the semantic-summary provenance");
        ArgumentCaptor<ChatCompletionRequest> request =
                ArgumentCaptor.forClass(ChatCompletionRequest.class);
        verify(llmFallbackChain).chatHandle(request.capture(), eq(PROJECT_ID), any());
        String promptText = String.valueOf(request.getValue());
        assertTrue(promptText.contains("页面名"), "summary card must ask for the page name section");
        assertTrue(promptText.contains("导航"), "summary card must ask for the navigation section");
        assertTrue(promptText.contains("字段清单"), "summary card must ask for the field list section");
        assertTrue(promptText.contains("校验提示"), "summary card must ask for the validation section");
        assertFalse(promptText.contains("对这张图片执行逐字转录"),
                "the asset leg must NOT carry the verbatim transcription contract "
                        + "(a keep-verbatim negative clause in the summary rules is fine; "
                        + "the verbatim demand sentence is not)");
        assertTrue(promptText.contains("base64,"), "asset bytes must be inlined as a data url");
        verify(aiCallLogWriter).insert(eq(PROJECT_ID), anyString(), anyString(),
                eq("原型图语义摘要"), anyInt(), anyInt(), anyLong());
        verifyNoInteractions(ocrFallbackReader);
    }

    @Test
    void visionDisabledRefusesWithoutAnyRemoteCall() throws Exception {
        config.put("ai.vision.enabled", "0");
        stubAssetBytes(png(8, 8));

        ImageTranscribeOutcome outcome = transcriber.transcribeAsset(ASSET_ID, PROJECT_ID, "tok-a");

        assertFalse(outcome.success(), "a summary card is never faked without the vision leg");
        assertTrue(outcome.errorMsg().contains("ai.vision.enabled"),
                "refusal must name the switch: " + outcome.errorMsg());
        verifyNoInteractions(llmFallbackChain);
        verifyNoInteractions(ocrFallbackReader);
    }

    @Test
    void visionModelMissingRefusesNamingTheKeyAndEntry() throws Exception {
        config.remove("ai.vision.model");
        stubAssetBytes(png(8, 8));

        ImageTranscribeOutcome outcome = transcriber.transcribeAsset(ASSET_ID, PROJECT_ID, "tok-a");

        assertFalse(outcome.success());
        assertTrue(outcome.errorMsg().contains("ai.vision.model"),
                "refusal must name the model key: " + outcome.errorMsg());
        assertTrue(outcome.errorMsg().contains("系统设置"),
                "refusal must name the settings entry point: " + outcome.errorMsg());
        verifyNoInteractions(ocrFallbackReader);
    }

    @Test
    void emptyVisionAnswerIsHonestRefusalNotOcrDump() throws Exception {
        stubAssetBytes(png(8, 8));
        when(llmFallbackChain.chatHandle(any(ChatCompletionRequest.class), eq(PROJECT_ID), any()))
                .thenReturn(new LlmChatHandle(
                        new LlmChatResult("   ", "fake-provider", "vision-x", 1, 1, 5L), null));

        ImageTranscribeOutcome outcome = transcriber.transcribeAsset(ASSET_ID, PROJECT_ID, "tok-a");

        assertFalse(outcome.success(), "an empty answer must not book a done row");
        assertTrue(outcome.errorMsg().contains("视觉"),
                "refusal must name the vision leg: " + outcome.errorMsg());
        verifyNoInteractions(ocrFallbackReader);
    }

    @Test
    void fetchFailureNamesAssetIdAndRepairEntry() throws Exception {
        when(coreGateway.imageAssetViewUrl(ASSET_ID))
                .thenThrow(new IllegalStateException("asset row has no stored bytes"));

        ImageTranscribeOutcome outcome = transcriber.transcribeAsset(ASSET_ID, PROJECT_ID, "tok-a");

        assertFalse(outcome.success());
        assertTrue(outcome.errorMsg().contains("重新上传"),
                "refusal must offer the operator repair path: " + outcome.errorMsg());
        verifyNoInteractions(llmFallbackChain);
    }

    @Test
    void oversizedCardIsCappedWithVisibleNote() throws Exception {
        config.put("ai.doc.image.summary-max-chars", "50");
        stubAssetBytes(png(8, 8));
        when(llmFallbackChain.chatHandle(any(ChatCompletionRequest.class), eq(PROJECT_ID), any()))
                .thenReturn(new LlmChatHandle(new LlmChatResult(
                        "字".repeat(300), "fake-provider", "vision-x", 10, 20, 30L), null));

        ImageTranscribeOutcome outcome = transcriber.transcribeAsset(ASSET_ID, PROJECT_ID, "tok-a");

        assertTrue(outcome.success());
        assertTrue(outcome.markdown().contains("截断"),
                "a capped card must announce the cap: " + outcome.markdown());
        assertTrue(outcome.markdown().length() <= 50);
    }

    /**
     * Requirement annotation lines drawn on a mockup (an identifier-prefixed
     * note such as {@code REQ-I01: ...}) are frequently the ONLY carrier of
     * that requirement — the surrounding spec text does not repeat it, so a
     * summary card that paraphrases them away loses the fact for good. The
     * rules therefore need a dedicated section that quotes those lines
     * verbatim, and the blanket "do not transcribe the whole page" ban has to
     * stay scoped so it cannot swallow that section.
     */
    @Test
    void summaryRulesQuoteRequirementAnnotationLinesVerbatim() throws Exception {
        stubAssetBytes(png(8, 8));
        when(llmFallbackChain.chatHandle(any(ChatCompletionRequest.class), eq(PROJECT_ID), any()))
                .thenReturn(new LlmChatHandle(new LlmChatResult(
                        "## 需求标注\nREQ-I01：费率输入框失焦即校验并以红字提示",
                        "fake-provider", "vision-x", 10, 20, 30L), null));

        ImageTranscribeOutcome outcome = transcriber.transcribeAsset(ASSET_ID, PROJECT_ID, "tok-a");
        assertTrue(outcome.success(), "summary leg must keep working: " + outcome.errorMsg());

        ArgumentCaptor<ChatCompletionRequest> request =
                ArgumentCaptor.forClass(ChatCompletionRequest.class);
        verify(llmFallbackChain).chatHandle(request.capture(), eq(PROJECT_ID), any());
        String promptText = String.valueOf(request.getValue());

        int section = promptText.indexOf("需求标注");
        assertTrue(section >= 0,
                "the summary card must ask for a requirement annotation section");
        String sectionRules = promptText.substring(section);
        assertTrue(sectionRules.contains("REQ"),
                "the annotation section must name the identifier-prefixed line shape");
        assertTrue(sectionRules.contains("逐字") || sectionRules.contains("原样"),
                "the annotation section must demand a verbatim quote, not a paraphrase");

        int ban = promptText.indexOf("不要逐字转录整页文字");
        assertTrue(ban >= 0, "the page-wide verbatim ban is expected to stay in the rules");
        String qualifier = promptText.substring(Math.max(0, ban - 40), ban);
        assertTrue(qualifier.contains("需求标注"),
                "the verbatim ban must be scoped to exclude the annotation section, but the "
                        + "text right before it reads: " + qualifier);
    }

    /**
     * A card whose sections overflow their quotas must keep every section
     * (nothing silently falls off the tail), announce each cut inside the
     * section, and name the cut sections on the operator progress line. The
     * annotation section rides its own wider quota, so a long field list can
     * never eat the requirement lines.
     */
    @Test
    void sectionQuotasCutInPlaceAndTheProgressLineNamesEveryCut() throws Exception {
        config.put("ai.doc.image.summary-max-chars", "12000");
        config.put("ai.doc.image.summary.section-max-chars", "40");
        config.put("ai.doc.image.summary.annotation-max-chars", "120");
        stubAssetBytes(png(8, 8));
        String card = "## 页面名\n标签页管理\n"
                + "## 字段清单\n" + "字".repeat(400) + "\n"
                + "## 需求标注\nREQ-I01：" + "注".repeat(400);
        when(llmFallbackChain.chatHandle(any(ChatCompletionRequest.class), eq(PROJECT_ID), any()))
                .thenReturn(new LlmChatHandle(
                        new LlmChatResult(card, "fake-provider", "vision-x", 10, 20, 30L), null));

        ImageTranscribeOutcome outcome = transcriber.transcribeAsset(ASSET_ID, PROJECT_ID, "tok-a");

        assertTrue(outcome.success(), "a cut card still books: " + outcome.errorMsg());
        String markdown = outcome.markdown();
        assertTrue(markdown.contains("## 页面名"), "untouched sections must survive");
        assertTrue(markdown.contains("标签页管理"), "untouched section text stays verbatim");
        assertTrue(markdown.contains("## 字段清单"), "a cut section keeps its heading");
        assertTrue(markdown.contains("## 需求标注"),
                "the annotation section must never fall off the tail");
        assertTrue(markdown.contains("保留前 40 字"), "the field list announces its own quota");
        assertTrue(markdown.contains("保留前 120 字"), "the annotation section rides its wider quota");
        assertTrue(markdown.length() <= 12000, "the total quota still binds");

        ArgumentCaptor<String> summaries = ArgumentCaptor.forClass(String.class);
        verify(store, org.mockito.Mockito.atLeastOnce()).record(
                eq(DocumentImageTranscriberImpl.EVENT_JOB_KIND), anyString(), anyString(),
                anyString(), summaries.capture(), any());
        String progressLine = summaries.getAllValues().stream()
                .filter(line -> line.contains("原型图摘要结束"))
                .findFirst().orElseThrow();
        assertTrue(progressLine.contains("字段清单") && progressLine.contains("需求标注"),
                "the progress line must name every cut section: " + progressLine);
    }
}
