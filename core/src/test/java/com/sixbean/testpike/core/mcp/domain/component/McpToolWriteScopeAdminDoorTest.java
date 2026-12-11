package com.sixbean.testpike.core.mcp.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.apiaccess.domain.component.ApiAccessRowOwnership;
import com.sixbean.testpike.core.apiaccess.domain.component.RowProjectLookup;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The report scope admin door delegates to the single row-ownership verdict and never
 * to a second rule: non-admin global/program drafts are refused with a stable key
 * before any grant, while admin verdicts and project scopes pass through untouched.
 */
class McpToolWriteScopeAdminDoorTest {

    private final ApiAccessRowOwnership ownership = mock(ApiAccessRowOwnership.class);
    private final McpToolWriteScopeAdminDoor door = new McpToolWriteScopeAdminDoor(ownership);

    @Test
    void globalScopeDraftIsRefusedForNonAdminWithStableKey() {
        when(ownership.membershipProblem(eq(RowProjectLookup.ADMIN_ONLY_ROW), any()))
                .thenReturn("admin-only row refusal");

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> door.assertDraftAllowed(2, 9L));

        assertEquals("mcp.confirm.report_scope_admin_only", refusal.getMessageKey());
    }

    @Test
    void programScopeSharesTheSameVerdictSource() {
        when(ownership.membershipProblem(eq(RowProjectLookup.ADMIN_ONLY_ROW), any()))
                .thenReturn("admin-only row refusal");

        assertThrows(ServiceException.class, () -> door.assertDraftAllowed(3, 9L));
    }

    @Test
    void adminVerdictPassesGlobalAndProgramDrafts() {
        when(ownership.membershipProblem(any(), any())).thenReturn(null);

        assertDoesNotThrow(() -> door.assertDraftAllowed(2, 9L));
        assertDoesNotThrow(() -> door.assertDraftAllowed(3, 9L));
    }

    @Test
    void projectScopeNeverConsultsTheAdminVerdict() {
        door.assertDraftAllowed(1, 9L);
        door.assertDraftAllowed(null, 9L);

        verify(ownership, never()).membershipProblem(any(), any());
    }
}
