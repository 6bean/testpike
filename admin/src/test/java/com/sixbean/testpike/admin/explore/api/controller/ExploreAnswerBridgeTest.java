package com.sixbean.testpike.admin.explore.api.controller;

import com.sixbean.testpike.admin.auth.api.dto.CurrentUser;
import com.sixbean.testpike.admin.auth.app.component.UserContext;
import com.sixbean.testpike.admin.explore.api.dto.ExploreAnswerAckView;
import com.sixbean.testpike.admin.explore.api.dto.ExploreAnswerInput;
import com.sixbean.testpike.admin.explore.api.dto.ExploreSessionView;
import com.sixbean.testpike.admin.explore.infrastructure.remote.client.ExploreCoreClient;
import com.sixbean.testpike.admin.project.app.component.ProjectAccessGuard;
import com.sixbean.testpike.admin.project.infrastructure.remote.client.CoreProjectClient;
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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Operator answer door of the exploration detail page: the public route must
 * resolve the owning project from the session row, guard membership before
 * forwarding, and hand the operator id to core so the resumed round is
 * attributable. A replay acknowledgement (dispatched=false) is a success, not
 * an error: the card seals on the first press.
 */
class ExploreAnswerBridgeTest {

    private final ExploreCoreClient client = mock(ExploreCoreClient.class);
    private final CoreProjectClient projectClient = mock(CoreProjectClient.class);
    private final ProjectAccessGuard guard = new ProjectAccessGuard(projectClient);
    private final ExploreController controller = new ExploreController(client, guard);

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    private static void login(long userId, String... roles) {
        UserContext.set(new CurrentUser(userId, "u" + userId, "U", "tester", List.of(roles),
                System.currentTimeMillis() + 3600_000, null));
    }

    private static ExploreSessionView parkedSession() {
        return new ExploreSessionView(21L, 7L, "goal", "http://localhost:5173", 6, 3, 5,
                10L, null, 7L, "{}", null, null, null);
    }

    @Test
    void answerIsForwardedWithOperatorAndAck() {
        login(7L, "TESTER");
        when(projectClient.memberRole(7L, 7L)).thenReturn(1);
        when(client.get(21L)).thenReturn(parkedSession());
        when(client.submitAnswer(eq(21L), any(), eq(7L)))
                .thenReturn(new ExploreAnswerAckView(parkedSession(), true));

        Response<ExploreAnswerAckView> resp = controller.submitAnswer(21L,
                new ExploreAnswerInput("choose the login form option", "username", 0));

        assertEquals("0", resp.getCode());
        assertTrue(resp.getData().dispatched());
        ArgumentCaptor<ExploreAnswerInput> cap = ArgumentCaptor.forClass(ExploreAnswerInput.class);
        verify(client).submitAnswer(eq(21L), cap.capture(), eq(7L));
        assertEquals("choose the login form option", cap.getValue().answer());
        assertEquals("username", cap.getValue().slot());
        assertEquals(0, cap.getValue().optionIndex());
    }

    @Test
    void nonMemberIsRefusedBeforeAnyForward() {
        login(9L, "TESTER");
        when(client.get(21L)).thenReturn(parkedSession());
        when(projectClient.memberRole(9L, 7L)).thenReturn(0);

        ServiceException ex = assertThrows(ServiceException.class,
                () -> controller.submitAnswer(21L, new ExploreAnswerInput("x", null, null)));

        assertEquals(BizErrorCode.FORBIDDEN, ex.getCode());
        verify(client, never()).submitAnswer(anyLong(), any(), anyLong());
    }
}
