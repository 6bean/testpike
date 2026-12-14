package com.sixbean.testpike.aiservice.gen.domain.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.gen.domain.component.CaseJsonParser;
import com.sixbean.testpike.aiservice.gen.domain.component.CoverageChecker;
import com.sixbean.testpike.aiservice.gen.domain.component.PriorityRule;
import com.sixbean.testpike.aiservice.gen.domain.component.ScriptLimitResolver;
import com.sixbean.testpike.aiservice.gen.domain.component.SelfCheckValidator;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatCompletionRequest;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatMessage;
import com.sixbean.testpike.aiservice.llm.domain.LlmChatResult;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmChatHandle;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmEndpointConfig;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackNotice;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import com.sixbean.testpike.aiservice.support.GenTestFixtures;
import com.sixbean.testpike.aiservice.taskstream.domain.component.TaskProcessEvent;
import com.sixbean.testpike.aiservice.taskstream.domain.component.TaskProcessEventStore;
import com.sixbean.testpike.aiservice.tool.domain.component.ClarifyAsk;
import com.sixbean.testpike.aiservice.tool.domain.component.ReActOutcome;
import com.sixbean.testpike.aiservice.tool.domain.component.ReActRunner;
import com.sixbean.testpike.common.mq.AiGenMessage;
import com.sixbean.testpike.common.util.ActionJsonValidator;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Generation side of the long-task clarification channel: the stage-1 tool
 * loop is mounted with the same built-in card the dialog uses, and a round
 * that ends on the card parks the task instead of feeding the card payload to
 * the draft parser as if it were an answer. A parked run must not be recorded
 * as a failure (the operator is expected to answer later), and the ask frame
 * must carry the card body so the viewer can render it.
 */
class AiGenServiceImplClarifyParkWiringTest {

    private static final long TASK_ID = 610L;
    private static final long PROJECT_ID = 3L;
    private static final long OPERATOR_ID = 11L;
    private static final long NEW_CASE_ID = 911L;

    private static final String CARD = "{\"question\":\"Which requirement point should the cases be generated from?\","
            + "\"options\":[\"From the selected requirement point\",\"From the whole requirement document\"],\"missingSlot\":\"generation scope\"}";

    private static final String STAGE2_JSON = "{\"version\":\"v2\",\"caseId\":\"TC-PARK-001\",\"endType\":\"web\","
            + "\"setup\":[{\"action\":\"goto\",\"description\":\"打开目标页面\",\"target\":{\"url\":\"{{ENV:URL}}/login\"}}]," // no-cjk-keep: zh step description required by ScriptStyleContract (business fixture content)
            + "\"steps\":[{\"action\":\"click\",\"description\":\"点击页面按钮\",\"target\":{\"css\":\"#login-btn\",\"chain\":[\"css\"]}}," // no-cjk-keep: zh step description required by ScriptStyleContract (business fixture content)
            + "{\"action\":\"expect\",\"description\":\"断言预期结果\",\"target\":{\"text\":\"login lands on the home page\"}}]," // no-cjk-keep: zh step description required by ScriptStyleContract (business fixture content)
            + "\"env\":{\"ENV\":\"dev\",\"PACK\":\"p\",\"DATA\":\"d\"}}";

    private final ObjectMapper mapper = new ObjectMapper();
    private final CoreGateway coreGateway = GenWiringHarness.mockCoreGateway();
    private final LlmFallbackChain llmChain = GenWiringHarness.mockLlmChain();
    private final ProjectLlmRouter llmRouter = GenWiringHarness.mockLlmRouter();
    private final ReActRunner reactRunner = mock(ReActRunner.class);
    private final TaskProcessEventStore processEvents = mock(TaskProcessEventStore.class);

    private AiGenServiceImpl service() {
        return new AiGenServiceImpl(llmChain, llmRouter, coreGateway, mapper,
                new CaseJsonParser(mapper), new SelfCheckValidator(), new CoverageChecker(),
                new PriorityRule(), new ActionJsonValidator(),
                new ScriptLimitResolver(coreGateway),
                null, null, null, reactRunner, null, null, null, null, null, null, null,
                null, null, null, null, processEvents);
    }

    private AiGenMessage message() {
        return new AiGenMessage(TASK_ID, PROJECT_ID, OPERATOR_ID, 1,
                "users can sign in with a valid account password", null, null);
    }

    private void stubBase() {
        when(llmRouter.route(PROJECT_ID)).thenReturn(GenWiringHarness.ENDPOINT);
        when(coreGateway.getProject(PROJECT_ID)).thenReturn(
                new CoreGateway.ProjectBrief(PROJECT_ID, "park", "zh-CN", 1));
        when(coreGateway.createCase(eq(OPERATOR_ID), any())).thenReturn(
                Map.of("id", NEW_CASE_ID, "caseNo", "TC-park-911"));
        when(llmChain.chatHandle(any(), anyLong(), any(LlmFallbackNotice.class)))
                .thenReturn(new LlmChatHandle(
                        new LlmChatResult(STAGE2_JSON, "openai", "m", 100, 50, 20L),
                        GenWiringHarness.ENDPOINT));
    }

    private void scriptCardRound() {
        LlmChatResult cardRound = new LlmChatResult("", "openai", "m", 10, 5, 1L);
        when(reactRunner.runWithClarify(any(), anyLong(), any(), any(), any(), any()))
                .thenReturn(new ReActOutcome(cardRound, List.of(new ChatMessage("user", "q")),
                        1, 0, 0, false, GenWiringHarness.ENDPOINT,
                        new ClarifyAsk(CARD, 1)));
    }

    @Test
    void cardRoundParksTheTaskInsteadOfFailingIt() {
        stubBase();
        scriptCardRound();

        assertDoesNotThrow(() -> service().generate(message()),
                "a parked run is not a failure and must not raise the failure path");

        verify(coreGateway).parkTask(TASK_ID);
        verify(processEvents).record(eq("steps-gen"), eq(String.valueOf(TASK_ID)),
                eq(String.valueOf(TASK_ID)), eq("ask"), anyString(),
                contains("\"question\""));
        verify(coreGateway, never()).markFailed(anyLong(), anyString(), anyString());
        verify(coreGateway, never()).markDone(anyLong(), anyLong());
    }

    @Test
    void stageOneToolLoopRidesTheClarifyMountedEntry() {
        stubBase();
        scriptCardRound();

        assertDoesNotThrow(() -> service().generate(message()));

        verify(reactRunner).runWithClarify(any(), anyLong(), any(), any(), any(), any());
        verify(reactRunner, never()).run(any(), anyLong(), any(), any(), any(), any());
    }

    @Test
    void ordinaryRoundStillCompletesWithoutParking() {
        stubBase();
        LlmChatResult answer = new LlmChatResult(GenTestFixtures.stage1Json(),
                "openai", "m", 100, 50, 20L);
        when(reactRunner.runWithClarify(any(), anyLong(), any(), any(), any(), any()))
                .thenReturn(new ReActOutcome(answer, List.of(), 1, 0, 0, false,
                        GenWiringHarness.ENDPOINT));

        assertDoesNotThrow(() -> service().generate(message()));

        verify(coreGateway, never()).parkTask(anyLong());
        verify(coreGateway).markDone(TASK_ID, NEW_CASE_ID);
    }

    @Test
    void resumedRoundCarriesTheOperatorsAnswerIntoTheStageOnePrompt() {
        stubBase();
        when(processEvents.fetchSince(eq("steps-gen"), eq(String.valueOf(TASK_ID)),
                eq(String.valueOf(TASK_ID)), eq(0L), anyInt()))
                .thenReturn(List.of(
                        new TaskProcessEvent(10L, "step", "s",
                                "{\"kind\":\"clarify-ask\",\"question\":\"which env?\","
                                        + "\"options\":[\"SIT\",\"UAT\"],\"stepSeq\":1}",
                                LocalDateTime.now()),
                        new TaskProcessEvent(11L, "step", "s",
                                "{\"kind\":\"clarify-answer\",\"answer\":\"SIT\"}",
                                LocalDateTime.now())));
        LlmChatResult answerRound = new LlmChatResult(GenTestFixtures.stage1Json(),
                "openai", "m", 100, 50, 20L);
        when(reactRunner.runWithClarify(any(), anyLong(), any(), any(), any(), any()))
                .thenReturn(new ReActOutcome(answerRound, List.of(), 1, 0, 0, false,
                        GenWiringHarness.ENDPOINT));

        assertDoesNotThrow(() -> service().generate(message()));

        ArgumentCaptor<ChatCompletionRequest> captor =
                ArgumentCaptor.forClass(ChatCompletionRequest.class);
        verify(reactRunner, atLeastOnce()).runWithClarify(captor.capture(), anyLong(), any(),
                any(), any(), any());
        String prompt = captor.getAllValues().get(0).messages().get(1).content();
        assertTrue(prompt.contains("SIT"),
                "the operator answer rides the stage-1 prompt: " + prompt);
        assertTrue(prompt.contains("Continue this run from the paused step"),
                "the resume directive rides the stage-1 prompt: " + prompt);
    }
}
