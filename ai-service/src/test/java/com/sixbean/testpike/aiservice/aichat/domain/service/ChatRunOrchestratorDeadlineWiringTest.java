package com.sixbean.testpike.aiservice.aichat.domain.service;

import com.sixbean.testpike.aiservice.aichat.domain.component.GoalPlanLedgerStore;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import com.sixbean.testpike.aiservice.tool.domain.component.ReActStreamSink;
import com.sixbean.testpike.common.mq.AiChatRunMessage;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.time.Duration;
import java.util.List;

import static com.sixbean.testpike.aiservice.aichat.domain.service.GoalPlanOrchestratorFixtures.OPEN_STEPS;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Wiring of the whole-turn deadline cap (chat-run bounded terminal): the
 * orchestrator arms the guard around the streamed provider segment, and when
 * the cap fires the honest terminal must seal the turn ONCE — a keyed error
 * frame plus an error close — while the run thread adds nothing more (no
 * draft frames, no done seal). A turn that finishes inside the cap keeps the
 * legacy trajectory byte-for-byte (the guard cancels, never writes).
 */
class ChatRunOrchestratorDeadlineWiringTest {

    private static final AiChatRunMessage RUN = GoalPlanOrchestratorFixtures.RUN;

    private final CoreGateway gateway = mock(CoreGateway.class);
    private final com.sixbean.testpike.aiservice.tool.domain.component.ReActRunner runner =
            mock(com.sixbean.testpike.aiservice.tool.domain.component.ReActRunner.class);
    private final ProjectLlmRouter router = mock(ProjectLlmRouter.class);
    private final GroundingService grounding = mock(GroundingService.class);

    /** Provider stall long enough that a one-second arm fires mid-run. */
    private void stallFirstRun(long millis) throws Exception {
        when(runner.runStreaming(any(), anyLong(), any(), anyLong(), isNull(), isNull(),
                anyLong(), any(ReActStreamSink.class)))
                .thenAnswer(call -> {
                    Thread.sleep(millis);
                    return GoalPlanOrchestratorFixtures.outcome();
                });
    }

    @Test
    void capBreachSealsOneHonestTerminalAndNoDone() throws Exception {
        ChatRunOrchestrator under = spy(ChatRunOrchestratorHarnessFixture.orchestrator(
                gateway, runner, router, grounding, GoalPlanOrchestratorFixtures.outcome()));
        doReturn(Duration.ofSeconds(1)).when(under).chatRunTotalCap();
        stallFirstRun(1600L);

        under.run(RUN);

        ArgumentCaptor<String> content = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> meta = ArgumentCaptor.forClass(String.class);
        verify(gateway, atLeastOnce()).appendChatFrame(eq(9L), eq(42L), eq("error"),
                content.capture(), meta.capture());
        assertTrue(content.getAllValues().stream()
                        .anyMatch(sentence -> sentence != null && sentence.contains("1")),
                "terminal sentence must name the cap value");
        assertTrue(meta.getAllValues().stream()
                        .anyMatch(m -> m != null && m.contains("chat.run.deadline.exceeded")
                                && m.contains("\"params\":[1]")),
                "terminal frame must carry the keyed refusal contract");
        verify(gateway, times(1)).closeChatMessage(eq(42L), eq("error"));
        verify(gateway, never()).appendChatFrame(anyLong(), anyLong(), eq("done"),
                any(), any());
        verify(gateway, never()).closeChatMessage(eq(42L), eq("done"));
    }

    @Test
    void turnInsideTheCapKeepsTheLegacyDoneSeal() {
        ChatRunOrchestrator under = spy(ChatRunOrchestratorHarnessFixture.orchestrator(
                gateway, runner, router, grounding, GoalPlanOrchestratorFixtures.outcome()));
        doReturn(Duration.ofSeconds(30)).when(under).chatRunTotalCap();

        under.run(RUN);

        verify(gateway).closeChatMessage(eq(42L), eq("done"));
        verify(gateway, never()).closeChatMessage(eq(42L), eq("error"));
    }

    @Test
    void capBreachInsideAGoalBatchStopsFurtherBatchesAndTheDoneSeal() throws Exception {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        GoalPlanLedgerStore store = new GoalPlanLedgerStore(jdbc);
        GoalPlanOrchestratorFixtures.stubDialogDoors(gateway, runner, router, grounding);
        when(jdbc.queryForList(any(String.class), any(MapSqlParameterSource.class),
                eq(String.class))).thenReturn(List.of(OPEN_STEPS));
        ChatRunOrchestrator under = spy(GoalPlanOrchestratorFixtures.newOrchestrator(
                gateway, runner, router, grounding, store));
        doReturn(Duration.ofSeconds(1)).when(under).chatRunTotalCap();
        // Initial run lands fast; the first auto batch stalls past the cap.
        when(runner.runStreaming(any(), anyLong(), any(), anyLong(), isNull(), isNull(),
                anyLong(), any(ReActStreamSink.class)))
                .thenReturn(GoalPlanOrchestratorFixtures.outcome())
                .thenAnswer(call -> {
                    Thread.sleep(1600L);
                    return GoalPlanOrchestratorFixtures.outcome();
                });

        under.run(RUN);

        verify(runner, times(2)).runStreaming(any(), anyLong(), any(), anyLong(), isNull(),
                isNull(), anyLong(), any(ReActStreamSink.class));
        verify(gateway, times(1)).closeChatMessage(eq(42L), eq("error"));
        verify(gateway, never()).appendChatFrame(anyLong(), anyLong(), eq("done"),
                any(), any());
        verify(gateway, never()).closeChatMessage(eq(42L), eq("done"));
    }
}
