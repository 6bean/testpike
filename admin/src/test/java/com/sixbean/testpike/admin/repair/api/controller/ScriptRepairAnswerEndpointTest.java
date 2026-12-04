package com.sixbean.testpike.admin.repair.api.controller;

import com.sixbean.testpike.admin.auth.api.dto.CurrentUser;
import com.sixbean.testpike.admin.auth.app.component.UserContext;
import com.sixbean.testpike.admin.cases.app.component.CaseProjectResolver;
import com.sixbean.testpike.admin.project.app.component.ProjectAccessGuard;
import com.sixbean.testpike.admin.repair.api.dto.RepairAnswerRequest;
import com.sixbean.testpike.admin.repair.infrastructure.remote.client.ScriptRepairClient;
import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Answer endpoint of the repair question card: the write permission comes from
 * the case's project, and the operator is always the logged-in user — the
 * request body cannot name somebody else.
 */
class ScriptRepairAnswerEndpointTest {

    private final ScriptRepairClient client = mock(ScriptRepairClient.class);
    private final ProjectAccessGuard guard = mock(ProjectAccessGuard.class);
    private final CaseProjectResolver caseProjectResolver = mock(CaseProjectResolver.class);
    private final ScriptRepairController controller =
            new ScriptRepairController(client, guard, caseProjectResolver);

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    private static void login(long userId, List<String> roles) {
        UserContext.set(new CurrentUser(userId, "u" + userId, "U", "Tester",
                roles, System.currentTimeMillis() + 3600_000, null));
    }

    @Test
    void memberAnswerPassesThroughWithTheCaseProjectWriteGate() {
        login(7L, List.of("TESTER"));
        when(caseProjectResolver.resolveProjectId(9L)).thenReturn(3L);
        when(client.answer(9L, "Repair one more round")).thenReturn(true);

        Response<Boolean> resp = controller.answer(
                new RepairAnswerRequest(9L, "Repair one more round"));

        assertEquals("0", resp.getCode());
        assertEquals(Boolean.TRUE, resp.getData());
        ArgumentCaptor<CurrentUser> user = ArgumentCaptor.forClass(CurrentUser.class);
        verify(guard).assertCanWriteCase(user.capture(), eq(3L));
        assertEquals(7L, user.getValue().userId(),
                "the gate runs as the logged-in operator");
        verify(client).answer(9L, "Repair one more round");
    }

    @Test
    void missingCaseIsRefusedBeforeAnyWrite() {
        login(7L, List.of("TESTER"));

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> controller.answer(new RepairAnswerRequest(null, "x")));

        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
        assertTrue(refusal.getMessage().contains("case detail page"),
                "refusal names where a repair question card is opened: " + refusal.getMessage());
        verifyNoInteractions(client, guard, caseProjectResolver);
    }

    @Test
    void projectResolveFailurePassesThroughUntouched() {
        login(7L, List.of("TESTER"));
        when(caseProjectResolver.resolveProjectId(anyLong()))
                .thenThrow(new ServiceException("case not found", BizErrorCode.NOT_FOUND));

        assertThrows(ServiceException.class,
                () -> controller.answer(new RepairAnswerRequest(9L, "x")));

        verifyNoInteractions(client);
        verify(guard, org.mockito.Mockito.never()).assertCanWriteCase(any(), anyLong());
    }
}
