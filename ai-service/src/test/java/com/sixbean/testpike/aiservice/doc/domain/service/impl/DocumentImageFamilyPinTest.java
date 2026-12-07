package com.sixbean.testpike.aiservice.doc.domain.service.impl;

import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import com.sixbean.testpike.aiservice.doc.api.dto.ImageTranscribeOutcome;
import com.sixbean.testpike.aiservice.doc.domain.component.VisionOutputSchema;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatCompletionRequest;
import com.sixbean.testpike.aiservice.llm.domain.LlmChatResult;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmChatHandle;
import com.sixbean.testpike.aiservice.vision.api.dto.VisionRunOpenRequest;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionPromptFamilyReader;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Family wiring proof for the two document picture faces (verbatim transcript
 * and embedded prototype summary): each reads its own published vision family
 * and the run ledger pins the version it sent, so an operator rewrite or a
 * rollback stays answerable per ledger row. The seed rows carry the built-in
 * contracts verbatim, so an upgraded install sends exactly what it sent before,
 * and a seam without the reader keeps the built-in contract with no version
 * named.
 */
class DocumentImageFamilyPinTest extends ImageTranscriberTestHarness {

    private static final long DOCUMENT_ID = 8181L;
    private static final long ASSET_ID = 8282L;
    private static final long PROJECT_ID = 6L;

    private static final Path SEED_MIGRATION = Path.of("..", "db", "migration",
            "V827__vision_prompt_family_document_faces.sql");

    @Test
    void verbatimFaceReadsItsPublishedFamilyAndPinsTheVersion() throws Exception {
        stubDocument();
        when(coreGateway.promptTemplateLatestByStatus("verbatim-transcript-directives", "vision", 2))
                .thenReturn(familyRow("verbatim-transcript-directives", 5,
                        "family wording for verbatim documents"));
        String json = "{\"schema\":\"vision.verbatim-transcript/v1\",\"sections\":["
                + "{\"key\":\"body\",\"title\":\"Body\",\"lines\":[\"line one\"]}]}";
        stubAnswer(json);

        ImageTranscribeOutcome outcome = transcriber.transcribe(DOCUMENT_ID, PROJECT_ID, "tok-1");

        assertTrue(outcome.success(), "vision leg should book: " + outcome.errorMsg());
        assertTrue(systemPrompt().contains("family wording for verbatim documents"),
                "the published family wording must be the head sent: " + systemPrompt());
        assertEquals("5", openedRun().promptVersion(),
                "the ledger row must pin the family version the face sent");
        assertTrue(openedRun().feature().equals(VisionOutputSchema.Feature.VERBATIM_TRANSCRIPT.token()));
    }

    @Test
    void prototypeSummaryFaceReadsItsPublishedFamilyAndPinsTheVersion() throws Exception {
        stubAsset();
        when(coreGateway.promptTemplateLatestByStatus("prototype-summary-directives", "vision", 2))
                .thenReturn(familyRow("prototype-summary-directives", 4,
                        "family wording for prototype mockups"));
        stubAnswer("## Page\nTab management");

        ImageTranscribeOutcome outcome = transcriber.transcribeAsset(ASSET_ID, PROJECT_ID, "tok-2");

        assertTrue(outcome.success(), "summary leg should book: " + outcome.errorMsg());
        assertTrue(systemPrompt().contains("family wording for prototype mockups"),
                "the published family wording must be the head sent: " + systemPrompt());
        assertEquals("4", openedRun().promptVersion(),
                "the ledger row must pin the family version the face sent");
    }

    @Test
    void seamWithoutReaderKeepsTheBuiltinContractAndNamesNoVersion() {
        DocumentImageTranscriberImpl seam = new DocumentImageTranscriberImpl(coreGateway, bytesFetcher,
                llmFallbackChain, aiCallLogWriter, ocrFallbackReader, store, visionRunRecorder,
                visionMaterialArchive, llmRouter);

        VisionPromptFamilyReader.ResolvedFamily transcript = seam.resolveTranscribeFamily();
        VisionPromptFamilyReader.ResolvedFamily summary = seam.resolveSummaryFamily();

        assertTrue(transcript.head().contains(DocumentImageTranscriberImpl.TRANSCRIBE_RULES.strip()));
        assertNull(transcript.promptVersion(),
                "a built-in head must not name a family version it did not use");
        assertTrue(summary.head().contains(DocumentImageTranscriberImpl.PROTOTYPE_SUMMARY_RULES.strip()));
        assertNull(summary.promptVersion());
        assertFalse(summary.fromPublishedFamily());
    }

    @Test
    void seedRowsCarryBothBuiltinContractsVerbatim() throws IOException {
        String sql = Files.readString(SEED_MIGRATION);
        List<String> bodies = dollarQuotedBodies(sql);

        assertEquals(2, bodies.size(), "one published row per document picture face");
        assertEquals(DocumentImageTranscriberImpl.TRANSCRIBE_RULES, bodies.get(0),
                "the verbatim family must carry the built-in contract verbatim");
        assertEquals(DocumentImageTranscriberImpl.PROTOTYPE_SUMMARY_RULES, bodies.get(1),
                "the prototype family must carry the built-in contract verbatim");
        assertTrue(sql.contains("'verbatim-transcript-directives', 'vision', 1"), sql);
        assertTrue(sql.contains("'prototype-summary-directives', 'vision', 1"), sql);
        assertEquals("verbatim-transcript-directives",
                VisionPromptFamilyReader.familyName(VisionOutputSchema.Feature.VERBATIM_TRANSCRIPT));
        assertEquals("prototype-summary-directives",
                VisionPromptFamilyReader.familyName(VisionOutputSchema.Feature.PROTOTYPE_SUMMARY));
    }

    private void stubDocument() throws Exception {
        when(coreGateway.getDocument(DOCUMENT_ID)).thenReturn(Map.of("fileType", "png"));
        when(coreGateway.imageOriginalViewUrl(DOCUMENT_ID)).thenReturn("http://storage/doc");
        when(bytesFetcher.fetch(anyString(), anyInt())).thenReturn(png(8, 8));
        config.put("ai.doc.image.transcribe-max-chars", "20000");
        config.put("ai.ocr.fallback-line-min", "3");
    }

    private void stubAsset() throws Exception {
        when(coreGateway.imageAssetViewUrl(ASSET_ID)).thenReturn("http://storage/asset");
        when(bytesFetcher.fetch(anyString(), anyInt())).thenReturn(png(8, 8));
    }

    private void stubAnswer(String content) {
        when(llmFallbackChain.chatHandle(any(ChatCompletionRequest.class), eq(PROJECT_ID), any()))
                .thenReturn(new LlmChatHandle(
                        new LlmChatResult(content, "fake-provider", "vision-x", 10, 20, 30L), null));
    }

    private String systemPrompt() {
        ArgumentCaptor<ChatCompletionRequest> request =
                ArgumentCaptor.forClass(ChatCompletionRequest.class);
        verify(llmFallbackChain).chatHandle(request.capture(), eq(PROJECT_ID), any());
        return String.valueOf(request.getValue());
    }

    private VisionRunOpenRequest openedRun() {
        ArgumentCaptor<VisionRunOpenRequest> opened =
                ArgumentCaptor.forClass(VisionRunOpenRequest.class);
        verify(visionRunService).open(opened.capture());
        return opened.getValue();
    }

    private static CoreGateway.PromptTemplateBrief familyRow(String name, int version, String content) {
        return new CoreGateway.PromptTemplateBrief(1L, name, "vision", version, content, 2);
    }

    private static List<String> dollarQuotedBodies(String sql) {
        List<String> bodies = new ArrayList<>();
        Matcher matcher = Pattern.compile("\\$\\$(.*?)\\$\\$", Pattern.DOTALL).matcher(sql);
        while (matcher.find()) {
            bodies.add(matcher.group(1));
        }
        return bodies;
    }
}
