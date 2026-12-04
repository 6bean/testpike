package com.sixbean.testpike.core.apitest.domain.service;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.support.ProjectFixtureRig;
import com.sixbean.testpike.core.apitest.api.dto.ApiCollectionInfo;
import com.sixbean.testpike.core.apitest.api.dto.ApiRequestInfo;
import com.sixbean.testpike.core.apitest.api.dto.ApiRunExchangeView;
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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Exchange detail read path of a single API run: run id → dispatch task
 * (task_type=4, action_json.runId) → step-1 snapshot, exposed as the request /
 * response / assertions triple the run console renders. Real chain, no mocks:
 * the executor registers, claims and submits protocol snapshots exactly as it
 * does in production. A run that never dispatched, or that has no step-1
 * snapshot yet, must refuse with an actionable sentence instead of returning
 * an empty shell.
 */
@SpringBootTest(classes = CoreApplication.class)
class ApiRunExchangeTest {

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
        jdbcTemplate.update("DELETE FROM tp_executor WHERE name LIKE 'ex-exc-%'");
    }

    private ApiRunInfo seedRun(String code, boolean withEnv) {
        long pid = ProjectFixtureRig.createSelfHeal(jdbcTemplate, projectService, 1L,
                trackedProjects, "project-" + code, code);
        ApiCollectionInfo root = apiCollectionService.create(1L,
                new CollectionSaveInput(pid, 0L, "order-domain", null));
        ApiRequestInfo req = apiRequestService.create(1L, new RequestSaveInput(root.id(), "query-orders",
                "GET", "/api/v1/orders", null, null, null,
                "[{\"type\":\"status\",\"expect\":200}]"));
        Long envId = null;
        if (withEnv) {
            envId = jdbcTemplate.queryForObject("INSERT INTO tp_project_env (project_id, name, "
                    + "base_url) VALUES (?, ?, ?) RETURNING id", Long.class,
                    pid, "env-" + code, "http://order-" + code + ".test");
        }
        return apiRunService.create(1L, new RunCreateInput(req.id(), envId));
    }

    private void dispatchWithExchange(ApiRunInfo run, String body) {
        ClaimTaskView view = execTaskService.claim(executorService.register(
                new ExecutorRegisterInput("ex-exc-" + run.id(), null, null, "web", "chromium",
                        2, "v1", 0)));
        assertNotNull(view, "dispatch must be claimable through the shared claim channel");
        List<Map<String, Object>> snapshots = List.of(Map.of(
                "stepNo", 1, "kind", "api-test-run",
                "request", Map.of("method", "GET", "url", "http://order.test/api/v1/orders",
                        "headers", Map.of("authorization", "Bearer sk-live-9f3c2a71")),
                "response", Map.of("status", 200, "url", "http://order.test/api/v1/orders",
                        "headers", Map.of("content-type", "application/json"), "body", body),
                "assertions", List.of(Map.of("type", "status", "expect", 200, "passed", true))));
        execTaskService.submitResult(new ExecResultInput(view.taskId(), view.claimToken(),
                "pass", null, null, List.of(), List.of(), 10, null, null, null, null,
                snapshots, null));
    }

    @Test
    void test_exchange_returns_request_response_and_assertions() {
        ApiRunInfo run = seedRun("EXC1", true);
        dispatchWithExchange(run, "{\"total\":1,\"name\":\"order\"}");

        ApiRunExchangeView view = apiRunService.exchange(run.id());

        assertTrue(view.taskId() > 0, "exchange carries the dispatch task id");
        assertTrue(view.request().contains("/api/v1/orders"), "request view: " + view.request());
        assertTrue(view.request().contains("GET"));
        assertTrue(view.response().contains("\"status\":200"), "response view: " + view.response());
        assertTrue(view.response().contains("total"), "response body is kept: " + view.response());
        assertTrue(view.assertions().contains("status"), "assertion rows: " + view.assertions());
        assertFalse(view.truncated(), "small payload stays untruncated");
        assertTrue(view.rawBytes() > 0, "raw byte count is reported for the size hint");
    }

    @Test
    void test_exchange_never_replays_sensitive_headers_in_clear() {
        ApiRunInfo run = seedRun("EXC2", true);
        dispatchWithExchange(run, "{\"ok\":true}");

        ApiRunExchangeView view = apiRunService.exchange(run.id());

        assertFalse(view.request().contains("sk-live-9f3c2a71"),
                "sensitive header value must stay masked: " + view.request());
    }

    @Test
    void test_exchange_without_dispatch_refuses_with_guidance() {
        ApiRunInfo run = seedRun("EXC3", false);

        ServiceException e = assertThrows(ServiceException.class,
                () -> apiRunService.exchange(run.id()));

        assertEquals(BizErrorCode.VALIDATION_ERROR, e.getCode());
        assertTrue(e.getMessage().contains("没有选择环境档案")
                        || e.getMessage().contains("未派发"),
                "refusal names the missing input: " + e.getMessage());
        assertTrue(e.getMessage().contains("接口测试"), e.getMessage());
    }

    @Test
    void test_exchange_before_executor_result_refuses_with_guidance() {
        ApiRunInfo run = seedRun("EXC4", true);

        ServiceException e = assertThrows(ServiceException.class,
                () -> apiRunService.exchange(run.id()));

        assertEquals(BizErrorCode.VALIDATION_ERROR, e.getCode());
        assertTrue(e.getMessage().contains("交换"),
                "refusal names the exchange detail: " + e.getMessage());
    }

    @Test
    void test_exchange_of_unknown_run_reports_not_found() {
        ServiceException e = assertThrows(ServiceException.class,
                () -> apiRunService.exchange(9999999L));

        assertEquals(BizErrorCode.NOT_FOUND, e.getCode());
    }
}
