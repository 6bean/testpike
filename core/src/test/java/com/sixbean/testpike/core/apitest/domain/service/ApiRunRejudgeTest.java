package com.sixbean.testpike.core.apitest.domain.service;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.support.ProjectFixtureRig;
import com.sixbean.testpike.core.apitest.api.dto.ApiCollectionInfo;
import com.sixbean.testpike.core.apitest.api.dto.ApiRequestInfo;
import com.sixbean.testpike.core.apitest.api.dto.ApiRunInfo;
import com.sixbean.testpike.core.apitest.api.dto.CollectionSaveInput;
import com.sixbean.testpike.core.apitest.api.dto.RequestSaveInput;
import com.sixbean.testpike.core.apitest.api.dto.RunCreateInput;
import com.sixbean.testpike.core.executor.api.dto.ClaimTaskView;
import com.sixbean.testpike.core.executor.api.dto.ExecResultInput;
import com.sixbean.testpike.core.executor.api.dto.ExecutorRegisterInput;
import com.sixbean.testpike.core.executor.domain.service.ExecTaskService;
import com.sixbean.testpike.core.executor.domain.service.ExecutorService;
import com.sixbean.testpike.core.project.domain.service.ProjectService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Offline re-judge of edited assertion rows: the response a run recorded is
 * frozen into a judge-only task envelope, so the verdict rules stay in the
 * executor and nothing is sent to the target again. Real chain, no mocks — the
 * executor registers, claims and submits snapshots exactly as the Python worker
 * does; the re-judge hop is then claimed back through the same queue.
 */
@SpringBootTest(classes = CoreApplication.class)
class ApiRunRejudgeTest {

    @Autowired
    private ApiRunService apiRunService;

    @Autowired
    private ApiRequestService apiRequestService;

    @Autowired
    private ApiCollectionService apiCollectionService;

    @Autowired
    private ExecTaskService execTaskService;

    @Autowired
    private ExecutorService executorService;

    @Autowired
    private ProjectService projectService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final List<Long> trackedProjects = new java.util.concurrent.CopyOnWriteArrayList<>();

    @BeforeEach
    @AfterEach
    void cleanTables() {
        ProjectFixtureRig.sweep(jdbcTemplate, trackedProjects);
        jdbcTemplate.update("DELETE FROM tp_executor WHERE name LIKE 'ex-rjd-%'");
    }

    private ApiRunInfo seedRun(String code) {
        long pid = ProjectFixtureRig.createSelfHeal(jdbcTemplate, projectService, 1L,
                trackedProjects, "project-" + code, code);
        ApiCollectionInfo root = apiCollectionService.create(1L,
                new CollectionSaveInput(pid, 0L, "judge-domain", null));
        ApiRequestInfo req = apiRequestService.create(1L, new RequestSaveInput(root.id(), "judge-orders",
                "GET", "/api/v1/orders", null, null, null,
                "[{\"type\":\"status\",\"expect\":200}]"));
        Long envId = jdbcTemplate.queryForObject("INSERT INTO tp_project_env (project_id, name, "
                + "base_url) VALUES (?, ?, ?) RETURNING id", Long.class,
                pid, "env-" + code, "http://judge-" + code + ".test");
        return apiRunService.create(1L, new RunCreateInput(req.id(), envId));
    }

    private ClaimTaskView claimAs(String name) {
        ClaimTaskView view = execTaskService.claim(executorService.register(
                new ExecutorRegisterInput(name, null, null, "web", "chromium",
                        2, "v1", 0)));
        assertNotNull(view, "dispatch must be claimable through the shared claim channel");
        return view;
    }

    private void dispatchWithSnapshot(ApiRunInfo run, String body) {
        ClaimTaskView view = claimAs("ex-rjd-" + run.id());
        List<Map<String, Object>> snapshots = List.of(Map.of(
                "stepNo", 1, "kind", "api-test-run",
                "request", Map.of("method", "GET", "url", "http://judge.test/api/v1/orders",
                        "headers", Map.of("authorization", "Bearer ***")),
                "response", Map.of("status", 200, "url", "http://judge.test/api/v1/orders",
                        "headers", Map.of("content-type", "application/json"), "body", body),
                "assertions", List.of(Map.of("type", "status", "expect", 200, "passed", true))));
        execTaskService.submitResult(new ExecResultInput(view.taskId(), view.claimToken(),
                "pass", null, null, List.of(), List.of(), 10, null, null, null, null,
                snapshots, null));
    }

    @Test
    void test_rejudge_queues_judge_only_task_with_recorded_response() {
        ApiRunInfo source = seedRun("RJD1");
        dispatchWithSnapshot(source, "{\"code\":\"0\",\"data\":{\"items\":[1,2,3]}}");

        String rows = "[{\"type\":\"body\",\"path\":\"$.code\",\"op\":\"exact\",\"expect\":\"9\"}]";
        ApiRunInfo rejudged = apiRunService.rejudge(1L, source.id(), rows);

        assertNotEquals(source.id(), rejudged.id(), "re-judge records its own run row");
        assertEquals("rejudge", rejudged.source());
        assertEquals(source.requestId(), rejudged.requestId());
        assertEquals(source.envId(), rejudged.envId());
        assertEquals(0, rejudged.status(), "the hop starts queued");
        assertEquals("", rejudged.errorMsg(), "a dispatched hop carries no fake reason");

        ClaimTaskView hop = claimAs("ex-rjd-hop-" + rejudged.id());
        assertTrue(hop.actionJson().contains("\"judgeOnly\""),
                "the queued envelope carries the judge-only spec: " + hop.actionJson());
        assertTrue(hop.actionJson().contains("\"runId\":" + rejudged.id()),
                "result write-back anchors on the new run: " + hop.actionJson());
        assertTrue(hop.actionJson().contains("\"status\":200"),
                "the recorded status rides the spec: " + hop.actionJson());
        assertTrue(hop.actionJson().contains("$.code"),
                "the submitted rows ride the spec: " + hop.actionJson());
        assertTrue(hop.actionJson().contains("content-type"),
                "the recorded headers ride the spec: " + hop.actionJson());
    }

    @Test
    void test_rejudge_without_snapshot_refuses_with_guidance() {
        ApiRunInfo source = seedRun("RJD2");

        ServiceException e = assertThrows(ServiceException.class,
                () -> apiRunService.rejudge(1L, source.id(), "[]"));

        assertEquals(BizErrorCode.VALIDATION_ERROR, e.getCode());
        assertTrue(e.getMessage().contains("复算"), "refusal names the action: " + e.getMessage());
        assertTrue(e.getMessage().contains("接口测试"), "refusal names the page: " + e.getMessage());
        assertTrue(e.getMessage().contains(String.valueOf(source.id())),
                "refusal echoes the run id: " + e.getMessage());
    }

    @Test
    void test_rejudge_rejects_payload_that_is_not_an_array() {
        ApiRunInfo source = seedRun("RJD3");
        dispatchWithSnapshot(source, "{\"code\":\"0\"}");

        ServiceException e = assertThrows(ServiceException.class,
                () -> apiRunService.rejudge(1L, source.id(), "{\"type\":\"status\"}"));

        assertEquals(BizErrorCode.VALIDATION_ERROR, e.getCode());
        assertTrue(e.getMessage().contains("数组"), "refusal names the expected shape: " + e.getMessage());
        assertTrue(e.getMessage().contains("复算断言"), "refusal names the button: " + e.getMessage());
    }

    @Test
    void test_rejudge_of_unknown_run_reports_not_found() {
        ServiceException e = assertThrows(ServiceException.class,
                () -> apiRunService.rejudge(1L, 9999999L, "[]"));

        assertEquals(BizErrorCode.NOT_FOUND, e.getCode());
    }
}
