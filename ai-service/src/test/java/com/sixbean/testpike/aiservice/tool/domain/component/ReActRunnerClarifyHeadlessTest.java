package com.sixbean.testpike.aiservice.tool.domain.component;

import com.sixbean.testpike.aiservice.llm.api.dto.ChatCompletionRequest;
import com.sixbean.testpike.aiservice.llm.domain.LlmChatResult;
import com.sixbean.testpike.aiservice.llm.domain.LlmToolCall;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmChatHandle;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Headless clarify channel: batch execution bodies (no viewer sink) must be
 * able to offer the same clarify card the dialog does, and the loop must hand
 * the parked card payload back to its caller. Without that payload the batch
 * side could only see an empty answer and would have to guess, which is
 * exactly the behaviour the card exists to avoid.
 */
class ReActRunnerClarifyHeadlessTest {

    private static final String CLARIFY_BODY = """
            {"question":"要按哪个需求点生成用例？",\
            "options":["按已选需求点生成","按整份需求文档生成"],\
            "missingSlot":"生成范围"}\
            """;

    private static final String CLARIFY_WIRE_NAME =
            FcWireNames.assign(List.of(ClarifyTool.NAME)).get(ClarifyTool.NAME);

    private final ReActStreamHarness fx = new ReActStreamHarness();
    private final LlmFallbackChain chain = fx.chain;

    private void mountOneTool() {
        when(fx.gateway.getProjectFcAssembly(fx.projectId, fx.actorId))
                .thenReturn(List.of(fx.toolItem(11, "kb_http", 1, false)));
    }

    private void scriptAnswers(LlmChatResult... results) {
        Deque<LlmChatResult> script = new ArrayDeque<>(List.of(results));
        when(chain.chatHandle(any(), anyLong(), any())).thenAnswer(invocation -> {
            LlmChatResult next = script.poll();
            if (next == null) {
                throw new AssertionError("answer script exhausted (fixture misconfigured)");
            }
            return new LlmChatHandle(next, fx.endpoint);
        });
    }

    @Test
    void clarifyRidesTheHeadlessPlanWithoutAViewerSink() {
        mountOneTool();
        scriptAnswers(fx.finalAnswer("直接回答"));

        fx.runner().runWithClarify(fx.baseRequest("生成用例"), fx.projectId, null,
                fx.actorId, fx.taskId, null);

        ArgumentCaptor<ChatCompletionRequest> req =
                ArgumentCaptor.forClass(ChatCompletionRequest.class);
        verify(chain).chatHandle(req.capture(), anyLong(), any());
        assertNotNull(req.getValue().tools(), "headless clarify run must carry a tool list");
        assertTrue(req.getValue().tools().stream()
                        .anyMatch(t -> CLARIFY_WIRE_NAME.equals(t.function().name())),
                "clarify must ride the headless plan: " + req.getValue().tools());
    }

    @Test
    void acceptedHeadlessClarifyParksWithTheCardPayload() {
        mountOneTool();
        // Only one answer is scripted: a second provider call after the
        // suspension would fail the fixture, so a burn-a-call regression
        // cannot hide behind a tolerant stub.
        scriptAnswers(fx.withTools(List.of(
                new LlmToolCall("c-clarify", ClarifyTool.NAME, CLARIFY_BODY))));

        ReActOutcome outcome = fx.runner().runWithClarify(fx.baseRequest("生成用例"),
                fx.projectId, null, fx.actorId, fx.taskId, null);

        verify(chain, times(1)).chatHandle(any(), anyLong(), any());
        assertEquals(1, outcome.rounds());
        assertEquals(1, outcome.dispatched());
        assertFalse(outcome.limitReached());
        ClarifyAsk ask = outcome.ask();
        assertNotNull(ask, "a parked run must carry the card payload back to its caller");
        assertEquals(CLARIFY_BODY, ask.argumentsJson());
        assertEquals("要按哪个需求点生成用例？", ClarifyTool.readQuestion(ask.argumentsJson()));
        assertEquals(2, ClarifyTool.readOptions(ask.argumentsJson()).size());
        assertEquals(1, ask.stepSeq(), "the parked step is the round the card ended");
    }

    @Test
    void plainRunStillLeavesThePlanWithoutClarify() {
        mountOneTool();
        scriptAnswers(fx.finalAnswer("直接回答"));

        ReActOutcome outcome = fx.runner().run(fx.baseRequest("生成用例"), fx.projectId,
                null, fx.actorId, fx.taskId, null);

        ArgumentCaptor<ChatCompletionRequest> req =
                ArgumentCaptor.forClass(ChatCompletionRequest.class);
        verify(chain).chatHandle(req.capture(), anyLong(), any());
        assertTrue(req.getValue().tools().stream()
                        .noneMatch(t -> CLARIFY_WIRE_NAME.equals(t.function().name())),
                "tool-free batch runs keep their exact legacy plan: " + req.getValue().tools());
        assertNull(outcome.ask(), "no card was shown, so the run cannot be parked");
    }
}
