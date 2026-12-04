package com.sixbean.testpike.admin.webelement.api.controller;

import com.sixbean.testpike.admin.auth.app.component.LoggedUserFixture;
import com.sixbean.testpike.admin.project.app.component.ProjectAccessGuard;
import com.sixbean.testpike.admin.webelement.api.dto.SurveyBridgeResult;
import com.sixbean.testpike.admin.webelement.api.dto.TriggerSurveyRequest;
import com.sixbean.testpike.admin.webelement.infrastructure.remote.client.CoreWebElementClient;
import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Admin survey bridge contract (WE-S4 segment P4): triggering a page survey is
 * a write — the manage gate on the body's own project must pass BEFORE the
 * core door is reached, and a missing project segment (no lens selection)
 * refuses with the shared invalid-argument posture instead of firing a
 * projectless dispatch.
 */
class WebElementSurveyBridgeTest {

    private final CoreWebElementClient client = mock(CoreWebElementClient.class);
    private final ProjectAccessGuard guard = mock(ProjectAccessGuard.class);
    private final WebElementController controller = new WebElementController(client, guard);

    @AfterEach
    void tearDown() {
        LoggedUserFixture.logout();
    }

    @Test
    void survey_manage_gate_passes_first_then_forwarded_to_core() {
        LoggedUserFixture.loginAsTestLead(7L);
        TriggerSurveyRequest request = new TriggerSurveyRequest(42L,
                "https://shop.example.com/orders", "POST", java.util.Map.of("Accept", "application/json"),
                null, null, "none", null, true);
        when(client.survey(request))
                .thenReturn(new SurveyBridgeResult(555L, "https://shop.example.com/orders", "POST"));

        Response<SurveyBridgeResult> resp = controller.survey(request);

        assertEquals("0", resp.getCode());
        assertEquals(555L, resp.getData().sessionId().longValue());
        assertEquals("POST", resp.getData().method());
        verify(guard).assertCanManage(any(), eq(42L));
        verify(client).survey(request);
    }

    @Test
    void survey_missing_project_slice_refuses_without_touching_core() {
        LoggedUserFixture.loginAsTestLead(7L);
        ServiceException refused = assertThrows(ServiceException.class,
                () -> controller.survey(new TriggerSurveyRequest(null, "https://shop.example.com/orders")));
        assertTrue(refused.getMessage().contains("header"),
                "refusal must point at the header project selector: " + refused.getMessage());
        assertTrue(refused.getMessage().contains("Page Element Library"),
                "refusal must name the page hosting the trigger: " + refused.getMessage());
        assertTrue(refused.getMessage().contains("Survey this page"),
                "refusal must name the trigger button: " + refused.getMessage());
        verify(client, never()).survey(any());
    }
}
