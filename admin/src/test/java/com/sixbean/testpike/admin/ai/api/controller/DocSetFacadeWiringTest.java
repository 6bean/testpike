package com.sixbean.testpike.admin.ai.api.controller;

import com.sixbean.testpike.admin.ai.api.dto.DocSetInfoView;
import com.sixbean.testpike.admin.ai.infrastructure.remote.client.CoreDocSetClient;
import com.sixbean.testpike.admin.auth.api.dto.CurrentUser;
import com.sixbean.testpike.admin.auth.app.component.UserContext;
import com.sixbean.testpike.admin.project.app.component.ProjectAccessGuard;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Pins the admin bridge of the document-set grouping facade: read doors pass
 * the member-view guard, write doors pass the requirement-input write guard,
 * and id-addressed mutations authorise against the project the server row
 * reports (get-first), never against a caller-declared project. The bridge
 * carries the caller's intent to core and re-checks nothing else — every
 * membership/ownership verdict stays in DocSetService (one verdict source).
 */
class DocSetFacadeWiringTest {

    private final CoreDocSetClient client = mock(CoreDocSetClient.class);
    private final ProjectAccessGuard guard = mock(ProjectAccessGuard.class);
    private final DocSetController controller = new DocSetController(client, guard);

    @BeforeEach
    void login() {
        UserContext.set(new CurrentUser(7L, "u", "名", "部", List.of("TEST_LEAD"), 0L, null));
    }

    @AfterEach
    void logout() {
        UserContext.clear();
    }

    private DocSetInfoView setRow(long setId, long projectId) {
        return new DocSetInfoView(setId, projectId, "bundle", null, 2,
                LocalDateTime.now(), LocalDateTime.now(), 0, 0);
    }

    @Test
    void listGuardsWithDeclaredProjectAndForwardsPaging() {
        controller.list(11L, 2, 20);
        verify(guard).assertCanView(org.mockito.ArgumentMatchers.any(CurrentUser.class), eq(11L));
        verify(client).list(11L, 2, 20);
    }

    @Test
    void createPassesDeclaredProjectToWriteGuardAndForwardsNameNote() {
        when(client.create(11L, "Sprint bundle", "why")).thenReturn(setRow(5L, 11L));
        controller.create(11L, "Sprint bundle", "why");
        verify(guard).assertCanWriteRequirement(org.mockito.ArgumentMatchers.any(CurrentUser.class), eq(11L));
        verify(client).create(11L, "Sprint bundle", "why");
    }

    @Test
    void getAuthorsAgainstTheProjectTheRowReports() {
        when(client.get(5L)).thenReturn(setRow(5L, 11L));
        controller.get(5L);
        verify(guard).assertCanView(org.mockito.ArgumentMatchers.any(CurrentUser.class), eq(11L));
    }

    @Test
    void renameDeletesAndAssignUseTheRowProjectForTheWriteGuard() {
        when(client.get(5L)).thenReturn(setRow(5L, 11L));
        controller.rename(5L, "new name", null);
        verify(guard).assertCanWriteRequirement(org.mockito.ArgumentMatchers.any(CurrentUser.class), eq(11L));
        verify(client).rename(5L, "new name", null);

        controller.delete(5L);
        verify(client).delete(5L);

        controller.assign(5L, List.of(7L, 8L));
        verify(client).assign(5L, List.of(7L, 8L));
    }

    @Test
    void assignStopsBeforeTheClientWhenTheGuardRefuses() {
        org.mockito.Mockito.doThrow(new IllegalStateException("not a member"))
                .when(guard).assertCanWriteRequirement(
                        org.mockito.ArgumentMatchers.any(CurrentUser.class), eq(11L));
        when(client.get(5L)).thenReturn(setRow(5L, 11L));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                () -> controller.assign(5L, List.of(7L)));
        verify(client, never()).assign(org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.anyList());
    }

    @Test
    void unassignForwardsTheDeclaredProjectScopeToCore() {
        when(client.unassign(11L, List.of(7L))).thenReturn(Map.of("changed", 1));
        controller.unassign(11L, List.of(7L));
        verify(guard).assertCanWriteRequirement(org.mockito.ArgumentMatchers.any(CurrentUser.class), eq(11L));
        verify(client).unassign(11L, List.of(7L));
    }

    /** Joint-extraction door: same get-first posture as the other mutations,
     *  so the write guard runs against the project the row reports and the
     *  optional model hint rides through untouched. */
    @Test
    void extractAuthorsAgainstTheRowProjectAndForwardsModelHint() {
        when(client.get(5L)).thenReturn(setRow(5L, 11L));
        controller.extract(5L, "gpt-4o");
        verify(guard).assertCanWriteRequirement(org.mockito.ArgumentMatchers.any(CurrentUser.class), eq(11L));
        verify(client).extract(5L, "gpt-4o");
    }

    /** Null model hint stays null on the leg — core keeps its own default,
     *  the bridge must not invent a value the caller never sent. */
    @Test
    void extractForwardsNullModelHintWithoutInventingOne() {
        when(client.get(5L)).thenReturn(setRow(5L, 41L));
        controller.extract(5L, null);
        verify(guard).assertCanWriteRequirement(org.mockito.ArgumentMatchers.any(CurrentUser.class), eq(41L));
        verify(client).extract(5L, null);
    }

    @Test
    void extractStopsBeforeTheClientWhenTheGuardRefuses() {
        org.mockito.Mockito.doThrow(new IllegalStateException("not a member"))
                .when(guard).assertCanWriteRequirement(
                        org.mockito.ArgumentMatchers.any(CurrentUser.class), eq(11L));
        when(client.get(5L)).thenReturn(setRow(5L, 11L));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                () -> controller.extract(5L, null));
        verify(client, never()).extract(org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.any());
    }
}
