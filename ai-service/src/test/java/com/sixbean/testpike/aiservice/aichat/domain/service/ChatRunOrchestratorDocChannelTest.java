package com.sixbean.testpike.aiservice.aichat.domain.service;

import com.sixbean.testpike.aiservice.aichat.domain.component.AiCtxConfigResolver;
import com.sixbean.testpike.aiservice.aichat.domain.component.AiCtxProperties;
import com.sixbean.testpike.aiservice.aichat.domain.component.ChatUserDocEvidence;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatCompletionRequest;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatMessage;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmEndpointConfig;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import com.sixbean.testpike.aiservice.tool.domain.component.ReActRunner;
import com.sixbean.testpike.common.aichat.ChatDocAttachment;
import com.sixbean.testpike.common.mq.AiChatRunMessage;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static com.sixbean.testpike.aiservice.aichat.domain.service.GoalPlanOrchestratorFixtures.RUN;
import static com.sixbean.testpike.aiservice.aichat.domain.service.GoalPlanOrchestratorFixtures.stateFramePayloadsOf;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Run-door wiring of the dialog document channel (chat document channel):
 * the orchestrator must hand the turn's canonical doc list to the assembly
 * resolver, surface the resolver verdict as a state frame (closed switch =
 * one visible guidance sentence, never silence), and ride the attached card
 * into the outbound system prompt through the shared masking gate.
 * <p>L2 posture mirrors the goal-plan wiring tests: real resolver seam over
 * a mocked core door, canned runner outcome, only the frames and the prompt
 * shape are pinned.
 */
class ChatRunOrchestratorDocChannelTest {

    private static final String KEY_ENABLED = "ai.chat.doc-attachment.enabled";
    private static final String KEY_INLINE = "ai.chat.doc-attachment.inline-max-chars";

    private final CoreGateway gateway = mock(CoreGateway.class);
    private final ReActRunner runner = mock(ReActRunner.class);
    private final ProjectLlmRouter router = mock(ProjectLlmRouter.class);
    private final GroundingService grounding = mock(GroundingService.class);

    /** Canonical wiring with the doc resolver attached (other seams null). */
    private ChatRunOrchestrator harness() {
        when(gateway.getSysConfig("ai.chat.exec-enabled")).thenReturn("true");
        when(router.route(anyLong())).thenReturn(new LlmEndpointConfig(
                "p", "m-test", "k", "http://x", LlmEndpointConfig.SOURCE_DEFAULT));
        when(grounding.assemble(anyLong(), any(), anyBoolean(), any(), any(), any()))
                .thenReturn(com.sixbean.testpike.aiservice.aichat.domain.component
                        .GroundingOutcome.none());
        when(runner.runStreaming(any(), anyLong(), any(), anyLong(), any(), any(), anyLong(),
                any())).thenReturn(GoalPlanOrchestratorFixtures.outcome());
        return new ChatRunOrchestrator(gateway, runner, router, grounding,
                new RefObjectResolver(gateway), new FailureDiagnosisResolver(gateway),
                null, null, null, null,
                new AiCtxConfigResolver(gateway, new AiCtxProperties()), null,
                null, null, null, new ChatUserDocResolver(gateway));
    }

    private static AiChatRunMessage withDoc(ChatDocAttachment attachment) {
        return new AiChatRunMessage(RUN.sessionId(), RUN.assistantMessageId(),
                RUN.projectId(), RUN.userId(), RUN.prompt(), RUN.refObjects(),
                RUN.executionId(), RUN.attachments(), List.of(attachment), false);
    }

    private ChatCompletionRequest sentRequest() {
        ArgumentCaptor<ChatCompletionRequest> captor =
                ArgumentCaptor.forClass(ChatCompletionRequest.class);
        verify(runner).runStreaming(captor.capture(), anyLong(), any(), anyLong(),
                any(), any(), anyLong(), any());
        return captor.getValue();
    }

    private static String systemText(ChatCompletionRequest request) {
        StringBuilder all = new StringBuilder();
        for (ChatMessage m : request.messages()) {
            if ("system".equals(m.role()) && m.content() != null) {
                all.append(m.content());
            }
        }
        return all.toString();
    }

    @Test
    void closedSwitchSurfacesOneGuidanceFrameAndKeepsThePromptDocless() {
        when(gateway.getSysConfig(KEY_ENABLED)).thenReturn("false");
        ChatRunOrchestrator orchestrator = harness();

        orchestrator.run(withDoc(new ChatDocAttachment("chat/3/chat-doc/a.md", "a.md")));

        List<String> states = stateFramePayloadsOf(gateway);
        assertTrue(states.stream().anyMatch(s -> s.contains(KEY_ENABLED)
                        && s.contains("系统管理 → 系统配置")),
                "one state frame must name the key and the path: " + states);
        assertFalse(systemText(sentRequest()).contains(ChatUserDocEvidence.CARD_OPEN),
                "closed channel injects no document card");
    }

    @Test
    void openSwitchRidesTheCardIntoTheSystemPromptWithAStateFrame() {
        when(gateway.getSysConfig(KEY_ENABLED)).thenReturn("true");
        when(gateway.getSysConfig(KEY_INLINE)).thenReturn("200");
        when(gateway.chatDocText(eq(RUN.projectId()), eq("chat/3/chat-doc/prd.md")))
                .thenReturn("需求点：登录页必须校验图形验证码");
        ChatRunOrchestrator orchestrator = harness();

        orchestrator.run(withDoc(new ChatDocAttachment("chat/3/chat-doc/prd.md", "prd.md")));

        List<String> states = stateFramePayloadsOf(gateway);
        assertTrue(states.stream().anyMatch(s -> s.contains("已读取文档 1 份")),
                "attached verdict must announce the count: " + states);
        String system = systemText(sentRequest());
        assertTrue(system.contains(ChatUserDocEvidence.CARD_OPEN)
                && system.contains("</doc_upload>"), "card markers ride the prompt");
        assertTrue(system.contains("需求点：登录页必须校验图形验证码"), "body rides the prompt");
        assertTrue(system.contains("《prd.md》"), "source name echoes for the model");
    }

    @Test
    void doclessTurnKeepsTheExactPreChannelPromptShape() {
        ChatRunOrchestrator orchestrator = harness();

        orchestrator.run(RUN); // compatibility shape: no doc channel at all

        assertFalse(systemText(sentRequest()).contains(ChatUserDocEvidence.CARD_OPEN),
                "docless turns never gain a card");
        verify(gateway, org.mockito.Mockito.never()).chatDocText(anyLong(),
                org.mockito.ArgumentMatchers.anyString());
    }
}
