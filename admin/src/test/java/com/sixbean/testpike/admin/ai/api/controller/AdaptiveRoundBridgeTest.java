package com.sixbean.testpike.admin.ai.api.controller;

import com.sixbean.testpike.admin.ai.api.dto.AdaptiveRoundAnchorRequest;
import com.sixbean.testpike.admin.ai.api.dto.AdaptiveRoundGenerateRequest;
import com.sixbean.testpike.admin.ai.api.dto.AdaptiveRoundResultView;
import com.sixbean.testpike.admin.ai.api.dto.AiTaskView;
import com.sixbean.testpike.admin.ai.infrastructure.remote.client.CoreAiAdaptiveRoundClient;
import com.sixbean.testpike.admin.ai.infrastructure.remote.client.CoreAiBatchClient;
import com.sixbean.testpike.admin.ai.infrastructure.remote.client.CoreAiScenarioPreviewClient;
import com.sixbean.testpike.admin.ai.infrastructure.remote.client.CoreAiTaskClient;
import com.sixbean.testpike.admin.auth.api.dto.CurrentUser;
import com.sixbean.testpike.admin.auth.app.component.UserContext;
import com.sixbean.testpike.admin.project.app.component.ProjectAccessGuard;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.idempotent.IdempotentGuard;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Adaptive multi-round generation admin-bridge contract, same rule family as
 * ScenarioPreviewBridgeTest: (1) the write door guards with the projectId the
 * caller supplied before any downstream call; (2) the request object is
 * forwarded whole toward core, never rebuilt field by field (field-loss
 * incident class); (3) a core refusal keeps its business semantics — the
 * admin leg neither swallows it nor rewrites it into a generic error;
 * (4) the run is anchored on a task row and that row is always settled, so no
 * adaptive run is left unreachable in the running state.
 * The core leg and the ai-service door ride the L3 window.
 */
class AdaptiveRoundBridgeTest {

    private final CoreAiTaskClient taskClient = mock(CoreAiTaskClient.class);
    private final CoreAiBatchClient batchClient = mock(CoreAiBatchClient.class);
    private final CoreAiScenarioPreviewClient previewClient = mock(CoreAiScenarioPreviewClient.class);
    private final CoreAiAdaptiveRoundClient adaptiveRoundClient = mock(CoreAiAdaptiveRoundClient.class);
    private final ProjectAccessGuard guard = mock(ProjectAccessGuard.class);
    private final IdempotentGuard idempotentGuard = mock(IdempotentGuard.class);
    private final com.sixbean.testpike.admin.ai.app.service.StepsGenEventStreamBridge
            stepsBridge = mock(
                    com.sixbean.testpike.admin.ai.app.service.StepsGenEventStreamBridge.class);
    private final AiController controller = StreamDoorTestAssembly.aiController(
            taskClient, batchClient, previewClient, adaptiveRoundClient, guard, idempotentGuard,
            stepsBridge);

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    private void loginTester() {
        UserContext.set(new CurrentUser(5L, "tester", "T", "Project member", List.of("MEMBER"),
                System.currentTimeMillis() + 3600_000, null));
    }

    private AiTaskView anchoredRow(long id, long projectId) {
        return new AiTaskView(id, projectId, 5L, 3, 2, "seed scenario", null, null, null,
                null, null, 0, null, null);
    }

    @Test
    void adaptiveRoundBooksAnAnchorWhenCallerHasNoRow() {
        loginTester();
        AdaptiveRoundGenerateRequest request = new AdaptiveRoundGenerateRequest(
                7L, 0L, "api", "Account login flow with password reset", "logout invalidates session");
        when(taskClient.createAdaptiveAnchor(7L, 5L, request.seedScenario())).thenReturn(42L);
        when(adaptiveRoundClient.run(any(), eq(5L)))
                .thenReturn(new AdaptiveRoundResultView("ALL_COVERED", 2, 0, "round transcript", 42L));

        AdaptiveRoundResultView view = controller.runAdaptiveRound(request).getData();

        verify(guard).assertCanWriteCase(UserContext.current(), 7L);
        ArgumentCaptor<AdaptiveRoundGenerateRequest> forwarded =
                ArgumentCaptor.forClass(AdaptiveRoundGenerateRequest.class);
        verify(adaptiveRoundClient).run(forwarded.capture(), eq(5L));
        assertEquals(42L, forwarded.getValue().taskId(),
                "the booked anchor id must travel to core, never 0");
        assertEquals("Account login flow with password reset",
                forwarded.getValue().seedScenario(), "other fields ride untouched");
        verify(taskClient).markTaskDone(42L);
        assertEquals("ALL_COVERED", view.stopReason());
        assertEquals(2, view.rounds());
        assertEquals(0, view.flatRounds());
        assertEquals("round transcript", view.transcript());
        assertEquals(42L, view.taskId());
    }

    @Test
    void pageSuppliedAnchorIsValidatedOwnedAndSettledDone() {
        loginTester();
        AdaptiveRoundGenerateRequest request = new AdaptiveRoundGenerateRequest(
                7L, 42L, "api", "seed scenario", null);
        when(taskClient.getTask(42L)).thenReturn(anchoredRow(42L, 7L));
        when(adaptiveRoundClient.run(same(request), eq(5L)))
                .thenReturn(new AdaptiveRoundResultView("FLAT", 3, 2, "transcript", 42L));

        AdaptiveRoundResultView view = controller.runAdaptiveRound(request).getData();

        verify(adaptiveRoundClient).run(same(request), eq(5L));
        verify(taskClient).markTaskDone(42L);
        assertEquals(42L, view.taskId());
    }

    @Test
    void coreRefusalKeepsItsBusinessSemanticsAndSettlesTheRowFailed() {
        loginTester();
        ServiceException refusal = new ServiceException(
                "The project id is invalid (0 received)",
                BizErrorCode.VALIDATION_ERROR, 0L)
                .withMessageKey("ai.adaptiveRound.projectRequired", 0L);
        AdaptiveRoundGenerateRequest request = new AdaptiveRoundGenerateRequest(
                7L, 42L, "api", "seed scenario", null);
        when(taskClient.getTask(42L)).thenReturn(anchoredRow(42L, 7L));
        when(adaptiveRoundClient.run(same(request), anyLong())).thenThrow(refusal);

        ServiceException thrown = assertThrows(ServiceException.class,
                () -> controller.runAdaptiveRound(request));

        assertSame(refusal, thrown, "a core refusal must surface unchanged, never as a generic error");
        ArgumentCaptor<String> reason = ArgumentCaptor.forClass(String.class);
        verify(taskClient).markTaskFailed(eq(42L), eq("ADAPTIVE_ROUND_FAILED"), reason.capture());
        assertTrue(reason.getValue().contains(String.valueOf(BizErrorCode.VALIDATION_ERROR)),
                "the settle reason must carry the refusal code for diagnosis");
    }

    @Test
    void anchorDoorBooksTheRowForThePage() {
        loginTester();
        when(taskClient.createAdaptiveAnchor(7L, 5L, "seed scenario")).thenReturn(42L);

        Map<String, Long> data = controller.anchorAdaptiveRound(
                new AdaptiveRoundAnchorRequest(7L, "seed scenario")).getData();

        verify(guard).assertCanWriteCase(UserContext.current(), 7L);
        assertEquals(42L, data.get("taskId"));
    }

    @Test
    void foreignAnchorIsRefusedWithoutRunning() {
        loginTester();
        when(taskClient.getTask(42L)).thenReturn(anchoredRow(42L, 8L));

        assertThrows(ServiceException.class, () -> controller.runAdaptiveRound(
                new AdaptiveRoundGenerateRequest(7L, 42L, "api", "seed scenario", null)));

        verify(adaptiveRoundClient, never()).run(any(), anyLong());
        verify(taskClient, never()).markTaskDone(anyLong());
    }

    @Test
    void writeDoorGateRunsBeforeAnyDownstreamCall() {
        loginTester();
        doThrow(new ServiceException("no write permission", BizErrorCode.FORBIDDEN))
                .when(guard).assertCanWriteCase(UserContext.current(), 7L);

        assertThrows(ServiceException.class, () -> controller.runAdaptiveRound(
                new AdaptiveRoundGenerateRequest(7L, 0L, "api", "seed scenario", null)));

        verify(taskClient, never()).createAdaptiveAnchor(anyLong(), anyLong(), any());
        verify(adaptiveRoundClient, never()).run(any(), anyLong());
    }
}
