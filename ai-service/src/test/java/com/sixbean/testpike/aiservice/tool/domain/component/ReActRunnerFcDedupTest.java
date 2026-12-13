package com.sixbean.testpike.aiservice.tool.domain.component;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.ToolInvokeResultRemote;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatMessage;
import com.sixbean.testpike.aiservice.llm.domain.LlmToolCall;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;
import static com.sixbean.testpike.aiservice.tool.domain.component.ReActTestHarness.PROJECT_ID;
import static com.sixbean.testpike.aiservice.tool.domain.component.ReActTestHarness.ACTOR_ID;
import static com.sixbean.testpike.aiservice.tool.domain.component.ReActTestHarness.TASK_ID;
import static com.sixbean.testpike.aiservice.tool.domain.component.ReActTestHarness.MAPPER;
import static com.sixbean.testpike.aiservice.tool.domain.component.ReActTestHarness.baseRequest;
import static com.sixbean.testpike.aiservice.tool.domain.component.ReActTestHarness.finalAnswer;
import static com.sixbean.testpike.aiservice.tool.domain.component.ReActTestHarness.item;
import static com.sixbean.testpike.aiservice.tool.domain.component.ReActTestHarness.withTools;

/**
 * Same-call replay wiring (dialog loop guard set ①): a tool call that already
 * served a successful result in this run is answered from the guard — the
 * second identical ask costs zero dispatches and the tool message carries the
 * first payload plus the dedup note. Failures stay on the stall-reflection
 * route, and same-call replay is armed unconditionally (the retired switch
 * row can no longer take the guard down).
 * <p>L2 isolation identical to the stall-reflection suite: provider chain and
 * core gateway stubbed through the approved harness; assembly, dispatcher,
 * round policy and both guards stay real objects.
 */
class ReActRunnerFcDedupTest {

    private final ReActTestHarness fx = new ReActTestHarness();
    private static final String TOOL = "query_metric";
    private static final String ARGS_A = "{\"q\":\"daily\"}";
    private static final String ARGS_A_SPACED = "{ \"q\": \"daily\" }";
    private static final String ARGS_B = "{\"q\":\"weekly\"}";
    private static final String PAYLOAD = "{\"rows\":1}";

    private final AtomicInteger dispatchCount = new AtomicInteger();

    /** Runner with the replay guard armed unconditionally (fan-out off). */
    private ReActRunner runner() {
        return new ReActRunner(fx.chain,
                new LlmFunctionCalling(fx.gateway, MAPPER),
                new ToolDispatcher(fx.gateway, MAPPER),
                new FcRoundPolicy(fx.gateway),
                new AggregateQueryTool(fx.gateway, MAPPER),
                com.sixbean.testpike.aiservice.llm.domain.component.LoopContextFitting.NONE,
                null, null, null, null);
    }

    /** One read-only tool in the plan; every invoke succeeds with PAYLOAD. */
    private void stubAlwaysSucceeding() {
        dispatchCount.set(0);
        when(fx.gateway.getProjectFcAssembly(PROJECT_ID, ACTOR_ID))
                .thenReturn(List.of(item(11, TOOL, 1, false)));
        when(fx.gateway.invokeTool(any(), any(), anyLong(), anyString(), isNull(), any()))
                .thenAnswer(inv -> {
                    dispatchCount.incrementAndGet();
                    return new ToolInvokeResultRemote(11L, TOOL, true, PAYLOAD,
                            null, null, null, 5L);
                });
    }

    /** Config stub: round cap relaxed; a stale retired row reads off. */
    private void stubConfig() {
        when(fx.gateway.getSysConfig(anyString())).thenAnswer(inv -> {
            String key = inv.getArgument(0);
            if (FcRoundPolicy.KEY.equals(key)) {
                return "10";
            }
            if ("ai.tool.fc-dedup.enabled".equals(key)) {
                return "0";
            }
            return null;
        });
    }

    private static LlmToolCall call(String id, String args) {
        return new LlmToolCall(id, TOOL, args);
    }

    private static String toolTranscript(ReActOutcome outcome) {
        StringBuilder sb = new StringBuilder();
        for (ChatMessage m : outcome.messages()) {
            if ("tool".equals(m.role())) {
                sb.append(m.content()).append('\n');
            }
        }
        return sb.toString();
    }

    /** ① the identical second ask replays: one dispatch, note on the pair. */
    @Test
    void secondIdenticalSuccessfulCallIsReplayedNotDispatched() {
        stubAlwaysSucceeding();
        stubConfig(); // a stale off row is never consulted
        fx.scriptChain();
        fx.script.add(withTools(List.of(call("c1", ARGS_A))));
        fx.script.add(withTools(List.of(call("c2", ARGS_A))));
        fx.script.add(finalAnswer("answered from the replayed payload"));

        ReActOutcome outcome = runner().run(baseRequest("daily count"), PROJECT_ID,
                null, ACTOR_ID, TASK_ID, null);

        assertEquals(1, dispatchCount.get(), "identical successful call must not dispatch twice");
        String transcript = toolTranscript(outcome);
        assertTrue(transcript.contains(PAYLOAD), "first payload stays verbatim");
        assertTrue(transcript.contains("dedup:"), "replay note reaches the model");
    }

    /** ① whitespace spelling of the same arguments shares one replay key. */
    @Test
    void whitespaceVariantSharesOneReplayKey() {
        stubAlwaysSucceeding();
        stubConfig();
        fx.scriptChain();
        fx.script.add(withTools(List.of(call("c1", ARGS_A))));
        fx.script.add(withTools(List.of(call("c2", ARGS_A_SPACED))));
        fx.script.add(finalAnswer("done"));

        runner().run(baseRequest("daily count"), PROJECT_ID, null, ACTOR_ID, TASK_ID, null);

        assertEquals(1, dispatchCount.get(), "canonicalized shape must hit the replay");
    }

    /** boundary: a genuinely different argument shape still dispatches. */
    @Test
    void differentArgumentsStayOpen() {
        stubAlwaysSucceeding();
        stubConfig();
        fx.scriptChain();
        fx.script.add(withTools(List.of(call("c1", ARGS_A))));
        fx.script.add(withTools(List.of(call("c2", ARGS_B))));
        fx.script.add(finalAnswer("done"));

        runner().run(baseRequest("daily count"), PROJECT_ID, null, ACTOR_ID, TASK_ID, null);

        assertEquals(2, dispatchCount.get());
    }

    /** Retirement duty: a stale off row on the retired key keeps replay armed. */
    @Test
    void retiredSwitchRowKeepsReplayArmed() {
        stubAlwaysSucceeding();
        stubConfig();
        fx.scriptChain();
        fx.script.add(withTools(List.of(call("c1", ARGS_A))));
        fx.script.add(withTools(List.of(call("c2", ARGS_A))));
        fx.script.add(finalAnswer("done"));

        ReActOutcome outcome = runner().run(baseRequest("daily count"), PROJECT_ID,
                null, ACTOR_ID, TASK_ID, null);

        assertEquals(1, dispatchCount.get(), "guard stays armed with no switch row in reach");
        assertTrue(toolTranscript(outcome).contains("dedup:"), "replay note reaches the model");
    }

    /** boundary: failures are NOT replayed — the stall frame route stays theirs. */
    @Test
    void failuresStayOnTheStallRoute() {
        dispatchCount.set(0);
        when(fx.gateway.getProjectFcAssembly(PROJECT_ID, ACTOR_ID))
                .thenReturn(List.of(item(11, TOOL, 1, false)));
        when(fx.gateway.invokeTool(any(), any(), anyLong(), anyString(), isNull(), any()))
                .thenAnswer(inv -> {
                    dispatchCount.incrementAndGet();
                    return new ToolInvokeResultRemote(11L, TOOL, false, null,
                            "network", null, "connection refused on port 8083", 5L);
                });
        stubConfig();
        fx.scriptChain();
        fx.script.add(withTools(List.of(call("c1", ARGS_A))));
        fx.script.add(withTools(List.of(call("c2", ARGS_A))));
        fx.script.add(finalAnswer("residual answer"));

        ReActOutcome outcome = runner().run(baseRequest("daily count"), PROJECT_ID,
                null, ACTOR_ID, TASK_ID, null);

        assertEquals(2, dispatchCount.get(), "repeated failures keep dispatching until the stall bar");
        assertFalse(toolTranscript(outcome).contains("dedup:"),
                "a failed payload must never be laundered through replay");
    }
}
