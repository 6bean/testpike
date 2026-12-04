package com.sixbean.testpike.aiservice.goldenreplay.domain.service.impl;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.goldenreplay.api.dto.GoldenPipelineReplayRequest;
import com.sixbean.testpike.aiservice.judge.infrastructure.remote.JudgeSampleBrief;
import com.sixbean.testpike.aiservice.llm.domain.LlmChatResult;
import com.sixbean.testpike.aiservice.llm.domain.component.EmbeddingFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmEndpointConfig;
import com.sixbean.testpike.common.exception.ValidationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Pipeline-axis golden replay contract: the golden pack's material is pushed
 * through the live extraction shape (released template behind the production
 * kernel head on the project's effective route), the annotation titles and
 * the produced items land on the shared pipeline-verdict face, and the row is
 * pinned with the replay-input fingerprint so the change-watch watermark
 * converges. Every refusal (no released row, no golden pack, no annotations)
 * happens before any model call; unparsable model output is measured as zero
 * produced items instead of being hidden.
 */
class GoldenPipelineReplayTest {

    private static final String MAPPING_JSON =
            "{\"doc-extract\":{\"setName\":\"golden-doc-extract\",\"version\":2}}";
    private static final String FINGERPRINT = "ab12cd34ef56ab12cd34ef56ab12cd34ef56ab12cd34ef56ab12cd34ef56abcd";
    private static final String LAST_DIGEST = "99887766554433221100ffeeddccbbaa99887766554433221100ffeeddccbbaa99";

    private GoldenReplayTestAssembly assembly;

    @BeforeEach
    void setUp() {
        assembly = new GoldenReplayTestAssembly();
        when(assembly.coreGateway().getSysConfig("ai.behavior.golden-pack.mapping")).thenReturn(MAPPING_JSON);
        when(assembly.coreGateway().promptTemplateLatestByStatus("doc-extract-prompt", "doc-extract", 2))
                .thenReturn(new CoreGateway.PromptTemplateBrief(77L, "doc-extract-prompt",
                        "doc-extract", 4, "extract requirement titles as JSON", 2));
        when(assembly.coreGateway().goldenPipelineWatch(anyLong(), anyString(), anyString()))
                .thenReturn(new CoreGateway.GoldenPipelineWatchBrief(FINGERPRINT, LAST_DIGEST, true));
        when(assembly.router().route(anyLong())).thenReturn(new LlmEndpointConfig(
                "openai", "glm-4.6", "k", "http://localhost:4000/v1", "unit", null, 5L, null));
    }

    private void samples(List<JudgeSampleBrief> rows) {
        when(assembly.judgeCoreGateway().listSamples("golden-doc-extract", 2)).thenReturn(rows);
    }

    private LlmChatResult out(String text) {
        return new LlmChatResult(text, "p", "glm-4.6", 1, 1, 1L);
    }

    @Test
    void landsPipelineVerdictWithAnchoredFlagsAndFingerprint() {
        samples(List.of(
                new JudgeSampleBrief(21L, "chapter one text",
                        "{\"requirements\":[{\"title\":\"Alpha lock\"},{\"title\":\"Beta export\"}]}",
                        List.of(), 0),
                new JudgeSampleBrief(22L, "chapter two text", "Gamma report", List.of(), 0)));
        when(assembly.llmFallbackChain().chat(any(), anyLong(), any(), anyBoolean()))
                .thenReturn(out("{\"requirements\":["
                        + "{\"title\":\"Alpha lock\",\"evidence\":\"verbatim excerpt\"},"
                        + "{\"title\":\"Delta ghost\"}]}"))
                .thenReturn(out("not json at all"));

        assembly.service().replayPipeline(new GoldenPipelineReplayRequest("doc-extract", "doc-extract-prompt", 1L));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
        verify(assembly.coreGateway()).postGoldenPipelineVerdict(captor.capture());
        Map<String, Object> body = captor.getValue();
        assertEquals("pipeline", body.get("comparisonKind"));
        assertEquals("doc-extract", body.get("templateDomain"));
        assertEquals("golden-doc-extract", body.get("packName"));
        assertEquals(FINGERPRINT, body.get("snapshotDigest"));
        assertEquals(List.of("Alpha lock", "Beta export", "Gamma report"), body.get("expectedTitles"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) body.get("producedItems");
        assertEquals(2, items.size());
        assertEquals(Boolean.TRUE, items.get(0).get("evidenceAnchored"));
        assertEquals(Boolean.FALSE, items.get(1).get("evidenceAnchored"));
        String control = String.valueOf(body.get("controlRef"));
        String candidate = String.valueOf(body.get("candidateRef"));
        assertTrue(!control.equals(candidate), "pipeline axis needs two different sides");
    }

    @Test
    void shipsSemanticRatesMeasuredOverTheSamePairLists() {
        samples(List.of(new JudgeSampleBrief(21L, "chapter one text",
                "{\"requirements\":[{\"title\":\"Alpha lock\"},{\"title\":\"Beta export\"}]}",
                List.of(), 0)));
        when(assembly.llmFallbackChain().chat(any(), anyLong(), any(), anyBoolean()))
                .thenReturn(out("{\"requirements\":["
                        + "{\"title\":\"Alpha lock\",\"evidence\":\"verbatim excerpt\"},"
                        + "{\"title\":\"Delta ghost\"}]}"));

        Map<String, float[]> table = new java.util.HashMap<>();
        table.put("Alpha lock", new float[]{1f, 0f, 0f});
        table.put("Beta export", new float[]{0f, 1f, 0f});
        table.put("Delta ghost", new float[]{0f, 0f, 1f});
        EmbeddingFallbackChain chain = org.mockito.Mockito.mock(EmbeddingFallbackChain.class);
        when(chain.embed(any(), anyLong())).thenAnswer(inv -> {
            var request = (com.sixbean.testpike.aiservice.llm.api.dto.EmbeddingCompletionRequest)
                    inv.getArgument(0);
            List<float[]> vectors = new java.util.ArrayList<>();
            for (String text : request.input()) {
                vectors.add(table.getOrDefault(text, new float[]{0f, 0f, 1f}));
            }
            return new com.sixbean.testpike.aiservice.llm.domain.LlmEmbeddingResult(
                    vectors, "stub", "test-embed", 0, 0L);
        });
        var properties = new com.sixbean.testpike.aiservice.llm.domain.component.EmbeddingProperties();
        properties.setModel("test-embed");
        var semanticAssembly = new GoldenReplayTestAssembly(
                new com.sixbean.testpike.aiservice.gen.domain.component.SemanticMatcher(chain, properties));
        when(semanticAssembly.coreGateway().getSysConfig("ai.behavior.golden-pack.mapping"))
                .thenReturn(MAPPING_JSON);
        when(semanticAssembly.coreGateway().promptTemplateLatestByStatus("doc-extract-prompt", "doc-extract", 2))
                .thenReturn(new CoreGateway.PromptTemplateBrief(77L, "doc-extract-prompt",
                        "doc-extract", 4, "extract requirement titles as JSON", 2));
        when(semanticAssembly.coreGateway().goldenPipelineWatch(anyLong(), anyString(), anyString()))
                .thenReturn(new CoreGateway.GoldenPipelineWatchBrief(FINGERPRINT, LAST_DIGEST, true));
        when(semanticAssembly.router().route(anyLong())).thenReturn(new LlmEndpointConfig(
                "openai", "glm-4.6", "k", "http://localhost:4000/v1", "unit", null, 5L, null));
        when(semanticAssembly.judgeCoreGateway().listSamples("golden-doc-extract", 2))
                .thenReturn(List.of(new JudgeSampleBrief(21L, "chapter one text",
                        "{\"requirements\":[{\"title\":\"Alpha lock\"},{\"title\":\"Beta export\"}]}",
                        List.of(), 0)));
        when(semanticAssembly.llmFallbackChain().chat(any(), anyLong(), any(), anyBoolean()))
                .thenReturn(out("{\"requirements\":["
                        + "{\"title\":\"Alpha lock\",\"evidence\":\"verbatim excerpt\"},"
                        + "{\"title\":\"Delta ghost\"}]}"));

        semanticAssembly.service().replayPipeline(
                new GoldenPipelineReplayRequest("doc-extract", "doc-extract-prompt", 1L));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
        verify(semanticAssembly.coreGateway()).postGoldenPipelineVerdict(captor.capture());
        @SuppressWarnings("unchecked")
        Map<String, Object> rates = (Map<String, Object>) captor.getValue().get("semanticRates");
        assertTrue(rates != null, "an available embedding route must ship the semantic triple");
        assertEquals(new java.math.BigDecimal("50.00"), rates.get("recallPercent"));
        assertEquals(new java.math.BigDecimal("50.00"), rates.get("precisionPercent"));
        assertEquals(new java.math.BigDecimal("50.00"), rates.get("hallucinationPercent"));
        assertTrue(String.valueOf(captor.getValue().get("note")).contains("semantic=on"));
    }

    @Test
    void unconfiguredEmbeddingRouteFallsBackAndSaysSo() {
        samples(List.of(new JudgeSampleBrief(21L, "chapter one text",
                "{\"requirements\":[{\"title\":\"Alpha lock\"}]}", List.of(), 0)));
        when(assembly.llmFallbackChain().chat(any(), anyLong(), any(), anyBoolean()))
                .thenReturn(out("{\"requirements\":[{\"title\":\"Alpha lock\",\"evidence\":\"x\"}]}"));

        assembly.service().replayPipeline(
                new GoldenPipelineReplayRequest("doc-extract", "doc-extract-prompt", 1L));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
        verify(assembly.coreGateway()).postGoldenPipelineVerdict(captor.capture());
        assertTrue(captor.getValue().get("semanticRates") == null,
                "no semantic number may be fabricated when the embedding route is unavailable");
        assertTrue(String.valueOf(captor.getValue().get("note")).contains("semantic=unavailable"),
                "the fallback must be named on the verdict note");
    }

    @Test
    void refusesWithoutReleasedTemplateBeforeAnyModelCall() {
        samples(List.of(new JudgeSampleBrief(21L, "text", "Alpha lock", List.of(), 0)));
        when(assembly.coreGateway().promptTemplateLatestByStatus("doc-extract-prompt", "doc-extract", 2))
                .thenReturn(null);

        assertThrows(ValidationException.class,
                () -> assembly.service().replayPipeline(new GoldenPipelineReplayRequest("doc-extract", "doc-extract-prompt", 1L)));
        verify(assembly.llmFallbackChain(), never()).chat(any(), anyLong(), any(), anyBoolean());
        verify(assembly.coreGateway(), never()).postGoldenPipelineVerdict(any());
    }

    @Test
    void refusesWhenNoAnnotationTitleSurvivesBeforeAnyModelCall() {
        samples(List.of(new JudgeSampleBrief(21L, "text", "   ", List.of(), 0)));

        assertThrows(ValidationException.class,
                () -> assembly.service().replayPipeline(new GoldenPipelineReplayRequest("doc-extract", "doc-extract-prompt", 1L)));
        verify(assembly.llmFallbackChain(), never()).chat(any(), anyLong(), any(), anyBoolean());
    }

    @Test
    void neverReplayedWatchStillPinsCandidateAgainstSentinelControl() {
        samples(List.of(new JudgeSampleBrief(21L, "text", "Alpha lock", List.of(), 0)));
        when(assembly.coreGateway().goldenPipelineWatch(anyLong(), anyString(), anyString()))
                .thenReturn(new CoreGateway.GoldenPipelineWatchBrief(FINGERPRINT, null, true));
        when(assembly.llmFallbackChain().chat(any(), anyLong(), any(), anyBoolean()))
                .thenReturn(out("{\"requirements\":[{\"title\":\"Alpha lock\",\"evidence\":\"e\"}]}"));

        assembly.service().replayPipeline(new GoldenPipelineReplayRequest("doc-extract", "doc-extract-prompt", 1L));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
        verify(assembly.coreGateway()).postGoldenPipelineVerdict(captor.capture());
        assertTrue(String.valueOf(captor.getValue().get("note")).contains("never-replayed"));
    }
}
