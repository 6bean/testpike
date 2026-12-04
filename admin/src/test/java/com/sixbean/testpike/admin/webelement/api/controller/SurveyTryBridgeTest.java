package com.sixbean.testpike.admin.webelement.api.controller;

import com.sixbean.testpike.admin.ai.api.dto.AiTaskRunView;
import com.sixbean.testpike.admin.auth.app.component.LoggedUserFixture;
import com.sixbean.testpike.admin.project.api.dto.TrailFullTextView;
import com.sixbean.testpike.admin.project.api.dto.TrailRevealView;
import com.sixbean.testpike.admin.webelement.api.dto.SurveyEventsPage;
import com.sixbean.testpike.admin.webelement.api.dto.SurveyTryBridgeResult;
import com.sixbean.testpike.admin.webelement.api.dto.TriggerSurveyTryRequest;
import com.sixbean.testpike.admin.webelement.infrastructure.remote.client.CoreWebElementClient;
import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Admin bridge contract of the pre-dispatch test doors: the write door requires
 * the caller's own project segment and passes the manage gate before core is
 * reached; every read door (cursor window, run history, reveal, full text)
 * passes the membership gate on the caller's project before any row reaches the
 * browser.
 */
class SurveyTryBridgeTest {

    @RegisterExtension
    final WebElementBridgeScaffold bridge = new WebElementBridgeScaffold();
    private final CoreWebElementClient client = bridge.client;
    private final WebElementController controller = bridge.controller;

    private static TriggerSurveyTryRequest request(Long projectId) {
        return new TriggerSurveyTryRequest(projectId, "https://shop.example.com/orders",
                "POST", Map.of("X-Trace", "abc"), "{\"caseId\":7}",
                null, "none", null, false);
    }

    @Test
    void tryDoorGuardsManageThenForwardsOnce() {
        LoggedUserFixture.loginAsTestLead(7L);
        when(client.surveyTry(any())).thenReturn(new SurveyTryBridgeResult("run-1", 9L,
                "POST", "https://shop.example.com/orders"));

        Response<SurveyTryBridgeResult> resp = controller.surveyTry(request(9L));

        assertEquals("0", resp.getCode());
        assertEquals("run-1", resp.getData().runToken());
        assertEquals("POST", resp.getData().method());
        verify(bridge.guard).assertCanManage(any(), eq(9L));
        verify(client).surveyTry(any());
    }

    @Test
    void tryDoorWithoutProjectRefusesBeforeCore() {
        LoggedUserFixture.loginAsTestLead(7L);

        assertThrows(ServiceException.class, () -> controller.surveyTry(request(null)));

        verify(client, never()).surveyTry(any());
        verify(bridge.guard, never()).assertCanManage(any(), anyLong());
    }

    @Test
    void cursorWindowGuardsViewThenForwardsTheWindow() {
        LoggedUserFixture.loginAsTestLead(7L);
        when(client.surveyTryProcessEvents("run-1", 9L, 5L, 50))
                .thenReturn(new SurveyEventsPage(9L, List.of()));

        Response<SurveyEventsPage> resp = controller.surveyTryProcessEvents("run-1", 9L, 5L, 50);

        assertEquals(9L, resp.getData().projectId());
        verify(bridge.guard).assertCanView(any(), eq(9L));
        verify(client).surveyTryProcessEvents("run-1", 9L, 5L, 50);
    }

    @Test
    void runHistoryAndAuditedDoorsGuardViewOnTheSameSegment() {
        LoggedUserFixture.loginAsTestLead(7L);
        when(client.surveyTryRuns(9L, 20))
                .thenReturn(List.of(new AiTaskRunView("run-1", 6L, false, "t0", "t1")));
        when(client.surveyTryRevealField(9L, 31L, "request:authorization"))
                .thenReturn(new TrailRevealView("request:authorization", List.of("Bearer x")));
        when(client.surveyTryFullText(9L, 31L, 0, null))
                .thenReturn(new TrailFullTextView("full", 0, 4, false));

        assertEquals(1, controller.surveyTryRuns(9L, 20).getData().size());
        assertEquals(1, controller.surveyTryReveal(31L, 9L, "request:authorization")
                .getData().values().size());
        assertEquals("full", controller.surveyTryFull(31L, 9L, 0, null).getData().text());
        verify(bridge.guard, org.mockito.Mockito.times(3)).assertCanView(any(), eq(9L));
    }
}
