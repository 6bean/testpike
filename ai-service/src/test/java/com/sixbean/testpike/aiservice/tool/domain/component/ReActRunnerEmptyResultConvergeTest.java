package com.sixbean.testpike.aiservice.tool.domain.component;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.ToolInvokeResultRemote;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatMessage;
import com.sixbean.testpike.aiservice.llm.domain.LlmToolCall;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.Deque;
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
 * Empty-result convergence wiring (dialog loop guard set ②): consecutive tool
 * results that carry no records close the tool list for the rest of the turn,
 * the reason line names the entries already tried, and any residual call shape
 * is answered instead of dispatched. The bar rides the K8 key
 * {@code ai.tool.empty-result-converge.max} (shipped two, hot read per run);
 * a non-empty success resets the streak, so one dry source never blocks a
 * later hit.
 * <p>L2 isolation identical to the sibling loop suites: provider chain and core
 * gateway stubbed through the approved harness; assembly, dispatcher, round
 * policy and guards stay real objects.
 */
class ReActRunnerEmptyResultConvergeTest {

    private final ReActTestHarness fx = new ReActTestHarness();
    private static final String TOOL = "query_metric";
    private static final String EMPTY_PAYLOAD = "{\"rows\":[]}";
    private static final String HIT_PAYLOAD = "{\"rows\":[{\"id\":1}]}";

    private final AtomicInteger dispatchCount = new AtomicInteger();
    private final Deque<String> payloads = new ArrayDeque<>();

    /** Runner with the convergence guard armed through the K8 policy. */
    private ReActRunner runner() {
        return new ReActRunner(fx.chain,
                new LlmFunctionCalling(fx.gateway, MAPPER),
                new ToolDispatcher(fx.gateway, MAPPER),
                new FcRoundPolicy(fx.gateway),
                new AggregateQueryTool(fx.gateway, MAPPER),
                com.sixbean.testpike.aiservice.llm.domain.component.LoopContextFitting.NONE,
                null, null, null, null, null, null,
                new EmptyResultConvergePolicy(fx.gateway));
    }

    /** One read-only tool in the plan; invokes answer from the payload queue. */
    private void stubPayloads(String... scripted) {
        dispatchCount.set(0);
        payloads.clear();
        payloads.addAll(List.of(scripted));
        when(fx.gateway.getProjectFcAssembly(PROJECT_ID, ACTOR_ID))
                .thenReturn(List.of(item(11, TOOL, 1, false)));
        when(fx.gateway.invokeTool(any(), any(), anyLong(), anyString(), isNull(), any()))
                .thenAnswer(inv -> {
                    dispatchCount.incrementAndGet();
                    String payload = payloads.isEmpty() ? EMPTY_PAYLOAD : payloads.poll();
                    return new ToolInvokeResultRemote(11L, TOOL, true, payload,
                            null, null, null, 5L);
                });
    }

    /** K8 stub: relaxed round cap plus the convergence bar spelling. */
    private void stubConfig(String convergeBar) {
        when(fx.gateway.getSysConfig(anyString())).thenAnswer(inv -> {
            String key = inv.getArgument(0);
            if (FcRoundPolicy.KEY.equals(key)) {
                return "10";
            }
            if (EmptyResultConvergeGuard.KEY_MAX.equals(key)) {
                return convergeBar;
            }
            return null;
        });
    }

    private static LlmToolCall call(String id, String args) {
        return new LlmToolCall(id, TOOL, args);
    }

    private static String systemTranscript(ReActOutcome outcome) {
        StringBuilder sb = new StringBuilder();
        for (ChatMessage m : outcome.messages()) {
            if ("system".equals(m.role())) {
                sb.append(m.content()).append('\n');
            }
        }
        return sb.toString();
    }

    /** ① two empty results converge: reason line names the entry, no resume. */
    @Test
    void twoEmptyResultsConvergeAndNameTheEntryTried() {
        stubPayloads(EMPTY_PAYLOAD, EMPTY_PAYLOAD, EMPTY_PAYLOAD, EMPTY_PAYLOAD);
        stubConfig(null); // absent row = shipped bar of two
        fx.scriptChain();
        fx.script.add(withTools(List.of(call("c1", "{\"q\":\"a\"}"))));
        fx.script.add(withTools(List.of(call("c2", "{\"q\":\"b\"}"))));
        // Residual call shape after convergence: must never reach the tool door.
        fx.script.add(withTools(List.of(call("c3", "{\"q\":\"c\"}"))));

        ReActOutcome outcome = runner().run(baseRequest("where is record 42"),
                PROJECT_ID, null, ACTOR_ID, TASK_ID, null);

        assertEquals(2, dispatchCount.get(),
                "a converged turn must not dispatch the residual call shape");
        String systems = systemTranscript(outcome);
        assertTrue(systems.contains("empty-result convergence"),
                "the reason line must reach the model");
        assertTrue(systems.contains(TOOL),
                "the reason line must name the entries already tried");
        assertTrue(systems.contains("Tool calls are closed"),
                "the reason line must state that scanning stops");
    }

    /** ② a non-empty success resets the streak - one dry source blocks nothing. */
    @Test
    void nonEmptySuccessResetsTheStreak() {
        stubPayloads(EMPTY_PAYLOAD, HIT_PAYLOAD, EMPTY_PAYLOAD);
        stubConfig(null);
        fx.scriptChain();
        fx.script.add(withTools(List.of(call("c1", "{\"q\":\"a\"}"))));
        fx.script.add(withTools(List.of(call("c2", "{\"q\":\"b\"}"))));
        fx.script.add(withTools(List.of(call("c3", "{\"q\":\"c\"}"))));
        fx.script.add(finalAnswer("answered from the hit"));

        ReActOutcome outcome = runner().run(baseRequest("where is record 42"),
                PROJECT_ID, null, ACTOR_ID, TASK_ID, null);

        assertEquals(3, dispatchCount.get(), "a hit between empties keeps the loop open");
        assertFalse(systemTranscript(outcome).contains("empty-result convergence"),
                "streak reset must not emit a convergence line");
    }

    /** ③ K8 duty: a bar of one converges on the first empty result. */
    @Test
    void configuredBarOfOneConvergesImmediately() {
        stubPayloads(EMPTY_PAYLOAD, EMPTY_PAYLOAD);
        stubConfig("1");
        fx.scriptChain();
        fx.script.add(withTools(List.of(call("c1", "{\"q\":\"a\"}"))));
        fx.script.add(withTools(List.of(call("c2", "{\"q\":\"b\"}"))));

        ReActOutcome outcome = runner().run(baseRequest("where is record 42"),
                PROJECT_ID, null, ACTOR_ID, TASK_ID, null);

        assertEquals(1, dispatchCount.get(), "bar of one closes the tool list at once");
        assertTrue(systemTranscript(outcome).contains("empty-result convergence"));
    }

    /** boundary: the empty predicate ignores prose payloads and failures. */
    @Test
    void predicateStaysConservative() {
        assertTrue(EmptyResultConvergeGuard.isEmptyResult("{\"rows\":[]}"));
        assertTrue(EmptyResultConvergeGuard.isEmptyResult("{\"items\":[],\"total\":0}"));
        assertTrue(EmptyResultConvergeGuard.isEmptyResult("{\"detail\":\"__no_match__\"}"));
        assertFalse(EmptyResultConvergeGuard.isEmptyResult("{\"rows\":[{\"id\":1}]}"));
        assertFalse(EmptyResultConvergeGuard.isEmptyResult("{\"note\":\"ask the user\"}"));
        assertFalse(EmptyResultConvergeGuard.isEmptyResult("plain prose answer"));
    }
}
