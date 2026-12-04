package com.sixbean.testpike.admin.webelement.api.controller;

import com.sixbean.testpike.admin.auth.app.component.LoggedUserFixture;
import com.sixbean.testpike.admin.project.app.component.ProjectAccessGuard;
import com.sixbean.testpike.admin.webelement.api.dto.LocateRunBridgeResult;
import com.sixbean.testpike.admin.webelement.api.dto.LocateTestAnchor;
import com.sixbean.testpike.admin.webelement.api.dto.TriggerLocateTestRequest;
import com.sixbean.testpike.admin.webelement.api.dto.WebElementLedgerView;
import com.sixbean.testpike.admin.webelement.infrastructure.remote.client.CoreWebElementClient;
import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Admin locate-test bridge contract: the door resolves the element's own
 * project from the ledger row (a project claimed by the caller is never
 * trusted), requires the manage role there, and forwards the run exactly once.
 * The edited anchors travel untouched — order and every field survive the
 * bridge, because re-ordering would silently change what the page is tried
 * against. An unknown element refuses before anything is filed.
 */
class WebElementLocateBridgeTest {

    @RegisterExtension
    final WebElementBridgeScaffold bridge = new WebElementBridgeScaffold();
    private final CoreWebElementClient client = bridge.client;
    private final ProjectAccessGuard guard = bridge.guard;
    private final WebElementController controller = bridge.controller;

    @Test
    void testLocate_guards_the_elements_own_project_then_forwards_once() {
        LoggedUserFixture.loginAsTestLead(7L);
        when(client.get(21L)).thenReturn(row(7L));
        TriggerLocateTestRequest request = new TriggerLocateTestRequest(21L,
                "https://shop.example.com/login", null, "shop-admin");
        when(client.testLocate(request)).thenReturn(new LocateRunBridgeResult(7L, 21L, 901L,
                "run-901", "https://shop.example.com/login", 3, 1));

        Response<LocateRunBridgeResult> resp = controller.testLocate(request);

        assertEquals("0", resp.getCode());
        assertEquals(21L, resp.getData().elementId());
        assertEquals(901L, resp.getData().execTaskId());
        assertEquals("run-901", resp.getData().runToken());
        assertEquals(3, resp.getData().anchorsTried());
        assertEquals(1, resp.getData().anchorsDropped());
        verify(guard).assertCanManage(any(), eq(7L));
        verify(client).testLocate(request);
    }

    @Test
    void testLocate_forwards_the_edited_anchors_untouched() {
        LoggedUserFixture.loginAsTestLead(7L);
        when(client.get(21L)).thenReturn(row(7L));
        List<LocateTestAnchor> anchors = List.of(
                new LocateTestAnchor("css", "#submit", "strong", "primary"),
                new LocateTestAnchor("text", "Sign in", "medium", null));
        TriggerLocateTestRequest request = new TriggerLocateTestRequest(21L,
                "https://shop.example.com/login", anchors, "");
        when(client.testLocate(any())).thenReturn(new LocateRunBridgeResult(7L, 21L, 902L,
                "run-902", "https://shop.example.com/login", 2, 0));

        controller.testLocate(request);

        ArgumentCaptor<TriggerLocateTestRequest> sent =
                ArgumentCaptor.forClass(TriggerLocateTestRequest.class);
        verify(client).testLocate(sent.capture());
        assertEquals(2, sent.getValue().anchors().size());
        assertEquals("css", sent.getValue().anchors().get(0).type());
        assertEquals("#submit", sent.getValue().anchors().get(0).value());
        assertEquals("strong", sent.getValue().anchors().get(0).strength());
        assertEquals("primary", sent.getValue().anchors().get(0).note());
        assertEquals("text", sent.getValue().anchors().get(1).type());
        assertEquals("Sign in", sent.getValue().anchors().get(1).value());
    }

    @Test
    void testLocate_without_a_registered_element_refuses_before_any_forward() {
        LoggedUserFixture.loginAsTestLead(7L);
        TriggerLocateTestRequest request = new TriggerLocateTestRequest(0L,
                "https://shop.example.com/login", null, null);

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> controller.testLocate(request));

        assertEquals("admin.locateNeedsElement", refusal.getMessageKey());
        verify(client, never()).testLocate(any());
        verify(guard, never()).assertCanManage(any(), anyLong());
    }

    private static WebElementLedgerView row(Long projectId) {
        return new WebElementLedgerView(21L, projectId, "Login button",
                "https://shop.example.com/login", List.of(), 0, 0.8, 0L, 0L, 3, null, null);
    }
}
