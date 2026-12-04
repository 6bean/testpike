package com.sixbean.testpike.aiservice.doc.domain.service.impl;

import com.sixbean.testpike.aiservice.doc.api.dto.ImageTranscribeOutcome;
import com.sixbean.testpike.aiservice.doc.domain.component.VisionOutputSchema;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatCompletionRequest;
import com.sixbean.testpike.aiservice.llm.domain.LlmChatResult;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmChatHandle;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/**
 * Structured-answer wiring of the two document legs. The legs must hand the
 * validated structure along with the rendered text (so the booking door can
 * store it), and a free-text answer must degrade honestly: text kept, no
 * structure invented.
 */
class DocumentImageTranscriberStructureWiringTest extends ImageTranscriberTestHarness {

    private static final long ASSET_ID = 5353L;
    private static final long DOCUMENT_ID = 6363L;
    private static final long PROJECT_ID = 4L;

    private static final String SUMMARY_JSON =
            "{\"schema\":\"vision.prototype-summary/v1\",\"sections\":["
                    + "{\"key\":\"page\",\"title\":\"Page\",\"lines\":[\"Tab management\"]},"
                    + "{\"key\":\"navigation\",\"title\":\"Navigation\",\"lines\":[\"Settings / Tabs\"]},"
                    + "{\"key\":\"fields\",\"title\":\"Fields\",\"lines\":[\"Name (required)\"]},"
                    + "{\"key\":\"actions\",\"title\":\"Actions\",\"lines\":[\"Create tab\"]},"
                    + "{\"key\":\"validation\",\"title\":\"Validation\",\"lines\":[\"Name is required\"]},"
                    + "{\"key\":\"annotations\",\"title\":\"Requirement notes\","
                    + "\"lines\":[\"REQ-I01: tab name is unique\"]}]}";

    private void stubAsset() throws Exception {
        when(coreGateway.imageAssetViewUrl(ASSET_ID)).thenReturn("http://storage/asset-presigned");
        when(bytesFetcher.fetch(anyString(), anyInt())).thenReturn(png(8, 8));
    }

    @Test
    void prototypeSummaryCarriesItsValidatedStructure() throws Exception {
        stubAsset();
        when(llmFallbackChain.chatHandle(any(ChatCompletionRequest.class), eq(PROJECT_ID), any()))
                .thenReturn(new LlmChatHandle(
                        new LlmChatResult(SUMMARY_JSON, "fake-provider", "vision-x", 10, 20, 30L), null));

        ImageTranscribeOutcome outcome = transcriber.transcribeAsset(ASSET_ID, PROJECT_ID, "tok-s");

        assertTrue(outcome.success(), "structured summary must book: " + outcome.errorMsg());
        assertNotNull(outcome.summaryJson(), "the validated structure must travel with the receipt");
        assertTrue(outcome.summaryJson().contains(VisionOutputSchema.schemaId(
                        VisionOutputSchema.Feature.PROTOTYPE_SUMMARY)),
                "the stored structure must name its contract: " + outcome.summaryJson());
        assertTrue(outcome.markdown().contains("Tab management"),
                "rendered text must carry the section lines: " + outcome.markdown());
        assertTrue(outcome.markdown().contains("REQ-I01: tab name is unique"),
                "annotation lines must survive rendering verbatim: " + outcome.markdown());
    }

    @Test
    void freeTextSummaryDegradesToTextWithoutInventedStructure() throws Exception {
        stubAsset();
        String freeform = "## Page\nTab management";
        when(llmFallbackChain.chatHandle(any(ChatCompletionRequest.class), eq(PROJECT_ID), any()))
                .thenReturn(new LlmChatHandle(
                        new LlmChatResult(freeform, "fake-provider", "vision-x", 10, 20, 30L), null));

        ImageTranscribeOutcome outcome = transcriber.transcribeAsset(ASSET_ID, PROJECT_ID, "tok-t");

        assertTrue(outcome.success(), "free text still books as a summary: " + outcome.errorMsg());
        assertNull(outcome.summaryJson(), "no structure may be invented for a free-text answer");
        assertEquals(freeform, outcome.markdown(), "the free text must pass through untouched");
    }

    @Test
    void verbatimTranscriptCarriesItsValidatedStructure() throws Exception {
        when(coreGateway.getDocument(DOCUMENT_ID)).thenReturn(java.util.Map.of("fileType", "png"));
        when(coreGateway.imageOriginalViewUrl(DOCUMENT_ID)).thenReturn("http://storage/doc-presigned");
        when(bytesFetcher.fetch(anyString(), anyInt())).thenReturn(png(8, 8));
        String json = "{\"schema\":\"vision.verbatim-transcript/v1\",\"sections\":["
                + "{\"key\":\"body\",\"title\":\"Body\",\"lines\":[\"| a | b |\",\"| - | - |\"]}]}";
        when(llmFallbackChain.chatHandle(any(ChatCompletionRequest.class), eq(PROJECT_ID), any()))
                .thenReturn(new LlmChatHandle(
                        new LlmChatResult(json, "fake-provider", "vision-x", 10, 20, 30L), null));

        ImageTranscribeOutcome outcome = transcriber.transcribe(DOCUMENT_ID, PROJECT_ID, "tok-v");

        assertTrue(outcome.success(), "structured transcript must book: " + outcome.errorMsg());
        assertNotNull(outcome.summaryJson(), "the validated transcript structure must travel");
        assertEquals("| a | b |\n| - | - |", outcome.markdown(),
                "the transcript text keeps its own line structure");
        assertFalse(outcome.markdown().startsWith("##"), "a transcript gains no section headings");
    }
}
