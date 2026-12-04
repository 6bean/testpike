package com.sixbean.testpike.admin.appauto.api.controller;

import com.sixbean.testpike.admin.appauto.api.dto.AppautoStepSuggestionView;
import com.sixbean.testpike.admin.appauto.infrastructure.remote.client.CoreAppautoClient;
import com.sixbean.testpike.admin.project.app.component.ProjectAccessGuard;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;


class AppautoStepHealingBridgeTest {

    private final CoreAppautoClient client = mock(CoreAppautoClient.class);
    private final ProjectAccessGuard guard = mock(ProjectAccessGuard.class);
    private final AppautoStepHealingController controller =
            new AppautoStepHealingController(client, guard);

    private AppautoStepSuggestionView suggestion(long id, long projectId) {
        return new AppautoStepSuggestionView(id, projectId, 42L, 900L,
                2, 2, "login|button|text=login", "vision", "app.tap",
                "{\"contentDesc\":\"login\"}", "view-tree diff: control id changed",
                180, 640, 1, null, "2026-10-02 03:00:00");
    }

    @Test
    void list_forwardsParamsAndChecksViewGate() {
        when(client.listStepSuggestions(7L, 42L, 1, 50))
                .thenReturn(List.of(suggestion(1L, 7L)));
        List<AppautoStepSuggestionView> got = controller.list(7L, 42L, 1, 50).getData();
        assertEquals(1, got.size());
        assertEquals("vision", got.get(0).source(), "response fields pass through untouched");
        verify(guard).assertCanView(any(), eq(7L));
        verify(client).listStepSuggestions(7L, 42L, 1, 50);
    }

    @Test
    void list_forwardsNullStatusFilterToCore() {
        controller.list(7L, 42L, null, 100);
        verify(client).listStepSuggestions(7L, 42L, null, 100);
    }

    @Test
    void adopt_checksWriteGatesAndForwardsVersion() {
        when(client.findStepSuggestion(9L)).thenReturn(suggestion(9L, 7L));
        when(client.adoptStepSuggestion(9L, 3)).thenReturn(suggestion(9L, 7L));

        controller.adopt(9L, 3);

        verify(guard).assertCanManage(any(), eq(7L));
        verify(guard).assertCanWriteCase(any(), eq(7L));
        verify(client).adoptStepSuggestion(9L, 3);
    }

    @Test
    void reject_checksWriteGateWithoutClientProject() {
        when(client.findStepSuggestion(9L)).thenReturn(suggestion(9L, 7L));

        controller.reject(9L);

        verify(guard).assertCanWriteCase(any(), eq(7L));
        verify(client).rejectStepSuggestion(9L);
    }

    @Test
    void adopt_switchClosed403_propagatesUnchanged() {
        when(client.findStepSuggestion(9L)).thenReturn(suggestion(9L, 7L));
        when(client.adoptStepSuggestion(9L, 3)).thenThrow(new ServiceException(
                "Step-healing adoption is closed (current=off): AI candidate fixes cannot be written into case scripts; "
                        + "to approve manually open System Settings, App Automation and enable ai.appauto.step-healing",
                BizErrorCode.FORBIDDEN));

        ServiceException ex = assertThrows(ServiceException.class,
                () -> controller.adopt(9L, 3));
        assertTrue(ex.getMessage().contains("System Settings"), "core key-location guidance must not be rewritten or swallowed");
    }

    @Test
    void adopt_staleVersion409_propagatesRetrySemantics() {
        when(client.findStepSuggestion(9L)).thenReturn(suggestion(9L, 7L));
        when(client.adoptStepSuggestion(9L, 1)).thenThrow(new ServiceException(
                "the script changed under you, refresh and retry (current version 4)", BizErrorCode.VERSION_CONFLICT));

        ServiceException ex = assertThrows(ServiceException.class,
                () -> controller.adopt(9L, 1));
        assertTrue(ex.getMessage().contains("current version 4"), "retry guidance stays single-sourced in core, admin adds no second copy");
    }

    @Test
    void reject_missingSuggestion404_skipsViewGate() {
        when(client.findStepSuggestion(404L)).thenThrow(new ServiceException(
                "healing suggestion not found (id=404)", BizErrorCode.NOT_FOUND));

        assertThrows(ServiceException.class, () -> controller.reject(404L));
        verify(guard, never()).assertCanView(any(), any(Long.class));
    }
}
