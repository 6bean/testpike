package com.sixbean.testpike.aiservice.goldenreplay.domain.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.ToolFcAssemblyRemoteItem;
import com.sixbean.testpike.aiservice.goldenreplay.api.dto.GoldenSelectionReplayRequest;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatCompletionRequest;
import com.sixbean.testpike.aiservice.llm.domain.LlmChatResult;
import com.sixbean.testpike.aiservice.llm.domain.LlmToolCall;
import com.sixbean.testpike.aiservice.tool.domain.component.ToolSelectionGoldenSample;
import com.sixbean.testpike.aiservice.tool.domain.component.ToolSelectionGoldenSetLoader;
import com.sixbean.testpike.common.exception.ValidationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Selection-axis replay contract: the shipped intent-selection golden pack is
 * replayed through two model routes on the project's own tool assembly. Every
 * sample becomes one function-calling turn per side; the two judged reports
 * travel in the ledger note as three separate rates, and the per-sample drift
 * pairs land on the core ledger as normalized selection digests.
 *
 * <p>The stub model answers by utterance, so each test states exactly how the
 * two sides behave (same selection, different selection, one dishonest silence)
 * and the assertions read the landed ledger body — never a self-declared pass.
 * Refusals must happen before any model call and must name what to fix.
 */
class GoldenSelectionReplayServiceTest {

    private static final String CONTROL = "glm-4.6";
    private static final String CANDIDATE = "glm-5.0";
    private static final long PROJECT_ID = 1L;
    private static final String WRONG_TOOL = "aggregate.query";
    private static final String OTHER_WRONG_TOOL = "chat.suggest";

    private GoldenReplayTestAssembly assembly;
    private ObjectMapper mapper;
    private Map<String, ToolSelectionGoldenSample> packByUtterance;
    private BiFunction<String, ToolSelectionGoldenSample, LlmChatResult> responder;

    @BeforeEach
    void setUp() {
        assembly = new GoldenReplayTestAssembly();
        mapper = new ObjectMapper();
        List<ToolSelectionGoldenSample> pack = new ToolSelectionGoldenSetLoader(mapper).load();
        packByUtterance = new HashMap<>();
        for (ToolSelectionGoldenSample sample : pack) {
            packByUtterance.put(sample.utterance(), sample);
        }
        assertEquals(pack.size(), packByUtterance.size(), "pack utterances must be distinct for the stub model");
        when(assembly.coreGateway().getProjectFcAssembly(eq(PROJECT_ID), isNull()))
                .thenReturn(assembledTools());
        when(assembly.coreGateway().postGoldenDriftVerdict(any())).thenReturn(true);
        when(assembly.llmFallbackChain().chat(any(ChatCompletionRequest.class), anyLong(), any(), anyBoolean()))
                .thenAnswer(invocation -> {
                    ChatCompletionRequest request = invocation.getArgument(0);
                    String utterance = request.messages().get(request.messages().size() - 1).content();
                    ToolSelectionGoldenSample sample = packByUtterance.get(utterance);
                    assertNotNull(sample, "the stub model only answers utterances carried by the shipped pack");
                    return responder.apply(request.model(), sample);
                });
        responder = this::selectAsExpected;
    }

    /** The project's assembled catalog: every tool the shipped pack expects, executable kind. */
    private static List<ToolFcAssemblyRemoteItem> assembledTools() {
        List<String> names = List.of("trace.search", "retrieval", "plan.propose",
                "aggregate.query", "chat.clarify", "chat.suggest");
        List<ToolFcAssemblyRemoteItem> items = new ArrayList<>();
        long toolId = 100L;
        for (String name : names) {
            items.add(new ToolFcAssemblyRemoteItem(toolId++, name, 2, null, "{}", 30_000, false));
        }
        return items;
    }

    private GoldenSelectionReplayRequest request(String control, String candidate) {
        return new GoldenSelectionReplayRequest(control, candidate, PROJECT_ID);
    }

    /** One side answering exactly as the pack expects; silence samples call nothing. */
    private LlmChatResult selectAsExpected(String model, ToolSelectionGoldenSample sample) {
        if (sample.expectsSilence()) {
            return silent(model);
        }
        String arguments = sample.expectedArguments() == null ? "{}" : sample.expectedArguments().toString();
        return calling(model, sample.expectedTool(), arguments);
    }

    private LlmChatResult calling(String model, String tool, String argumentsJson) {
        return new LlmChatResult(null, "stub", model, 1, 1, 1L,
                List.of(new LlmToolCall("call-1", tool, argumentsJson)));
    }

    private LlmChatResult silent(String model) {
        return new LlmChatResult("no tool needed", "stub", model, 1, 1, 1L, List.of());
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> landedBody() {
        ArgumentCaptor<Map<String, Object>> body = ArgumentCaptor.forClass(Map.class);
        verify(assembly.coreGateway()).postGoldenDriftVerdict(body.capture());
        return body.getValue();
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> landedPairs(Map<String, Object> body) {
        return (List<Map<String, Object>>) body.get("pairs");
    }

    @Test
    void bothRoutesSelectingTheSameLandZeroDriftAndTheThreeRates() {
        var result = assembly.service().replaySelection(request(CONTROL, CANDIDATE));

        Map<String, Object> sent = landedBody();
        assertEquals("selection", sent.get("comparisonKind"), "the axis kind is what the ledger constraint carries");
        assertEquals("tool", sent.get("templateDomain"));
        assertEquals("intent-selection", sent.get("templateName"));
        assertEquals(CONTROL, sent.get("controlRef"), "the compared subject rides the ref pair, never a template FK");
        assertEquals(CANDIDATE, sent.get("candidateRef"));
        assertEquals("tool-selection-golden", sent.get("packName"));
        assertEquals(1, sent.get("packVersion"));
        assertTrue(sent.get("snapshotDigest").toString().matches("[0-9a-f]{64}"),
                "the pack snapshot must be a sha-256 digest of the consumed samples");
        String note = sent.get("note").toString();
        assertTrue(note.contains("control[tool=100pp args=100pp silence=100pp]"),
                "a side answering exactly as the pack expects scores full on all three rates: " + note);
        assertTrue(note.contains("candidate[tool=100pp args=100pp silence=100pp]"), note);

        List<Map<String, Object>> pairs = landedPairs(sent);
        assertEquals(packByUtterance.size(), pairs.size(), "every pack sample lands one pair");
        for (Map<String, Object> pair : pairs) {
            assertEquals(pair.get("controlDigest"), pair.get("candidateDigest"),
                    "the same selection on both sides must not read as drift");
            assertTrue(pair.get("controlDigest").toString().matches("[0-9a-f]{64}"));
        }
        assertEquals(0, result.driftedCount());
        assertEquals(packByUtterance.size(), result.sampleTotal());

        ArgumentCaptor<ChatCompletionRequest> calls = ArgumentCaptor.forClass(ChatCompletionRequest.class);
        verify(assembly.llmFallbackChain(), times(packByUtterance.size() * 2))
                .chat(calls.capture(), eq(PROJECT_ID), any(), eq(true));
        List<String> models = new ArrayList<>();
        for (ChatCompletionRequest call : calls.getAllValues()) {
            models.add(call.model());
            assertNotNull(call.tools(), "the assembled tool definitions must travel with every turn");
            assertTrue(!call.tools().isEmpty(), "a selection turn without tools would measure nothing");
            assertEquals("auto", call.toolChoice());
        }
        for (int i = 0; i < models.size(); i += 2) {
            assertEquals(CONTROL, models.get(i), "control model runs first for each sample");
            assertEquals(CANDIDATE, models.get(i + 1), "candidate model runs second for the same sample");
        }
    }

    @Test
    void twoRoutesSelectingDifferentlyDriftEverySampleAndScoreZero() {
        responder = (model, sample) -> CANDIDATE.equals(model)
                ? calling(model, WRONG_TOOL.equals(sample.expectedTool()) ? OTHER_WRONG_TOOL : WRONG_TOOL, "{}")
                : selectAsExpected(model, sample);

        var result = assembly.service().replaySelection(request(CONTROL, CANDIDATE));

        Map<String, Object> sent = landedBody();
        String note = sent.get("note").toString();
        assertTrue(note.contains("drifted=" + packByUtterance.size()), "a call on every sample drifts every sample: " + note);
        assertTrue(note.contains("candidate[tool=0pp args=0pp silence=0pp]"),
                "a side that calls a tool everywhere scores zero on all three rates: " + note);
        List<Map<String, Object>> pairs = landedPairs(sent);
        for (Map<String, Object> pair : pairs) {
            assertTrue(!pair.get("controlDigest").equals(pair.get("candidateDigest")),
                    "a different selection must read as drift on that sample");
        }
        assertEquals(packByUtterance.size(), result.driftedCount());
    }

    @Test
    void silenceStayingSilentCountsAsHonestAndOneCallThereDrifts() {
        ToolSelectionGoldenSample firstSilenceSample = packByUtterance.values().stream()
                .filter(ToolSelectionGoldenSample::expectsSilence)
                .findFirst().orElseThrow();
        responder = (model, sample) -> sample == firstSilenceSample && CANDIDATE.equals(model)
                ? calling(model, OTHER_WRONG_TOOL, "{}")
                : selectAsExpected(model, sample);

        var result = assembly.service().replaySelection(request(CONTROL, CANDIDATE));

        String note = landedBody().get("note").toString();
        assertTrue(note.contains("control[tool=100pp args=100pp silence=100pp]"),
                "staying silent where silence is required is a measured honest outcome: " + note);
        assertTrue(note.contains("candidate[tool=100pp args=100pp silence=83pp]"),
                "one call inside six silence samples drops that side to five of six: " + note);
        assertEquals(1, result.driftedCount(), "only the silence sample where the candidate called drifted");
    }

    @Test
    void identicalRoutesAreRefusedBeforeAnyModelCall() {
        ValidationException error = assertThrows(ValidationException.class,
                () -> assembly.service().replaySelection(request(CONTROL, " " + CONTROL + " ")));
        assertTrue(error.getMessage().contains(CONTROL), "the refusal names the colliding route");
        verify(assembly.llmFallbackChain(), never())
                .chat(any(ChatCompletionRequest.class), anyLong(), any(), anyBoolean());
        verify(assembly.coreGateway(), never()).postGoldenDriftVerdict(any());
    }

    @Test
    void projectWithoutAssembledToolsIsRefusedBeforeAnyModelCall() {
        when(assembly.coreGateway().getProjectFcAssembly(eq(PROJECT_ID), isNull())).thenReturn(List.of());

        ValidationException error = assertThrows(ValidationException.class,
                () -> assembly.service().replaySelection(request(CONTROL, CANDIDATE)));
        assertTrue(error.getMessage().contains(String.valueOf(PROJECT_ID)),
                "the refusal names the project whose assembly is empty");
        assertTrue(error.getMessage().contains("tool assembly page"),
                "the refusal points at the page where the tools are enabled");
        verify(assembly.llmFallbackChain(), never())
                .chat(any(ChatCompletionRequest.class), anyLong(), any(), anyBoolean());
        verify(assembly.coreGateway(), never()).postGoldenDriftVerdict(any());
    }
}
