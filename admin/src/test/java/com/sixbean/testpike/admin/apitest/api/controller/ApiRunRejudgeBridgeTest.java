package com.sixbean.testpike.admin.apitest.api.controller;

import com.sixbean.testpike.admin.apitest.api.dto.RejudgeRunRequest;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Admin bridge contract for the offline re-judge endpoint.
 * <p>Assertion surface:
 * ① the write guard runs on the project of the source run, resolved from the run
 *    ledger row before the hop — a non-member never reaches core;
 * ② the submitted assertion payload is forwarded verbatim (no admin-side parse,
 *    so the single judgment source stays in the executor);
 * ③ a core refusal (payload shape / missing snapshot) passes through unchanged.
 * <p>Client/guard stubs = bridge-contract L2 isolation; the real admin→core
 * chain is covered by the closing package.
 */
class ApiRunRejudgeBridgeTest {

    private final CoreApiRunClient client = mock(CoreApiRunClient.class);
    private final ApiTestAccessResolver accessResolver = mock(ApiTestAccessResolver.class);
    private final ProjectAccessGuard guard = mock(ProjectAccessGuard.class);
    private final ApiRunController controller = new ApiRunController(client, accessResolver, guard);

    @AfterEach
    void clearUser() {
        ApiRunBridgeTestSupport.clearUser();
    }

    @Test
    void rejudge_guards_the_source_run_project_before_the_hop() {
        ApiRunBridgeTestSupport.login();
        when(client.getRun(31L)).thenReturn(ApiRunBridgeTestSupport.run(31L, 5L));
        when(accessResolver.projectIdOfRequest(5L)).thenReturn(9L);
        when(client.rejudgeRun(31L, "[{\"path\":\"$.code\"}]"))
                .thenReturn(new RunView(77L, 5L, 2L, 0, null, "[]", "", "", "rejudge"));

        Response<RunView> resp = controller.rejudge(31L,
                new RejudgeRunRequest("[{\"path\":\"$.code\"}]"));

        verify(guard).assertCanWriteCase(any(CurrentUser.class), eq(9L));
        verify(client).rejudgeRun(31L, "[{\"path\":\"$.code\"}]");
        assertEquals("rejudge", resp.getData().source());
        assertEquals(77L, resp.getData().id());
    }

    @Test
    void rejudge_denied_by_guard_never_reaches_core() {
        ApiRunBridgeTestSupport.login();
        when(client.getRun(32L)).thenReturn(ApiRunBridgeTestSupport.run(32L, 5L));
        when(accessResolver.projectIdOfRequest(5L)).thenReturn(9L);
        org.mockito.Mockito.doThrow(new ServiceException("denied", BizErrorCode.FORBIDDEN))
                .when(guard).assertCanWriteCase(any(CurrentUser.class), eq(9L));

        assertThrows(ServiceException.class,
                () -> controller.rejudge(32L, new RejudgeRunRequest("[]")));
        verify(client, never()).rejudgeRun(org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.any());
    }

    @Test
    void rejudge_forwards_null_payload_so_core_answers_its_named_refusal() {
        ApiRunBridgeTestSupport.login();
        when(client.getRun(33L)).thenReturn(ApiRunBridgeTestSupport.run(33L, 5L));
        when(accessResolver.projectIdOfRequest(5L)).thenReturn(9L);
        when(client.rejudgeRun(33L, null)).thenThrow(
                new ServiceException("refusal text", BizErrorCode.VALIDATION_ERROR));

        ServiceException ex = assertThrows(ServiceException.class,
                () -> controller.rejudge(33L, null));

        assertEquals(BizErrorCode.VALIDATION_ERROR, ex.getCode().intValue());
        assertEquals("refusal text", ex.getMessage(),
                "core refusal text must survive the bridge verbatim");
        verify(client).rejudgeRun(33L, null);
    }

    @Test
    void request_record_mirrors_the_core_wire_field_name() {
        RecordComponent[] components = RejudgeRunRequest.class.getRecordComponents();
        assertTrue(Arrays.stream(components).anyMatch(c -> c.getName().equals("assertionsJson")),
                "wire field must stay assertionsJson — a rename silently drops the payload");
        RejudgeRunRequest empty = new RejudgeRunRequest(null);
        assertNull(empty.assertionsJson());
    }
}
