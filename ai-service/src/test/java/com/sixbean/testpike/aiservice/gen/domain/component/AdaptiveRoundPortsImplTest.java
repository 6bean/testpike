package com.sixbean.testpike.aiservice.gen.domain.component;

import com.sixbean.testpike.aiservice.llm.api.dto.ChatCompletionRequest;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatMessage;
import com.sixbean.testpike.aiservice.llm.domain.LlmChatResult;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmEndpointConfig;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackNotice;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import com.sixbean.testpike.aiservice.llm.pipeline.BehaviorKernelAssembly;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Contract of the adaptive round doors. The supervisor turn must ride the
 * project's routed model through the shared fallback chain (two-message shape,
 * seed and acceptance criteria in the user turn, earlier rounds replayed as
 * evidence), the budget verdict must come from the batch budget door only, and
 * the target probe must stay behind its single dispatch door. Everything else
 * is a stub here, so the assertions describe the request shape the real doors
 * receive rather than a re-derived copy of their logic.
 */
class AdaptiveRoundPortsImplTest {

    private static final long PROJECT_ID = 42L;
    private static final String SEED = "checkout flow with a discount code";
    private static final String CRITERIA = "cart_total_matches\ninvalid_code_is_refused";
    private static final String ROUTED_MODEL = "supervisor-model-x";

    private static ProjectLlmRouter routerReturning(String model) {
        ProjectLlmRouter router = mock(ProjectLlmRouter.class);
        when(router.route(PROJECT_ID)).thenReturn(new LlmEndpointConfig(
                "openai-compatible", model, "key", "http://localhost:1", "project"));
        return router;
    }

    private static LlmFallbackChain chainReturning(String content) {
        LlmFallbackChain chain = mock(LlmFallbackChain.class);
        when(chain.chat(any(ChatCompletionRequest.class), eq(PROJECT_ID),
                any(LlmFallbackNotice.class), anyBoolean()))
                .thenReturn(new LlmChatResult(content, "stub", ROUTED_MODEL, 10, 5, 1L));
        return chain;
    }

    private static AdaptiveRoundPortsImpl ports(ProjectLlmRouter router, LlmFallbackChain chain,
                                                AdaptiveRoundBudgetDoor budgetDoor,
                                                AdaptiveRoundTarget target) {
        return new AdaptiveRoundPortsImpl(router, chain, budgetDoor, target);
    }

    @Test
    void supervisorTurnCarriesSeedCriteriaAndEarlierRoundEvidence() {
        LlmFallbackChain chain = chainReturning("  apply the discount code SAVE10 then read the total  ");
        AdaptiveRoundEvent prior = new AdaptiveRoundEvent(1, "open the cart page",
                "cart page rendered with three items", "success", 1, List.of("invalid_code_is_refused"));
        AdaptiveRoundPortsImpl doors = ports(routerReturning(ROUTED_MODEL), chain,
                mock(AdaptiveRoundBudgetDoor.class), (projectId, proposal) -> null);

        String proposal = doors.propose(PROJECT_ID, 2, AdaptiveRoundPorts.TARGET_API, SEED,
                CRITERIA, List.of(prior));

        assertEquals("apply the discount code SAVE10 then read the total", proposal);

        ArgumentCaptor<ChatCompletionRequest> captured = ArgumentCaptor.forClass(ChatCompletionRequest.class);
        verify(chain).chat(captured.capture(), eq(PROJECT_ID), any(LlmFallbackNotice.class), eq(false));
        ChatCompletionRequest request = captured.getValue();
        assertEquals(ROUTED_MODEL, request.model());
        assertEquals(2, request.messages().size());

        ChatMessage system = request.messages().get(0);
        assertEquals("system", system.role());
        assertTrue(system.content().contains("supervisor"));
        // The target door dispatches a draft request, so the directive must ask
        // for the same single JSON object shape instead of free prose.
        assertTrue(system.content().contains("JSON"),
                "the directive must ask for exactly one JSON object");
        assertTrue(system.content().contains("requestId"),
                "the request anchor must be named as required");
        assertTrue(system.content().contains("envId"),
                "the optional environment anchor must be named");
        assertTrue(system.content().contains("method"));
        assertTrue(system.content().contains("urlPath"));
        assertTrue(system.content().contains("draft"));
        assertTrue(system.content().contains("\"type\":\"status\""),
                "the directive must show the judged assertion row shape (type + expect)");
        assertTrue(system.content().contains("\"path\""),
                "the directive must show the JsonPath a body assertion row needs");
        assertTrue(system.content().contains("\"name\""),
                "the directive must name the header key a header assertion row needs");
        assertTrue(system.content().contains("\"saveAs\""),
                "the directive must name the variable slot an extract assertion row needs");
        assertTrue(system.content().contains("saveAs"), "the extract row shape must be spelled out");
        assertTrue(system.content().contains("duration"),
                "the duration row shape must be spelled out as a numeric pair");
        assertFalse(system.content().contains("plain language only"),
                "the free-prose directive must be replaced by the JSON shape");

        String userTurn = request.messages().get(1).content();
        assertEquals("user", request.messages().get(1).role());
        assertTrue(userTurn.contains(SEED), "seed scenario must reach the supervisor");
        assertTrue(userTurn.contains("cart_total_matches"), "criteria must reach the supervisor");
        assertTrue(userTurn.contains("invalid_code_is_refused"));
        assertTrue(userTurn.contains("round 2"), "the round ordinal must be named");
        assertTrue(userTurn.contains("open the cart page"), "earlier proposal must be replayed");
        assertTrue(userTurn.contains("cart page rendered with three items"),
                "earlier answer must be replayed");
        assertTrue(userTurn.contains("invalid_code_is_refused"),
                "still-uncovered criteria must be replayed");
    }

    @Test
    void supervisorHeadLeadsWithTheSharedKernelClause() {
        LlmFallbackChain chain = chainReturning("next");
        AdaptiveRoundPortsImpl doors = ports(routerReturning(ROUTED_MODEL), chain,
                mock(AdaptiveRoundBudgetDoor.class), (projectId, proposal) -> null);

        doors.propose(PROJECT_ID, 1, AdaptiveRoundPorts.TARGET_API, SEED, CRITERIA, List.of());

        ArgumentCaptor<ChatCompletionRequest> captured = ArgumentCaptor.forClass(ChatCompletionRequest.class);
        verify(chain).chat(captured.capture(), eq(PROJECT_ID), any(LlmFallbackNotice.class), anyBoolean());
        String head = captured.getValue().messages().get(0).content();
        assertTrue(head.startsWith(BehaviorKernelAssembly.KERNEL_CLAUSE),
                "the shared kernel clause must lead the supervisor head");
        assertEquals(1, BehaviorKernelAssembly.kernelClauseCount(head),
                "the kernel clause must ride exactly once");
        assertTrue(head.contains("supervisor"),
                "the domain contract must follow the kernel clause");
        assertTrue(head.contains("JSON"), "the proposal contract body stays in the head");
    }

    @Test
    void longAnswersAreExcerptedInTheReplay() {
        StringBuilder longAnswer = new StringBuilder();
        for (int i = 0; i < 3000; i++) {
            longAnswer.append('x');
        }
        longAnswer.append("TAIL_MARKER_SHOULD_BE_CUT");
        LlmFallbackChain chain = chainReturning("next");
        AdaptiveRoundEvent prior = new AdaptiveRoundEvent(1, "turn one",
                longAnswer.toString(), "success", 0, List.of("criterion"));
        AdaptiveRoundPortsImpl doors = ports(routerReturning(ROUTED_MODEL), chain,
                mock(AdaptiveRoundBudgetDoor.class), (projectId, proposal) -> null);

        doors.propose(PROJECT_ID, 2, AdaptiveRoundPorts.TARGET_API, SEED, CRITERIA,
                List.of(prior));

        ArgumentCaptor<ChatCompletionRequest> captured = ArgumentCaptor.forClass(ChatCompletionRequest.class);
        verify(chain).chat(captured.capture(), eq(PROJECT_ID), any(LlmFallbackNotice.class), anyBoolean());
        String userTurn = captured.getValue().messages().get(1).content();
        assertFalse(userTurn.contains("TAIL_MARKER_SHOULD_BE_CUT"),
                "a long answer must be cut to its excerpt");
        assertTrue(userTurn.length() < 2000, "the replay keeps the prompt bounded");
    }

    @Test
    void budgetVerdictComesFromTheSharedBudgetDoor() {
        AdaptiveRoundBudgetDoor budgetDoor = mock(AdaptiveRoundBudgetDoor.class);
        when(budgetDoor.allowsRound(PROJECT_ID, 3)).thenReturn(false);
        AdaptiveRoundPortsImpl doors = ports(routerReturning(ROUTED_MODEL), chainReturning("x"),
                budgetDoor, (projectId, proposal) -> null);

        assertFalse(doors.allowsRound(PROJECT_ID, 3));
        verify(budgetDoor).allowsRound(PROJECT_ID, 3);
    }

    @Test
    void pageTargetsAreHonestlyAbsentInThisSlice() {
        LlmFallbackChain chain = chainReturning("x");
        AdaptiveRoundPortsImpl doors = ports(routerReturning(ROUTED_MODEL), chain,
                mock(AdaptiveRoundBudgetDoor.class), (projectId, proposal) -> null);

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> doors.propose(PROJECT_ID, 1, AdaptiveRoundPorts.TARGET_UI, SEED, CRITERIA,
                        List.of()));

        assertEquals(AdaptiveRoundPortsImpl.PAGE_TARGET_ABSENT_MESSAGE, refusal.getMessage(),
                "the refusal must be the single-source honest copy");
        verifyNoInteractions(chain);
    }

    @Test
    void probeDelegatesToTheTargetDoor() {
        AdaptiveRoundAnswer answer = new AdaptiveRoundAnswer("order list rendered", "success");
        AdaptiveRoundTarget target = (projectId, proposal) -> {
            assertEquals("open the order list", proposal);
            return answer;
        };
        AdaptiveRoundPortsImpl doors = ports(routerReturning(ROUTED_MODEL), chainReturning("x"),
                mock(AdaptiveRoundBudgetDoor.class), target);

        assertSame(answer, doors.probe(PROJECT_ID, "open the order list"));
    }
}
