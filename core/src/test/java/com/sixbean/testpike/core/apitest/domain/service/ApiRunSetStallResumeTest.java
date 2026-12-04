package com.sixbean.testpike.core.apitest.domain.service;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.apitest.api.dto.ApiCollectionInfo;
import com.sixbean.testpike.core.apitest.api.dto.ApiRunSetInfo;
import com.sixbean.testpike.core.apitest.api.dto.CollectionSaveInput;
import com.sixbean.testpike.core.apitest.api.dto.RequestSaveInput;
import com.sixbean.testpike.core.apitest.api.dto.RunSetCreateInput;
import com.sixbean.testpike.core.apitest.domain.component.ApiRunRefusals;
import com.sixbean.testpike.core.apitest.domain.component.ApiRunSetStallResumer;
import com.sixbean.testpike.core.project.api.dto.ProjectCreateInput;
import com.sixbean.testpike.core.project.domain.service.ProjectService;
import com.sixbean.testpike.core.support.SharedDbFixtureSweep;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Resume-scan tests for collection runs — real dev DB, real dispatch chain, no
 * mocks (strict testing standard).
 *
 * <p>Three spectra. (1) A hop waiting for an executor is re-dispatched by one
 * resume round once the fleet is back, and the wait reason is cleared so the
 * detail page never shows a stale cause on a running hop. (2) A hop whose
 * dispatch failed is re-driven the same way. (3) Reasons that cannot clear by
 * themselves (a ledger opened without an environment) are never picked up by the
 * scan — no busy-work rounds and no fabricated progress.
 */
@SpringBootTest(classes = CoreApplication.class)
class ApiRunSetStallResumeTest {

    @Autowired
    private ApiRunSetService apiRunSetService;

    @Autowired
    private ApiRunSetStallResumer apiRunSetStallResumer;

    @Autowired
    private ApiRequestService apiRequestService;

    @Autowired
    private ApiCollectionService apiCollectionService;

    @Autowired
    private ProjectService projectService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final List<Long> projectIds = new java.util.concurrent.CopyOnWriteArrayList<>();

    @BeforeEach
    @AfterEach
    void sweepFixtures() {
        SharedDbFixtureSweep.byProjectList(jdbcTemplate, projectIds);
        SharedDbFixtureSweep.executorsByNamePrefixes(jdbcTemplate, "ex-rsm");
    }

    /** Two-hop chain: login extracts token, order consumes it. */
    private Seed seedChain(String code) {
        SharedDbFixtureSweep.byProject(jdbcTemplate,
                SharedDbFixtureSweep.projectIdByCode(jdbcTemplate, code));
        long projectId = projectService.create(1L,
                new ProjectCreateInput("项目" + code, code, "zh-CN", "P1", null));
        projectIds.add(projectId);
        ApiCollectionInfo collection = apiCollectionService.create(1L,
                new CollectionSaveInput(projectId, 0L, "订单域", null));
        apiRequestService.create(1L, new RequestSaveInput(collection.id(), "登录", "GET", "/api/login",
                null, null, null,
                "[{\"type\":\"extract\",\"saveAs\":\"token\",\"path\":\"$.data.token\"}]"));
        apiRequestService.create(1L, new RequestSaveInput(collection.id(), "查订单", "GET",
                "/api/order/{{VAR:token}}", null, null, null,
                "[{\"type\":\"status\",\"expect\":200}]"));
        long envId = jdbcTemplate.queryForObject("INSERT INTO tp_project_env (project_id, name, "
                + "base_url) VALUES (?, ?, ?) RETURNING id", Long.class,
                projectId, "env-" + code, "http://stall-" + code + ".test");
        SharedDbFixtureSweep.seedCapableExecutor(jdbcTemplate, "ex-rsm");
        ApiRunSetInfo set = apiRunSetService.create(1L,
                new RunSetCreateInput(collection.id(), envId, "待续跑" + code, "STOP_ON_ASSERT_FAIL"));
        return new Seed(set.id(), apiRunSetService.childRunIds(set.id()));
    }

    /** Put the first hop back to the state a held-back dispatch leaves behind. */
    private void resetFirstHopToPending(long runId, String reason) {
        jdbcTemplate.update("UPDATE tp_apitest_run SET status = 0, dispatched_at = NULL, "
                + "error_msg = ? WHERE id = ?", reason == null ? "" : reason, runId);
    }

    private String errorMsgOf(long runId) {
        return jdbcTemplate.queryForObject("SELECT error_msg FROM tp_apitest_run WHERE id = ?",
                String.class, runId);
    }

    private Object dispatchedAtOf(long runId) {
        return jdbcTemplate.queryForObject("SELECT dispatched_at FROM tp_apitest_run WHERE id = ?",
                Object.class, runId);
    }

    @Test
    void resumeRoundRedrivesAHopWaitingForAnExecutor() {
        Seed seed = seedChain("stall1");
        long firstHop = seed.childRunIds().get(0);
        resetFirstHopToPending(firstHop, ApiRunRefusals.executorWaitAtDispatch(1));

        int resumed = apiRunSetStallResumer.resumeClearableStalls();

        assertTrue(resumed >= 1, "the fleet is online again: the stalled set must be re-driven");
        assertNotNull(dispatchedAtOf(firstHop), "the stalled hop is dispatched by the resume round");
        assertTrue(errorMsgOf(firstHop) == null || errorMsgOf(firstHop).isBlank(),
                "a dispatched hop must not keep the stale wait reason");
    }

    @Test
    void resumeRoundRedrivesAHopWhoseDispatchFailed() {
        Seed seed = seedChain("stall2");
        long firstHop = seed.childRunIds().get(0);
        resetFirstHopToPending(firstHop,
                ApiRunRefusals.dispatchFailed(1, firstHop, "connection reset"));

        int resumed = apiRunSetStallResumer.resumeClearableStalls();

        assertTrue(resumed >= 1, "the cause is gone: the failed hop must be re-driven");
        assertNotNull(dispatchedAtOf(firstHop));
        assertTrue(errorMsgOf(firstHop) == null || errorMsgOf(firstHop).isBlank());
    }

    @Test
    void resumeRoundNeverTouchesReasonsThatCannotClearByThemselves() {
        Seed seed = seedChain("stall3");
        long firstHop = seed.childRunIds().get(0);
        String reason = ApiRunRefusals.envMissingAtAdvance();
        resetFirstHopToPending(firstHop, reason);

        apiRunSetStallResumer.resumeClearableStalls();

        assertNull(dispatchedAtOf(firstHop),
                "a ledger without an environment can never make progress: the scan must skip it");
        assertEquals(reason, errorMsgOf(firstHop), "the honest reason stays on the row untouched");
    }

    private record Seed(long setId, List<Long> childRunIds) {
    }
}
