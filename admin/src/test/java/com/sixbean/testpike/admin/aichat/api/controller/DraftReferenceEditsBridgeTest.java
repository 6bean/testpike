package com.sixbean.testpike.admin.aichat.api.controller;

import com.sixbean.testpike.admin.aichat.api.dto.ReferenceConfirmationForm;
import com.sixbean.testpike.admin.aichat.api.dto.ReferenceEditsRequest;
import com.sixbean.testpike.admin.aichat.infrastructure.remote.client.CoreAiChatClient;
import com.sixbean.testpike.admin.auth.api.dto.CurrentUser;
import com.sixbean.testpike.admin.auth.app.component.UserContext;
import com.sixbean.testpike.admin.project.app.component.ProjectAccessGuard;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Card-side reference-edit door bridge (admin PATCH
 * /api/v1/ai/chat/drafts/{id}/reference-edits). The admin side stays thin by
 * rule: pin the login identity exactly like the checked-subset door, then
 * forward ids and candidate forms — the canonical forms are validated against
 * the server-side snapshot single-sourced in core, so the bridge must not
 * grow a second checker. An absent body is a no-op edit forwarded as two
 * empty lists; the change count answers straight through. The
 * CoreAiChatClient stand-in is L2 bridge isolation only (same precedent
 * family as the group-scope bridge); the real admin-to-core hop is exercised
 * by the core-side door spectra.
 */
class DraftReferenceEditsBridgeTest {

    private final CoreAiChatClient client = mock(CoreAiChatClient.class);
    private final ProjectAccessGuard guard = mock(ProjectAccessGuard.class);
    private final AiChatDraftController controller = new AiChatDraftController(client, guard);

    @BeforeEach
    void login() {
        UserContext.set(new CurrentUser(42L, "tester", "Tester", "QA",
                List.of("USER"), System.currentTimeMillis() / 1000 + 3600, null));
    }

    @AfterEach
    void logout() {
        UserContext.clear();
    }

    @Test
    void referenceEdits_pinsIdentityAndForwardsIdsAndForms() {
        when(client.updateReferenceEdits(eq(9L), eq(42L), eq(List.of("h1")),
                eq(List.of(new ReferenceConfirmationForm("alpha", "{{ENV:app.host}}")))))
                .thenReturn(2);

        var result = controller.referenceEdits(9L, new ReferenceEditsRequest(
                List.of("h1"),
                List.of(new ReferenceConfirmationForm("alpha", "{{ENV:app.host}}"))));

        assertEquals(2, result.getData());
        verify(client).updateReferenceEdits(9L, 42L, List.of("h1"),
                List.of(new ReferenceConfirmationForm("alpha", "{{ENV:app.host}}")));
    }

    @Test
    void referenceEdits_withoutBody_forwardsEmptyLists() {
        when(client.updateReferenceEdits(9L, 42L, List.of(), List.of())).thenReturn(0);

        var result = controller.referenceEdits(9L, null);

        assertEquals(0, result.getData());
        verify(client).updateReferenceEdits(9L, 42L, List.of(), List.of());
    }
}
