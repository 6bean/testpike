package com.sixbean.testpike.admin.ai.api.controller;

import com.sixbean.testpike.admin.ai.api.dto.AiTaskView;
import com.sixbean.testpike.admin.auth.api.dto.CurrentUser;
import com.sixbean.testpike.common.clientobject.Response;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Outward answer door for one AI generation task : the admin face
 * {@code POST /api/v1/ai/tasks/{taskId}/answer} guards with the same write
 * law the retry and stop doors use (project membership and not a read-only
 * developer, resolved from the task's own project — no second permission
 * model), then forwards the answer to core's internal door, which owns the
 * whole semantic: the empty-answer refusal, the awaiting-answer transition
 * check, the answer frame and the re-publish of the resumed round.
 * <p>The replay verdict travels back as data: a second submission of the same
 * answer answers {@code false} and books nothing, which the question card
 * shows as an already-applied submission instead of an error.
 * <p>A stranger's refusal never reaches core, so nobody can answer somebody
 * else's parked run. An unknown id still forwards because core answers
 * NOT_FOUND from its own row check (same pass-through posture as retry).
 * <p>L2 isolation on the transport doors (core clients / guard); the
 * controller's gate ordering and the JSON body shape run for real.
 */
class AiTaskAnswerEndpointTest {

    private final StreamDoorTestAssembly wiring = new StreamDoorTestAssembly();

    @AfterEach
    void tearDown() {
        wiring.clearLogin();
    }

    private AiTaskView task(long id, long projectId) {
        return new AiTaskView(id, projectId, 5L, 2, 6, "生成用例脚本", null, 8L, null,
                null, null, 0, "2026-12-03T00:10:00", "2026-12-03T00:11:00");
    }

    @Test
    void answerDoorGuardsOnTheTasksOwningProjectThenForwardsOnce() {
        wiring.loginMember();
        when(wiring.taskClient.getTask(7L)).thenReturn(task(7, 42));
        when(wiring.taskClient.answerTask(7L, "接口目标")).thenReturn(true);

        Response<Boolean> resp = wiring.aiController.answer(7L, Map.of("answer", "接口目标"));

        verify(wiring.guard).assertCanWriteCase(any(CurrentUser.class), eq(42L));
        verify(wiring.taskClient).answerTask(7L, "接口目标");
        assertEquals("0", resp.getCode());
        assertEquals(Boolean.TRUE, resp.getData());
    }

    @Test
    void writeGateRefusalStopsBeforeAnyForwardReachesCore() {
        wiring.loginMember();
        when(wiring.taskClient.getTask(9L)).thenReturn(task(9, 42));
        doThrow(new IllegalStateException("The Developer role is read-only and cannot perform this action. Switch to an account with write access, or ask an administrator to adjust the role on the Roles page"))
                .when(wiring.guard).assertCanWriteCase(any(CurrentUser.class), eq(42L));

        assertThrows(IllegalStateException.class,
                () -> wiring.aiController.answer(9L, Map.of("answer", "接口目标")));
        verify(wiring.taskClient, never()).answerTask(anyLong(), any());
    }

    @Test
    void unknownTaskKeepsTheRetryPassThroughPostureWithoutAnOwnershipProbe() {
        wiring.loginMember();
        when(wiring.taskClient.getTask(404L)).thenReturn(null);
        when(wiring.taskClient.answerTask(404L, "接口目标")).thenReturn(false);

        Response<Boolean> resp = wiring.aiController.answer(404L, Map.of("answer", "接口目标"));

        verify(wiring.guard, never()).assertCanWriteCase(any(CurrentUser.class), anyLong());
        verify(wiring.taskClient).answerTask(404L, "接口目标");
        assertEquals("0", resp.getCode());
    }

    @Test
    void replayVerdictComesBackAsAFactRatherThanAnError() {
        wiring.loginMember();
        when(wiring.taskClient.getTask(11L)).thenReturn(task(11, 42));
        when(wiring.taskClient.answerTask(11L, "接口目标")).thenReturn(false);

        Response<Boolean> resp = wiring.aiController.answer(11L, Map.of("answer", "接口目标"));

        assertEquals("0", resp.getCode());
        assertEquals(Boolean.FALSE, resp.getData());
    }

    @Test
    void anAbsentBodyForwardsNoAnswerAndLeavesTheRefusalToCore() {
        wiring.loginMember();
        when(wiring.taskClient.getTask(13L)).thenReturn(task(13, 42));
        when(wiring.taskClient.answerTask(13L, null)).thenReturn(false);

        Response<Boolean> resp = wiring.aiController.answer(13L, null);

        verify(wiring.taskClient).answerTask(eq(13L), isNull());
        assertEquals("0", resp.getCode());
    }
}
