package com.sixbean.testpike.admin.executor.api.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.admin.auth.api.dto.CurrentUser;
import com.sixbean.testpike.admin.auth.app.component.UserContext;
import com.sixbean.testpike.admin.executor.api.dto.AssertPerturbSummaryView;
import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Bridge contract for the per-case assertion-kill-rate read face used by
 * the case detail and coverage pages (kill-rate display segment).
 *
 * <p>Pinned behaviours: project access guard runs before the remote read;
 * an empty case-id selection short-circuits with zero outbound calls; the
 * zero-applied row keeps a null kill rate so the UI shows the honest
 * "not probed" state instead of a misleading 0%.
 */
class AssertPerturbBridgeTest {

    private final ExecutorBridgeHarness harness = ExecutorBridgeHarness.create();

    @AfterEach
    void clearUser() {
        ExecutorBridgeHarness.clearUser();
    }

    @Test
    void 判权先于远程读且按项目切片返回聚合行() {
        UserContext.set(new CurrentUser(7L, "u", "名", "部", List.of("TEST_LEAD"), 0L, null));
        when(harness.coreExecClient().assertPerturbSummaries(List.of(11L, 12L))).thenReturn(List.of(
                new AssertPerturbSummaryView(11L, 4, 3, 1),
                new AssertPerturbSummaryView(12L, 0, 0, 0)));

        Response<List<AssertPerturbSummaryView>> resp =
                harness.controller().assertPerturbSummaries(42L, List.of(11L, 12L));

        assertEquals("0", resp.getCode());
        verify(harness.guard()).assertCanView(any(CurrentUser.class), eq(42L));
        assertEquals(2, resp.getData().size());
        AssertPerturbSummaryView probed = resp.getData().get(0);
        assertEquals(11L, probed.caseId());
        assertEquals(0.75, probed.killRate(), 1e-9, "杀断率=killed/applied 单源派生");
        AssertPerturbSummaryView unpinned = resp.getData().get(1);
        assertNull(unpinned.killRate(), "零施加样本必须留空而非 0%");
    }

    @Test
    void 空选择短路零外呼() {
        UserContext.set(new CurrentUser(7L, "u", "名", "部", List.of("TEST_LEAD"), 0L, null));

        Response<List<AssertPerturbSummaryView>> resp =
                harness.controller().assertPerturbSummaries(42L, List.of());

        assertEquals("0", resp.getCode());
        assertTrue(resp.getData().isEmpty());
        verify(harness.guard()).assertCanView(any(CurrentUser.class), eq(42L));
        verify(harness.coreExecClient(), never()).assertPerturbSummaries(anyList());
    }

    @Test
    void 越权项目直读被拒且不触远程() {
        UserContext.set(new CurrentUser(7L, "u", "名", "部", List.of("TEST_LEAD"), 0L, null));
        doThrow(new ServiceException("无权访问该项目", 40301))
                .when(harness.guard()).assertCanView(any(CurrentUser.class), eq(99L));

        assertThrows(ServiceException.class,
                () -> harness.controller().assertPerturbSummaries(99L, List.of(11L)));
        verify(harness.coreExecClient(), never()).assertPerturbSummaries(anyList());
    }


    @Test
    void summaryJsonCarriesTheDerivedKillRateField() throws Exception {
        // The case-detail and coverage faces read the JSON field directly, so
        // the derived accessor must serialize (record components alone would
        // drop it and the rate chip would never render).
        ObjectMapper mapper = new ObjectMapper();
        String json = mapper.writeValueAsString(new AssertPerturbSummaryView(7L, 2, 2, 0));
        assertTrue(json.contains("\"killRate\":1.0"), json);
        String unprobed = mapper.writeValueAsString(new AssertPerturbSummaryView(7L, 0, 0, 0));
        assertTrue(unprobed.contains("\"killRate\":null"), unprobed);
    }
}
