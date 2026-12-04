package com.sixbean.testpike.aiservice.tool.domain.component;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.ToolFcAssemblyRemoteItem;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatCompletionRequest;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatToolDef;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatToolFunction;
import com.sixbean.testpike.aiservice.llm.domain.LlmChatResult;
import com.sixbean.testpike.aiservice.llm.domain.LlmToolCall;
import com.sixbean.testpike.aiservice.llm.domain.component.LoopContextFitting;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * ReAct wiring of the process trace search built-in: it rides every plan that
 * actually runs (mounted after the empty-plan gate, so plain completion stays
 * byte-identical), a tool_call named {@code trace.search} routes straight to
 * the built-in executor with the run-context scope instead of the
 * registered-tool dispatcher, and the capability name stays an honest
 * suggestion target.
 */
class ReActRunnerTraceSearchWiringTest {

    private static final long PROJECT_ID = 3L;
    private static final Long TASK_ID = 42L;
    private static final Long ACTOR_ID = 7L;
    private static final String ARGS = "{\"keyword\":\"timeout\"}";

    private final ReActTestHarness harness = new ReActTestHarness();
    private final TraceSearchTool traceTool = mock(TraceSearchTool.class);

    @Test
    void traceSearchRidesRunningPlanAndRoutesToBuiltinNotDispatcher() throws Exception {
        harness.mountTraceSearchPlan(PROJECT_ID, ACTOR_ID, traceTool);
        when(traceTool.execute(eq(ARGS), eq(PROJECT_ID), eq(ACTOR_ID), eq(TASK_ID)))
                .thenReturn(ToolCallOutcome.ok(TraceSearchTool.NAME, "TRACE-HITS-MOCK"));
        harness.scriptChain();
        harness.script.add(new LlmChatResult("", "mock", "mock-model", 10, 20, 1L,
                List.of(new LlmToolCall("c1", TraceSearchTool.NAME, ARGS))));
        harness.script.add(new LlmChatResult("answer", "mock", "mock-model", 10, 20, 1L, null));

        ReActOutcome outcome = harness.runnerWithTraceSearch(traceTool).run(
                ReActTestHarness.baseRequest("what happened in the last run"), PROJECT_ID, null,
                ACTOR_ID, TASK_ID, null);

        ArgumentCaptor<ChatCompletionRequest> request =
                ArgumentCaptor.forClass(ChatCompletionRequest.class);
        verify(harness.chain, times(2)).chatHandle(request.capture(), anyLong(), any());
        assertTrue(request.getAllValues().get(1).tools().stream()
                        .anyMatch(t -> FcWireNames.assign(List.of(TraceSearchTool.NAME))
                                .get(TraceSearchTool.NAME).equals(t.function().name())),
                "trace.search must ride the plan of a running FC loop (wire alias on the wire)");
        assertTrue(outcome.messages().stream()
                        .anyMatch(m -> "tool".equals(m.role())
                                && "TRACE-HITS-MOCK".equals(m.content())),
                "built-in executor result backfills the tool message verbatim");
        verify(traceTool).execute(ARGS, PROJECT_ID, ACTOR_ID, TASK_ID);
        assertEquals(1, outcome.dispatched());
        assertEquals("answer", outcome.result().content());
    }

    @Test
    void emptyPlanPlainCompletionMountsNothingEvenWithBeanPresent() {
        when(harness.gateway.getProjectFcAssembly(PROJECT_ID, ACTOR_ID)).thenReturn(List.of());
        harness.scriptChain();
        harness.script.add(new LlmChatResult("plain", "mock", "mock-model", 10, 20, 1L, null));

        ReActOutcome outcome = harness.runnerWithTraceSearch(traceTool).run(
                ReActTestHarness.baseRequest("hello"), PROJECT_ID, null, ACTOR_ID, TASK_ID, null);

        ArgumentCaptor<ChatCompletionRequest> request =
                ArgumentCaptor.forClass(ChatCompletionRequest.class);
        verify(harness.chain).chatHandle(request.capture(), anyLong(), any());
        assertNull(request.getValue().tools(),
                "legacy empty-plan semantics must not grow a tools segment");
        verify(traceTool, never()).toolDef();
        assertEquals(0, outcome.rounds());
    }

    @Test
    void capabilityNameIsAnHonestSuggestionTargetWhenAToolPlanRuns() {
        when(harness.gateway.getProjectFcAssembly(PROJECT_ID, ACTOR_ID)).thenReturn(List.of(
                ReActTestHarness.item(1L, "registered tool", 2, false)));
        assertTrue(harness.runnerWithTraceSearch(traceTool).allowedCapabilities(PROJECT_ID, ACTOR_ID)
                        .contains(TraceSearchTool.NAME),
                "the mounted built-in must be suggestible, otherwise the chip would be dropped");
    }
}
