package com.sixbean.testpike.admin.explore.api.controller;

import com.sixbean.testpike.admin.auth.api.dto.CurrentUser;
import com.sixbean.testpike.admin.auth.app.component.UserContext;
import com.sixbean.testpike.admin.explore.api.dto.ExploreSessionView;
import com.sixbean.testpike.admin.explore.api.dto.RoamAnomalyRowView;
import com.sixbean.testpike.admin.explore.api.dto.RoamAnomalyListView;
import com.sixbean.testpike.admin.explore.api.dto.RoamClosePanelView;
import com.sixbean.testpike.admin.explore.api.dto.RoamRunInfoView;
import com.sixbean.testpike.admin.explore.infrastructure.remote.client.ExploreCoreClient;
import com.sixbean.testpike.admin.project.app.component.ProjectAccessGuard;
import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Roam close-list bridge contract: the admin doors are
 * keyed by the explore session id, and every write forwards a run id that
 * this layer resolved server-side from the roam ledger row — a caller never
 * states its own run or project attribution. The panel door answers an
 * honest empty shape (not an error) for sessions that never became a roam
 * run, so the close list can render "no anomalies yet" without a red toast.
 * <p>ExploreCoreClient / ProjectAccessGuard are integration-boundary doubles
 * mirroring ExploreProcessEventsBridgeTest; the real admin-core-DB chain is
 * covered by the E2E scenario shipped with the front-end changes.
 */
class RoamCloseBridgeTest {

    private static final long SESSION_ID = 8802L;
    private static final long PROJECT_ID = 42L;
    private static final long RUN_ID = 555L;

    private final ExploreCoreClient client = mock(ExploreCoreClient.class);
    private final ProjectAccessGuard guard = mock(ProjectAccessGuard.class);
    private final ExploreController controller = new ExploreController(client, guard);

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    private static void login(long userId, String... roles) {
        UserContext.set(new CurrentUser(userId, "u" + userId, "U", "测试人", List.of(roles),
                System.currentTimeMillis() + 3600_000, null));
    }

    private ExploreSessionView sessionRow() {
        return new ExploreSessionView(SESSION_ID, PROJECT_ID, "整站测绘：商品中心",
                "http://localhost:5173/products", 1, 3, 2, 42L, null, 1L, "{}");
    }

    private RoamRunInfoView runRow() {
        return new RoamRunInfoView(RUN_ID, PROJECT_ID, "整站测绘：商品中心",
                "http://localhost:5173/products", "FINISHED");
    }

    @Test
    void closePanelMergesRunAttributionAndAnomalyRows() {
        when(client.get(SESSION_ID)).thenReturn(sessionRow());
        when(client.roamRunOfSession(SESSION_ID)).thenReturn(runRow());
        List<RoamAnomalyRowView> rows = List.of(
                new RoamAnomalyRowView(61L, "console_error", "http://localhost:5173/products",
                        "OPEN", "TypeError: undefined", "2026-11-28T05:00:00"));
        when(client.roamAnomalies(RUN_ID)).thenReturn(new RoamAnomalyListView(rows, rows.size(), 200));

        Response<RoamClosePanelView> answer = controller.roamPanel(SESSION_ID);

        verify(guard).assertCanView(any(), eq(PROJECT_ID));
        assertNotNull(answer.getData().run(), "有台账行时面板必须带运行归属");
        assertEquals(RUN_ID, answer.getData().run().runId());
        assertEquals(rows, answer.getData().anomalies(), "异常行原样透传，桥层不改写状态");
    }

    @Test
    void panelWithoutRoamRunRowIsAnHonestEmptyNotAnError() {
        when(client.get(SESSION_ID)).thenReturn(sessionRow());
        when(client.roamRunOfSession(SESSION_ID)).thenReturn(null);

        Response<RoamClosePanelView> answer = controller.roamPanel(SESSION_ID);

        assertNull(answer.getData().run(), "非漫游会话返回空面板而非报错");
        assertTrue(answer.getData().anomalies().isEmpty());
        verify(client, never()).roamAnomalies(anyLong());
    }

    @Test
    void panelRefusedForNonMemberBeforeAnyRoamRead() {
        when(client.get(SESSION_ID)).thenReturn(sessionRow());
        doThrow(new ServiceException("无权查看该项目", BizErrorCode.FORBIDDEN))
                .when(guard).assertCanView(any(), anyLong());

        assertThrows(ServiceException.class, () -> controller.roamPanel(SESSION_ID));
        verify(client, never()).roamRunOfSession(anyLong());
    }

    @Test
    void defectDraftsForwardTheResolvedRunIdAndOperator() {
        login(9L, "TESTER");
        when(client.get(SESSION_ID)).thenReturn(sessionRow());
        when(guard.memberRole(any(), eq(PROJECT_ID))).thenReturn(1);
        when(client.roamRunOfSession(SESSION_ID)).thenReturn(runRow());
        when(client.raiseRoamDefectDrafts(RUN_ID, 9L)).thenReturn(2);

        Response<Integer> answer = controller.roamDefectDrafts(SESSION_ID);

        assertEquals(2, answer.getData(), "回执=本轮生成的草案数");
        verify(client).raiseRoamDefectDrafts(RUN_ID, 9L);
    }

    @Test
    void defectDraftsRefusedWhenSessionHasNoRoamRun() {
        login(9L, "TESTER");
        when(client.get(SESSION_ID)).thenReturn(sessionRow());
        when(guard.memberRole(any(), eq(PROJECT_ID))).thenReturn(2);
        when(client.roamRunOfSession(SESSION_ID)).thenReturn(null);

        ServiceException refused = assertThrows(ServiceException.class,
                () -> controller.roamDefectDrafts(SESSION_ID));
        assertTrue(refused.getMessage().contains(String.valueOf(SESSION_ID)),
                "拒件必须点名是哪条会话");
        assertTrue(refused.getMessage().contains("Autonomous Exploration"),
                "the refusal must name the entry page");
        verify(client, never()).raiseRoamDefectDrafts(anyLong(), anyLong());
    }

    @Test
    void toCaseForwardsResolvedRunAnomalyAndOperator() {
        login(9L, "TESTER");
        when(client.get(SESSION_ID)).thenReturn(sessionRow());
        when(guard.memberRole(any(), eq(PROJECT_ID))).thenReturn(2);
        when(client.roamRunOfSession(SESSION_ID)).thenReturn(runRow());
        when(client.roamAnomalyToCase(RUN_ID, 61L, 9L)).thenReturn(7771L);

        Response<Long> answer = controller.roamAnomalyToCase(SESSION_ID, 61L);

        assertEquals(7771L, answer.getData());
        verify(client).roamAnomalyToCase(RUN_ID, 61L, 9L);
    }

    @Test
    void writeDoorsNeedProjectLeadOrTesterAndNeverReachCore() {
        login(9L);
        when(client.get(SESSION_ID)).thenReturn(sessionRow());
        when(guard.memberRole(any(), eq(PROJECT_ID))).thenReturn(1);

        assertThrows(ServiceException.class, () -> controller.roamDefectDrafts(SESSION_ID));
        assertThrows(ServiceException.class, () -> controller.roamAnomalyToCase(SESSION_ID, 61L));
        verify(client, never()).roamRunOfSession(anyLong());
    }
}
