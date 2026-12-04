package com.sixbean.testpike.admin.apitest.api.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.admin.apitest.api.dto.ApiRunExchangeView;
import com.sixbean.testpike.admin.apitest.api.dto.RunView;
import com.sixbean.testpike.admin.apitest.app.component.ApiTestAccessResolver;
import com.sixbean.testpike.admin.apitest.infrastructure.remote.client.CoreApiRunClient;
import com.sixbean.testpike.admin.auth.api.dto.CurrentUser;
import com.sixbean.testpike.admin.project.app.component.ProjectAccessGuard;
import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Admin bridge contract for the run exchange detail endpoint. Assertion
 * surface:
 * ① the view guard resolves the project from the run row and runs before the
 * exchange hop — a non-member never reaches core;
 * ② the payload (request / response / assertions / truncation flags) passes
 * through untouched, so the drawer shows exactly what was recorded;
 * ③ the DTO mirror field names match core's wire shape — drift would silently
 * drop payload blocks during deserialization;
 * ④ core's "snapshot unavailable" refusal text survives the bridge verbatim.
 */
class ApiRunExchangeBridgeTest {

    private final CoreApiRunClient client = mock(CoreApiRunClient.class);
    private final ApiTestAccessResolver accessResolver = mock(ApiTestAccessResolver.class);
    private final ProjectAccessGuard guard = mock(ProjectAccessGuard.class);
    private final ApiRunController controller = new ApiRunController(client, accessResolver, guard);

    @AfterEach
    void clearUser() {
        ApiRunBridgeTestSupport.clearUser();
    }

    @Test
    void exchange_guards_project_from_run_row_then_returns_recorded_payload() {
        ApiRunBridgeTestSupport.login();
        when(client.getRun(21L)).thenReturn(ApiRunBridgeTestSupport.run(21L, 5L));
        when(accessResolver.projectIdOfRequest(5L)).thenReturn(11L);
        when(client.exchangeRun(21L)).thenReturn(new ApiRunExchangeView(31L,
                "{\"method\":\"GET\",\"url\":\"https://a/x\",\"headers\":{\"Authorization\":\"Bear****\"}}",
                "{\"status\":200,\"body\":\"{}\"}", "[]", true, 40960L));

        Response<ApiRunExchangeView> resp = controller.exchange(21L);

        verify(guard).assertCanView(any(CurrentUser.class), eq(11L));
        assertEquals(31L, resp.getData().taskId());
        assertEquals(Boolean.TRUE, resp.getData().truncated());
        assertEquals(40960L, resp.getData().rawBytes());
        assertEquals("[]", resp.getData().assertions());
    }

    @Test
    void exchange_nonmember_is_refused_and_core_exchange_is_never_called() {
        ApiRunBridgeTestSupport.login();
        when(client.getRun(21L)).thenReturn(ApiRunBridgeTestSupport.run(21L, 5L));
        when(accessResolver.projectIdOfRequest(5L)).thenReturn(99L);
        doThrow(new ServiceException("无权限", BizErrorCode.FORBIDDEN))
                .when(guard).assertCanView(any(CurrentUser.class), eq(99L));

        assertThrows(ServiceException.class, () -> controller.exchange(21L));
        verify(client, never()).exchangeRun(21L);
    }

    @Test
    void exchange_core_refusal_text_passes_through_verbatim() {
        ApiRunBridgeTestSupport.login();
        when(client.getRun(21L)).thenReturn(ApiRunBridgeTestSupport.run(21L, 5L));
        when(accessResolver.projectIdOfRequest(5L)).thenReturn(11L);
        when(client.exchangeRun(21L)).thenThrow(new ServiceException(
                "这次运行没有执行器回传的交换快照", BizErrorCode.VALIDATION_ERROR));

        ServiceException ex = assertThrows(ServiceException.class, () -> controller.exchange(21L));
        assertEquals(BizErrorCode.VALIDATION_ERROR, ex.getCode().intValue());
        assertEquals("这次运行没有执行器回传的交换快照", ex.getMessage());
    }

    @Test
    void exchange_dto_mirror_field_names_lock_to_core_wire_shape() throws Exception {
        String wire = """
                {"taskId":31,"request":"{}","response":"{}","assertions":"[]",
                 "truncated":false,"rawBytes":12}
                """;
        ApiRunExchangeView view = new ObjectMapper().readValue(wire, ApiRunExchangeView.class);
        assertEquals(31L, view.taskId());
        assertEquals(12L, view.rawBytes());

        List<String> names = Arrays.stream(
                ApiRunExchangeView.class.getRecordComponents()).map(RecordComponent::getName).toList();
        assertEquals(List.of("taskId", "request", "response", "assertions",
                "truncated", "rawBytes"), names, "ApiRunExchangeView shape drift vs core wire");
    }
}
