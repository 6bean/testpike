package com.sixbean.testpike.admin.webelement.api.controller;

import com.sixbean.testpike.admin.auth.app.component.LoggedUserFixture;
import com.sixbean.testpike.admin.project.app.component.ProjectAccessGuard;
import com.sixbean.testpike.admin.webelement.api.dto.SurveyDraftBridgeResult;
import com.sixbean.testpike.admin.webelement.api.dto.SurveyProbeBridgeResult;
import com.sixbean.testpike.admin.webelement.infrastructure.remote.client.CoreWebElementClient;
import com.sixbean.testpike.common.clientobject.Response;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Admin try-one bridge contract: the door forwards the session id to the core
 * probe exactly once, answers the family the operator sees, and passes the
 * session's own project through the membership gate before any row reaches the
 * browser. A row without a project segment (legacy session) still forwards but
 * skips the membership check instead of refusing a legitimately own session.
 */
class SurveyProbeBridgeTest {

    @RegisterExtension
    final WebElementBridgeScaffold bridge = new WebElementBridgeScaffold();
    private final CoreWebElementClient client = bridge.client;
    private final ProjectAccessGuard guard = bridge.guard;
    private final WebElementController controller = bridge.controller;

    @Test
    void probe_guards_project_then_forwards_session_once() {
        LoggedUserFixture.loginAsTestLead(7L);
        when(client.probeSurveySession(88L)).thenReturn(new SurveyProbeBridgeResult(9L, 88L,
                "POST", "https://shop.example.com/orders", "SUCCESS", 201, 42L,
                "HTTP 201", true, 1,
                "probe.guidance.auth_expired", "expired login retried once", true));

        Response<SurveyProbeBridgeResult> resp = controller.probeSurveySession(88L);

        assertEquals("0", resp.getCode());
        assertEquals(88L, resp.getData().sessionId());
        assertEquals("POST", resp.getData().method());
        assertEquals(201, resp.getData().statusCode());
        assertTrue(resp.getData().authHeaderApplied());
        assertEquals(1, resp.getData().maskedEntries());
        assertEquals("probe.guidance.auth_expired", resp.getData().guidanceKey());
        assertEquals("expired login retried once", resp.getData().guidance());
        assertTrue(resp.getData().authRetried());
        verify(guard).assertCanView(any(), eq(9L));
        verify(client).probeSurveySession(88L);
    }

    @Test
    void probe_without_project_segment_forwards_and_skips_guard() {
        LoggedUserFixture.loginAsTestLead(7L);
        when(client.probeSurveySession(88L)).thenReturn(new SurveyProbeBridgeResult(null, 88L,
                "GET", "https://shop.example.com/", "SUCCESS", 200, 15L,
                "HTTP 200", false, 0,
                "probe.guidance.accepted", "accepted", false));

        Response<SurveyProbeBridgeResult> resp = controller.probeSurveySession(88L);

        assertEquals(0, resp.getData().maskedEntries());
        assertEquals("probe.guidance.accepted", resp.getData().guidanceKey());
        assertEquals("accepted", resp.getData().guidance());
        assertFalse(resp.getData().authRetried());
        verify(guard, never()).assertCanView(any(), anyLong());
        verify(client).probeSurveySession(88L);
    }

    @Test
    void draft_guards_project_then_forwards_the_observed_answer_once() {
        LoggedUserFixture.loginAsTestLead(7L);
        when(client.surveyDraft(88L, 500)).thenReturn(new SurveyDraftBridgeResult(9L, 88L, 901L,
                "POST", "https://shop.example.com/orders"));

        Response<SurveyDraftBridgeResult> resp = controller.surveyDraft(88L, 500);

        assertEquals("0", resp.getCode());
        assertEquals(901L, resp.getData().draftId());
        assertEquals("POST", resp.getData().method());
        assertEquals("https://shop.example.com/orders", resp.getData().url());
        verify(guard).assertCanView(any(), eq(9L));
        verify(client).surveyDraft(88L, 500);
    }

    @Test
    void draft_without_project_segment_forwards_and_skips_guard() {
        LoggedUserFixture.loginAsTestLead(7L);
        when(client.surveyDraft(88L, 0)).thenReturn(new SurveyDraftBridgeResult(null, 88L, 902L,
                "GET", "https://shop.example.com/"));

        Response<SurveyDraftBridgeResult> resp = controller.surveyDraft(88L, 0);

        assertEquals(902L, resp.getData().draftId());
        verify(guard, never()).assertCanView(any(), anyLong());
        verify(client).surveyDraft(88L, 0);
    }
}
