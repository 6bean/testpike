package com.sixbean.testpike.aiservice.tool.domain.component;

import com.sixbean.testpike.aiservice.llm.api.dto.ChatCompletionRequest;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatToolDef;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatToolFunction;
import com.sixbean.testpike.aiservice.llm.domain.LlmChatResult;
import com.sixbean.testpike.aiservice.llm.domain.LlmToolCall;
import com.sixbean.testpike.aiservice.llm.domain.component.LoopContextFitting;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Wire-level tool names of the running FC loop: the built-ins speak dotted
 * capability names, while strict providers accept only
 * {@code ^[A-Za-z0-9_-]{1,64}$} for {@code tools[].function.name} and reject
 * the whole request otherwise. The outbound payload must therefore carry
 * provider-legal aliases for EVERY mounted tool (catalog and built-in alike),
 * and a call echoing an alias must still reach the built-in it was issued for.
 */
class ReActRunnerWireToolNamesTest {

    private static final long PROJECT_ID = 3L;
    private static final Long TASK_ID = 42L;
    private static final Long ACTOR_ID = 7L;
    private static final String ARGS = "{\"keyword\":\"timeout\"}";
    private static final Pattern PROVIDER_LEGAL = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    private final ReActTestHarness harness = new ReActTestHarness();
    private final TraceSearchTool traceTool = mock(TraceSearchTool.class);

    @Test
    void everyMountedToolNameOnTheWireIsProviderLegal() throws Exception {
        harness.mountTraceSearchPlan(PROJECT_ID, ACTOR_ID, traceTool);
        harness.scriptChain();
        harness.script.add(new LlmChatResult("answer", "mock", "mock-model", 10, 20, 1L, null));

        harness.runnerWithTraceSearch(traceTool).run(ReActTestHarness.baseRequest("what happened"), PROJECT_ID,
                null, ACTOR_ID, TASK_ID, null);

        ArgumentCaptor<ChatCompletionRequest> request =
                ArgumentCaptor.forClass(ChatCompletionRequest.class);
        verify(harness.chain).chatHandle(request.capture(), anyLong(), any());
        List<String> shipped = request.getValue().tools().stream()
                .map(def -> def.function().name()).toList();
        assertTrue(shipped.contains("trace_search"),
                "the dotted built-in rides the wire under its provider-legal alias: " + shipped);
        for (String name : shipped) {
            assertTrue(PROVIDER_LEGAL.matcher(name).matches(),
                    "strict providers reject the whole request for name " + name);
        }
    }

    @Test
    void callEchoingTheWireAliasStillReachesTheBuiltin() throws Exception {
        harness.mountTraceSearchPlan(PROJECT_ID, ACTOR_ID, traceTool);
        when(traceTool.execute(eq(ARGS), eq(PROJECT_ID), eq(ACTOR_ID), eq(TASK_ID)))
                .thenReturn(ToolCallOutcome.ok(TraceSearchTool.NAME, "TRACE-HITS-MOCK"));
        harness.scriptChain();
        harness.script.add(new LlmChatResult("", "mock", "mock-model", 10, 20, 1L,
                List.of(new LlmToolCall("c1", "trace_search", ARGS))));
        harness.script.add(new LlmChatResult("answer", "mock", "mock-model", 10, 20, 1L, null));

        ReActOutcome outcome = harness.runnerWithTraceSearch(traceTool).run(ReActTestHarness.baseRequest(
                "what happened in the last run"), PROJECT_ID, null, ACTOR_ID, TASK_ID, null);

        verify(traceTool).execute(ARGS, PROJECT_ID, ACTOR_ID, TASK_ID);
        assertEquals(1, outcome.dispatched());
        assertEquals("answer", outcome.result().content());
    }
}
