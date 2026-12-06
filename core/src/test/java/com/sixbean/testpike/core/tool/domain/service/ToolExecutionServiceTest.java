package com.sixbean.testpike.core.tool.domain.service;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.genkit.GenKit;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.common.domain.component.DigestHex;
import com.sixbean.testpike.core.config.domain.component.ConfigCacheHolder;
import com.sixbean.testpike.core.tool.api.dto.ToolConfirmTicket;
import com.sixbean.testpike.core.tool.api.dto.ToolCreateInput;
import com.sixbean.testpike.core.tool.api.dto.ToolInfo;
import com.sixbean.testpike.core.tool.api.dto.ToolTestRunResult;
import com.sixbean.testpike.core.executor.api.dto.ClaimTaskView;
import com.sixbean.testpike.core.executor.api.dto.ExecResultInput;
import com.sixbean.testpike.core.executor.api.dto.ExecutorRegisterInput;
import com.sixbean.testpike.core.executor.domain.service.ExecTaskService;
import com.sixbean.testpike.core.executor.domain.service.ExecutorService;
import com.sixbean.testpike.core.mcp.api.dto.McpServerCreateInput;
import com.sixbean.testpike.core.mcp.domain.component.MockMcpServerFixture;
import com.sixbean.testpike.core.mcp.domain.service.McpServerService;
import com.sixbean.testpike.core.support.SharedDbFixtureSweep;
import com.sixbean.testpike.core.support.ToolSuiteSupport;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;


@SpringBootTest(classes = CoreApplication.class)
class ToolExecutionServiceTest {

    private static final String INPUT_JSON = "{\"q\":\"hello\"}";
    
    private static final String AUTH_REF_KEY = "tool.auth-" + "ref." + "t87";

    @Autowired
    private ToolExecutionService toolExecutionService;

    @Autowired
    private ToolService toolService;

    @Autowired
    private ConfigCacheHolder configCacheHolder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ExecTaskService execTaskService;

    @Autowired
    private ExecutorService executorService;

    private HttpServer server;
    
    private volatile String lastAuthHeader;
    private volatile String lastBody;

    
    private ToolSuiteSupport support;
    
    private final List<Long> executorIds = new ArrayList<>();
    
    private final List<Long> mcpServerIds = new ArrayList<>();
    
    private long execTaskFloor;

    
    private static final String[] FIXTURE_EXECUTOR_NAMES = {
        "ex-tool-run", "ex-tool-fail", "ex-tool-hang",
    };

    /**
 * Fixed tool names this suite creates through the direct service path
 * (no run-token). A crashed round leaves them on the shared dev
 * database, and the name-uniqueness rule then rejects the re-created
 * already pre-clears. Every entry here is suite-owned (the factory
 * baseline carries none of these names), so equality deletion before
 * the suite opens cannot touch shipped rows.
 */
    private static final String[] FIXTURE_TOOL_NAMES = {
        "取数HTTP", "慢工具", "HTML目标", "大响应", "炸目标", "失联目标", "带鉴权",
        "系统级OCR岗", "系统级走私岗", "无锚载具岗", "AI取数", "将下架", "只读带token",
        "规范文档", "桥工具", "越权执行", "草稿工具", "AI规范文档", "写门草稿",
        "沙箱取数", "无人值守", "炸脚本", "挂死脚本", "执行类复校",
        "身份防伪项目", "身份防伪操作者", "身份可信值", "项目行岗",
        "写门签发", "写门裸调", "写门放行", "写门伪造",
        "MD5摘要", "身份证生成", "坏函数", "缺函数", "编码工具",
    };

    @BeforeEach
    void openFixture() {
        support = ToolSuiteSupport.beginSuite(jdbcTemplate, List.of());
        execTaskFloor = SharedDbFixtureSweep.maxId(jdbcTemplate, "tp_exec_task");
        SharedDbFixtureSweep.byIdTree(jdbcTemplate, "tp_executor",
                jdbcTemplate.queryForList("SELECT id FROM tp_executor WHERE name IN ("
                        + quotedNames(FIXTURE_EXECUTOR_NAMES) + ")", Long.class));
        // Same crash-residue guard for the tool lane: stale fixed-name rows
        // make the name-uniqueness rule reject the re-created fixture
        // deleteTools takes the invocation/notification/child walk with it.
        SharedDbFixtureSweep.deleteTools(jdbcTemplate,
                jdbcTemplate.queryForList("SELECT id FROM tp_tool WHERE name IN ("
                        + quotedNames(FIXTURE_TOOL_NAMES) + ")", Long.class));
    }

    @AfterEach
    void sweepFixtureRows() {
        SharedDbFixtureSweep.deleteSince(jdbcTemplate, "tp_exec_task", execTaskFloor);
        SharedDbFixtureSweep.byIdTree(jdbcTemplate, "tp_executor", executorIds);
        executorIds.clear();
        SharedDbFixtureSweep.byIdTree(jdbcTemplate, "tp_mcp_server", mcpServerIds);
        mcpServerIds.clear();
        support.sweepNewTools();
        support.sweep();
        // stage 1: test-band membership rows (user_id 900000+) and the
        // auth-ref config keys keep their existing targeted deletes.
        jdbcTemplate.update("DELETE FROM tp_user_project WHERE user_id >= 900000");
        jdbcTemplate.update("DELETE FROM tp_sys_config WHERE config_key LIKE 'tool.auth-ref.%'");
        configCacheHolder.remove(AUTH_REF_KEY);
    }

    private static String quotedNames(String... names) {
        StringBuilder sb = new StringBuilder();
        for (String n : names) {
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append('\'').append(n).append('\'');
        }
        return sb.toString();
    }

    @BeforeEach
    void startFakeTarget() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.start();
    }

    @AfterEach
    void stopFakeTarget() {
        if (server != null) {
            server.stop(0);
        }
    }

    // ---- helpers ----

    private String targetUrl(String path) {
        return "http://127.0.0.1:" + server.getAddress().getPort() + path;
    }

    
    private void respond(String path, int status, String contentType, byte[] body, long sleepMs) {
        server.createContext(path, exchange -> {
            try {
                if (sleepMs > 0) {
                    Thread.sleep(sleepMs);
                }
                lastAuthHeader = exchange.getRequestHeaders().getFirst("Authorization");
                lastBody = readAll(exchange.getRequestBody());
                if (body != null && body.length > 0) {
                    exchange.getResponseHeaders().add("Content-Type", contentType);
                    exchange.sendResponseHeaders(status, body.length);
                    try (OutputStream out = exchange.getResponseBody()) {
                        out.write(body);
                    }
                } else {
                    exchange.sendResponseHeaders(status, -1);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                exchange.close();
            }
        });
    }

    private static byte[] utf8(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    private static String readAll(InputStream in) {
        try {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            in.transferTo(buf);
            return buf.toString(StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    
    private ToolInfo publishedHttpTool(String name, String execSpecJson, Integer timeoutMs) {
        ToolInfo created = toolService.create(1L, new ToolCreateInput(null, name, 2, "取数",
                null, null, null, null, null, 1, execSpecJson, timeoutMs, null));
        ToolInfo submitted = toolService.submit(1L, created.id(), created.version());
        return toolService.approve(2L, submitted.id(), submitted.version());
    }

    private ToolTestRunResult run(ToolInfo tool, String input) {
        return toolExecutionService.testRun(1L, tool.id(), input);
    }

    
    private record TraceRow(String caller, Long actorId, Long toolId, String toolName,
                            int success, Long durationMs, String error, String digestHash,
                            Timestamp createdAt, Long serverId, Long taskId, Integer masked) {
    }

    private TraceRow onlyTrace(long toolId) {
        return jdbcTemplate.query("SELECT caller, actor_id, tool_id, tool_name, success, "
                        + "duration_ms, error, digest_hash, created_at, server_id, task_id, masked "
                        + "FROM tp_tool_invocation WHERE tool_id = ?",
                (rs, i) -> new TraceRow(rs.getString("caller"), rs.getObject("actor_id", Long.class),
                        rs.getLong("tool_id"), rs.getString("tool_name"), rs.getInt("success"),
                        rs.getObject("duration_ms", Long.class), rs.getString("error"),
                        rs.getString("digest_hash"), rs.getTimestamp("created_at"),
                        rs.getObject("server_id", Long.class),
                        rs.getObject("task_id", Long.class),
                        rs.getObject("masked", Integer.class)),
                toolId)
                .stream().findFirst().orElseThrow(() -> new AssertionError("trace row missing (tool_id=" + toolId + ")"));
    }

    private long auditCount(long toolId, LocalDateTime since) {
        return auditCount(toolId, "test-run", since);
    }

    
    private long auditCount(long toolId, String action, LocalDateTime since) {
        Long n = jdbcTemplate.queryForObject("SELECT count(*) FROM tp_audit_log "
                + "WHERE object_type = 'tool' AND action = ? "
                + "AND object_id = ? AND created_at >= ?", Long.class,
                action,
                String.valueOf(toolId),
                Timestamp.valueOf(since));
        return n == null ? 0 : n;
    }


    @Test
    void httpTrialSucceedsAndTracesCallerUserColumnsAuditOnce() {
        respond("/ok", 200, "application/json", utf8("{\"answer\":42}"), 0);
        ToolInfo tool = publishedHttpTool("取数HTTP",
                "{\"url\":\"" + targetUrl("/ok") + "\"}", 5000);

        LocalDateTime since = LocalDateTime.now().minusSeconds(5);
        ToolTestRunResult result = run(tool, INPUT_JSON);

        assertTrue(result.success(), result.errorMessage());
        assertEquals(tool.id(), result.toolId());
        assertEquals("取数HTTP", result.toolName());
        assertTrue(result.output().contains("\"answer\":42"), result.output());
        assertNull(result.errorCategory());
        assertNotNull(result.durationMs());

        TraceRow trace = onlyTrace(tool.id());
        assertEquals("user", trace.caller());
        assertEquals(1L, trace.actorId());
        assertEquals("取数HTTP", trace.toolName());
        assertEquals(1, trace.success());
        assertNotNull(trace.durationMs());
        assertNull(trace.error());
        assertEquals(DigestHex.sha256(INPUT_JSON), trace.digestHash());
        assertNotNull(trace.createdAt());
        assertEquals(INPUT_JSON, lastBody);
        assertEquals(1, auditCount(tool.id(), since));
    }


    @Test
    void httpTargetHangsTimesOutWithBudgetErrorAndFailedTrace() {
        respond("/hang", 200, "application/json", utf8("{}"), 3000);
        ToolInfo tool = publishedHttpTool("慢工具", "{\"url\":\"" + targetUrl("/hang") + "\"}", 300);

        LocalDateTime since = LocalDateTime.now().minusSeconds(5);
        ToolTestRunResult result = run(tool, INPUT_JSON);

        assertFalse(result.success());
        assertEquals("timeout", result.errorCategory());
        assertEquals(BizErrorCode.AI_TIMEOUT, result.errorCode());
        assertTrue(result.errorMessage().contains("超时"), result.errorMessage());
        assertTrue(result.errorMessage().contains("300"), result.errorMessage());

        TraceRow trace = onlyTrace(tool.id());
        assertEquals(0, trace.success());
        assertTrue(trace.error().contains("超时"), trace.error());
        assertEquals(1, auditCount(tool.id(), since));
    }


    @Test
    void httpNonJsonBodyKeptRawAndTruncatedInTrace() {
        respond("/html", 200, "text/html", utf8("<html>网关报错页</html>"), 0);
        ToolInfo tool = publishedHttpTool("HTML目标", "{\"url\":\"" + targetUrl("/html") + "\"}", 5000);

        ToolTestRunResult result = run(tool, INPUT_JSON);

        assertFalse(result.success());
        assertEquals("format", result.errorCategory());
        assertTrue(result.errorMessage().contains("不是 JSON"), result.errorMessage());
        TraceRow trace = onlyTrace(tool.id());
        assertEquals(0, trace.success());
        assertTrue(trace.error().contains("网关报错页"), trace.error());
    }


    @Test
    void httpResponseOverOneMegabyteTruncatedWithSizeCap() {
        String big = "x".repeat(2 * 1024 * 1024);
        respond("/big", 200, "application/json", utf8("{\"d\":\"" + big + "\"}"), 0);
        ToolInfo tool = publishedHttpTool("大响应", "{\"url\":\"" + targetUrl("/big") + "\"}", 10000);

        ToolTestRunResult result = run(tool, INPUT_JSON);

        assertTrue(result.success(), result.errorMessage());
        assertTrue(result.output().length() <= 1024 * 1024 + 64,
                "not truncated: " + result.output().length());
        assertTrue(result.output().endsWith("…[响应超 1MB，已截断]"), result.output());
    }


    @Test
    void httpTargetReturns500FailsWithHttpCategoryNoThrow() {
        respond("/err", 500, "application/json", utf8("{\"e\":\"boom\"}"), 0);
        ToolInfo tool = publishedHttpTool("炸目标", "{\"url\":\"" + targetUrl("/err") + "\"}", 5000);

        ToolTestRunResult result = run(tool, INPUT_JSON);

        assertFalse(result.success());
        assertEquals("http", result.errorCategory());
        assertTrue(result.errorMessage().contains("HTTP 500"), result.errorMessage());
        assertEquals(0, onlyTrace(tool.id()).success());
    }


    @Test
    void httpConnectionRefusedClassifiedAsNetwork() {
        server.stop(0);
        int deadPort = server.getAddress().getPort();
        server = null;
        ToolInfo tool = publishedHttpTool("失联目标",
                "{\"url\":\"http://127.0.0.1:" + deadPort + "/x\"}", 5000);

        ToolTestRunResult result = run(tool, INPUT_JSON);

        assertFalse(result.success());
        assertEquals("network", result.errorCategory());
        assertTrue(result.errorMessage().contains("无法连接"), result.errorMessage());
    }


    @Test
    void authRefFromConfigInjectsAuthorizationHeader() {
        respond("/auth", 200, "application/json", utf8("{\"ok\":true}"), 0);
        configCacheHolder.put(AUTH_REF_KEY, "t0k3n-sec");
        ToolInfo tool = publishedHttpTool("带鉴权",
                "{\"url\":\"" + targetUrl("/auth") + "\",\"authRef\":\"t87\"}", 5000);

        ToolTestRunResult result = run(tool, INPUT_JSON);

        assertTrue(result.success(), result.errorMessage());
        assertEquals("Bearer t0k3n-sec", lastAuthHeader);
    }


    @Test
    void docToolTrialRejected40001AndMissingTool40401() {
        ToolInfo doc = toolService.create(1L, new ToolCreateInput(null, "规范文档", 1, "规范",
                null, "正文", null, null, null, null, null, null, null));
        ServiceException docErr = assertThrows(ServiceException.class,
                () -> toolExecutionService.testRun(1L, doc.id(), INPUT_JSON));
        assertEquals(BizErrorCode.VALIDATION_ERROR, docErr.getCode());
        assertTrue(docErr.getMessage().contains("document tool has no execution config"), docErr.getMessage());

        ServiceException nf = assertThrows(ServiceException.class,
                () -> toolExecutionService.testRun(1L, 999_999L, INPUT_JSON));
        assertEquals(BizErrorCode.NOT_FOUND, nf.getCode());

        assertEquals(0L, runTraceCount());
    }


    
    private ToolInfo publishedExecutorTool(String name, String script, Integer timeoutMs) {
        ToolInfo created = toolService.create(1L, new ToolCreateInput(null, name, 2, "沙箱",
                null, script, null, null, null, 2, "{\"scriptEntry\":\"main.py\"}", timeoutMs, null));
        ToolInfo submitted = toolService.submit(1L, created.id(), created.version());
        return toolService.approve(2L, submitted.id(), submitted.version());
    }

    private long registerLiveExecutor(String name) {
        long id = executorService.register(new ExecutorRegisterInput(
                name, null, null, "web", "chromium", 2, "v1", 0));
        executorIds.add(id);
        return id;
    }

    
    private Thread simulatedExecutor(long exId, String result, String log, String errorDetail,
                                     AtomicReference<ClaimTaskView> claimedRef) {
        Thread t = new Thread(() -> {
            ClaimTaskView view = null;
            for (int i = 0; i < 300 && view == null; i++) {
                try {
                    view = execTaskService.claim(exId);
                } catch (RuntimeException e) {
                }
                if (view == null) {
                    try {
                        Thread.sleep(10);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
            }
            if (view == null) {
                return;
            }
            claimedRef.set(view);
            if (result == null) {
                return;
            }
            execTaskService.submitResult(new ExecResultInput(view.taskId(), view.claimToken(),
                    result, "fail".equals(result) ? 1 : null, errorDetail, null, null, 120, log));
        });
        t.setDaemon(true);
        return t;
    }

    
    private void assertToolClaimEnvelope(AtomicReference<ClaimTaskView> ref, String scriptMarker) {
        ClaimTaskView view = ref.get();
        assertNotNull(view, "executor must claim the tool task through the existing channel");
        assertEquals(2, view.taskType(), "tool task must carry taskType=2");
        assertTrue(view.actionJson().contains(scriptMarker), "actionJson must carry the script envelope");
    }

    
    private long runTraceCount() {
        Set<Long> ids = support.newToolIds();
        if (ids.isEmpty()) {
            return 0;
        }
        String in = ids.stream().map(String::valueOf).collect(Collectors.joining(","));
        Long n = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_tool_invocation WHERE tool_id IN (" + in + ")",
                Long.class);
        return n == null ? 0 : n;
    }

    
    private long runToolActionAuditCount() {
        List<Long> ids = new ArrayList<>(support.newToolIds());
        return support.toolAuditCount("test-run", ids) + support.toolAuditCount("invoke", ids);
    }

    @Test
    void executorClaimSucceedsEchoesOutputAndAuditsOnce() {
        ToolInfo tool = publishedExecutorTool("沙箱取数", "print('{\"answer\":42}')", 8000);
        long exId = registerLiveExecutor("ex-tool-run");
        AtomicReference<ClaimTaskView> claimed = new AtomicReference<>();
        simulatedExecutor(exId, "pass", "{\"answer\":42}", null, claimed).start();

        ToolTestRunResult result = toolExecutionService.testRun(1L, tool.id(), INPUT_JSON);

        assertTrue(result.success(), result.errorMessage());
        assertTrue(result.output().contains("\"answer\":42"), result.output());
        assertToolClaimEnvelope(claimed, "print");
        TraceRow trace = onlyTrace(tool.id());
        assertEquals(1, trace.success());
        assertEquals(DigestHex.sha256(INPUT_JSON), trace.digestHash());
        assertEquals(1, auditCount(tool.id(), LocalDateTime.now().minusSeconds(30)));
    }

    @Test
    void executorOfflineQueuesTaskAsPendingDispatch() {
        ToolInfo tool = publishedExecutorTool("无人值守", "print(1)", 2000);

        ToolTestRunResult result = toolExecutionService.testRun(1L, tool.id(), INPUT_JSON);

        assertFalse(result.success());
        assertTrue(result.errorMessage().contains("无可用执行器"), result.errorMessage());
        assertEquals(0, onlyTrace(tool.id()).success());
        Long queued = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_exec_task WHERE task_type = 2 AND status = 1"
                        + " AND id > " + execTaskFloor, Long.class);
        assertEquals(1L, queued);
    }

    @Test
    void executorNonZeroExitFailsWithExecutorCategoryAndDetail() {
        ToolInfo tool = publishedExecutorTool("炸脚本", "raise SystemExit(1)", 8000);
        long exId = registerLiveExecutor("ex-tool-fail");
        AtomicReference<ClaimTaskView> claimed = new AtomicReference<>();
        simulatedExecutor(exId, "fail", null, "exit code 1: Traceback: ValueError 入参非法",
                claimed).start();

        ToolTestRunResult result = toolExecutionService.testRun(1L, tool.id(), INPUT_JSON);

        assertFalse(result.success());
        assertEquals("executor", result.errorCategory());
        assertTrue(result.errorMessage().contains("Traceback"), result.errorMessage());
        assertToolClaimEnvelope(claimed, "raise");
        assertEquals(0, onlyTrace(tool.id()).success());
    }

    @Test
    void executorClaimWithoutResultTimesOutAndIsKilled() {
        ToolInfo tool = publishedExecutorTool("挂死脚本", "while True: pass", 1200);
        long exId = registerLiveExecutor("ex-tool-hang");
        AtomicReference<ClaimTaskView> claimed = new AtomicReference<>();
        simulatedExecutor(exId, null, null, null, claimed).start();

        ToolTestRunResult result = toolExecutionService.testRun(1L, tool.id(), INPUT_JSON);

        assertFalse(result.success());
        assertEquals("timeout", result.errorCategory());
        assertEquals(BizErrorCode.AI_TIMEOUT, result.errorCode());
        assertTrue(result.errorMessage().contains("1200"), result.errorMessage());
        assertTrue(result.errorMessage().contains("超时"), result.errorMessage());
        assertToolClaimEnvelope(claimed, "while");
        assertEquals(0, onlyTrace(tool.id()).success());
    }

    @Test
    void mcpBridgeUnknownServerRejectedWithoutTrace() {
        ToolInfo bridge = toolService.create(1L, new ToolCreateInput(null, "桥工具", 2, null,
                null, null, null, null, null, 3, "{\"serverId\":1,\"toolName\":\"echo\"}",
                null, null));
        ToolInfo submitted = toolService.submit(1L, bridge.id(), bridge.version());
        ToolInfo published = toolService.approve(2L, submitted.id(), submitted.version());

        ServiceException err = assertThrows(ServiceException.class,
                () -> toolExecutionService.testRun(1L, published.id(), INPUT_JSON));
        assertEquals(BizErrorCode.VALIDATION_ERROR, err.getCode());
        assertTrue(err.getMessage().contains("MCP service 1 does not exist or is disabled"), err.getMessage());

        assertEquals(0L, runTraceCount());
    }

    // ---- ⑬ stage 1: invoke execution-point re-check (five-way gate) ----

    
    private long createProjectRow(String code) {
        return support.createProject(code);
    }

    /** Published EXECUTOR tool inside a given project segment. */
    private ToolInfo publishedExecutorToolIn(long projectId, String name) {
        ToolInfo created = toolService.create(1L, new ToolCreateInput(projectId, name, 2, "沙箱",
                null, "print(1)", null, null, null, 2, "{\"scriptEntry\":\"main.py\"}", 2000, null));
        ToolInfo submitted = toolService.submit(1L, created.id(), created.version());
        return toolService.approve(2L, submitted.id(), submitted.version());
    }

    @Test
    void invokeNonMemberForeignProjectToolRejected40301NoTraceNoAudit() {
        long pid = createProjectRow("EX01");
        respond("/gate-no", 200, "application/json", utf8("{\"ok\":1}"), 0);
        ToolInfo created = toolService.create(1L, new ToolCreateInput(pid, "越权执行", 2, "取数",
                null, null, null, null, null, 1, "{\"url\":\"" + targetUrl("/gate-no") + "\"}",
                3000, null));
        ToolInfo submitted = toolService.submit(1L, created.id(), created.version());
        ToolInfo tool = toolService.approve(2L, submitted.id(), submitted.version());
        LocalDateTime since = LocalDateTime.now().minusSeconds(5);
        long stranger = 900011L;   // no membership row, not an admin

        ServiceException err = assertThrows(ServiceException.class,
                () -> toolExecutionService.invoke(stranger, 9L, tool.id(), INPUT_JSON));
        assertEquals(BizErrorCode.FORBIDDEN, err.getCode(),
                "cross-tenant call is re-checked at every tool_call and returns 40301");
        assertEquals(0L, runTraceCount());
        assertEquals(0, auditCount(tool.id(), "invoke", since));
    }

    @Test
    void invokeExecutorToggleOffRejectsToggleOnQueuesMember() {
        long pid = createProjectRow("EX02");
        long member = 900012L;
        jdbcTemplate.update("INSERT INTO tp_user_project (project_id, user_id, role) "
                + "VALUES (?, ?, 1)", pid, member);
        ToolInfo tool = publishedExecutorToolIn(pid, "执行类复校");
        LocalDateTime since = LocalDateTime.now().minusSeconds(5);

        // The shipped default for the execution switch is TRUE (master AI
        // feature rule: on by default). Capture the live value before the
        // off-spectrum flip so the finally block restores the row to exactly
        // what the environment shipped, instead of hard-coding 'false' — the
        // old cleanup predated the default-on ruling and left the shared dev
        // DB switched off for every later consumer (the live goal-card E2E
        // window hit the honest refusal frame instead of a real run).
        String execSwitchBefore = jdbcTemplate.queryForObject(
                "SELECT config_value FROM tp_sys_config "
                        + "WHERE config_key = 'ai.chat.exec-enabled'", String.class);

        // off spectrum: EXECUTOR invoke refused with literal key guidance, zero trace
        jdbcTemplate.update("UPDATE tp_sys_config SET config_value = 'false' "
                + "WHERE config_key = 'ai.chat.exec-enabled'");
        configCacheHolder.put("ai.chat.exec-enabled", "false");
        ServiceException err = assertThrows(ServiceException.class,
                () -> toolExecutionService.invoke(member, 9L, tool.id(), INPUT_JSON));
        assertEquals(BizErrorCode.VALIDATION_ERROR, err.getCode());
        assertTrue(err.getMessage().contains("ai.chat.exec-enabled"),
                "disabled-state message must name the parameter: " + err.getMessage());
        assertEquals(0L, runTraceCount());
        assertEquals(0, auditCount(tool.id(), "invoke", since));

        try {
            // on spectrum: member passes visibility; EXECUTOR reaches the real
            // queue path (no live executor = honest queued failure, trace lands)
            jdbcTemplate.update("UPDATE tp_sys_config SET config_value = 'true' "
                    + "WHERE config_key = 'ai.chat.exec-enabled'");
            configCacheHolder.put("ai.chat.exec-enabled", "true");
            ToolTestRunResult result =
                    toolExecutionService.invoke(member, 9L, tool.id(), INPUT_JSON);
            assertFalse(result.success());
            assertTrue(result.errorMessage().contains("无可用执行器"), result.errorMessage());
            assertEquals("ai", onlyTrace(tool.id()).caller());
        } finally {
            // restore the shipped value captured at entry (never a hard-coded
            // 'false': the row must survive the run for every later consumer)
            jdbcTemplate.update("UPDATE tp_sys_config SET config_value = ? "
                    + "WHERE config_key = 'ai.chat.exec-enabled'", execSwitchBefore);
            configCacheHolder.put("ai.chat.exec-enabled", execSwitchBefore);
        }
    }

    // ---- ⑭ stage 3: trusted-identity seam on the AI invoke chain ----

    /** Published HTTP tool inside a fresh project segment, invoked by a member. */
    private ToolInfo idTool(long projectId, String name, String path) {
        ToolInfo created = toolService.create(1L, new ToolCreateInput(projectId, name, 2, "取数",
                null, null, null, null, null, 1,
                "{\"url\":\"" + targetUrl(path) + "\"}", 3000, null));
        ToolInfo submitted = toolService.submit(1L, created.id(), created.version());
        return toolService.approve(2L, submitted.id(), submitted.version());
    }

    private void addMember(long projectId, long userId) {
        jdbcTemplate.update("INSERT INTO tp_user_project (project_id, user_id, role) VALUES (?, ?, 1)",
                projectId, userId);
    }

    @Test
    void invokeForgedProjectIdRejectedWithOriginalFailureTrace() {
        long pid = createProjectRow("ID01");
        long otherPid = createProjectRow("ID02");
        long member = 900021L;
        addMember(pid, member);
        respond("/id-ok", 200, "application/json", utf8("{\"answer\":1}"), 0);
        ToolInfo tool = idTool(pid, "身份防伪项目", "/id-ok");
        LocalDateTime since = LocalDateTime.now().minusSeconds(5);

        String dirty = "{\"q\":\"x\",\"projectId\":" + otherPid + "}";
        ToolTestRunResult refusal = toolExecutionService.invoke(member, 9L, tool.id(), dirty);

        assertFalse(refusal.success(), "client-supplied identity key must be refused and traced");
        assertEquals("identity", refusal.errorCategory());
        assertEquals(BizErrorCode.FORBIDDEN, refusal.errorCode());
        assertTrue(refusal.errorMessage().contains("projectId"), refusal.errorMessage());
        assertNull(lastBody, "refused before the execution boundary, so the fake target receives no payload");

        TraceRow trace = onlyTrace(tool.id());
        assertEquals(0, trace.success());
        assertEquals("ai", trace.caller());
        assertEquals(DigestHex.sha256(dirty), trace.digestHash(), "trace digest equals the raw input");
        assertTrue(trace.error() != null && trace.error().contains("服务端注入"), trace.error());
        assertEquals(1, auditCount(tool.id(), "invoke", since), "identity refusal leaves exactly one trace row and one audit row");
    }

    @Test
    void invokeForgedOperatorKeysAllRejectedWithPerKeyTrace() {
        long pid = createProjectRow("ID03");
        long member = 900022L;
        addMember(pid, member);
        respond("/id-ok2", 200, "application/json", utf8("{\"answer\":1}"), 0);
        ToolInfo tool = idTool(pid, "身份防伪操作者", "/id-ok2");

        for (String key : new String[]{"actorId", "operatorId", "userId"}) {
            String dirty = "{\"q\":\"x\",\"" + key + "\":999999}";
            ToolTestRunResult refusal = toolExecutionService.invoke(member, 9L, tool.id(), dirty);
            assertFalse(refusal.success(), key + " spoofed value must be refused");
            assertEquals("identity", refusal.errorCategory());
            assertTrue(refusal.errorMessage().contains(key), refusal.errorMessage());
        }
        assertNull(lastBody, "all three are refused before the execution boundary");
        Long rows = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_tool_invocation WHERE tool_id = ?", Long.class, tool.id());
        assertEquals(3L, rows, "each identity refusal leaves exactly one trace row");
    }

    @Test
    void invokeIdentityKeysMatchingLedgerRowReachExecution() {
        long pid = createProjectRow("ID04");
        long member = 900023L;
        addMember(pid, member);
        respond("/id-ok3", 200, "application/json", utf8("{\"answer\":3}"), 0);
        ToolInfo tool = idTool(pid, "身份可信值", "/id-ok3");

        String clean = "{\"q\":\"x\",\"projectId\":\"" + pid + "\",\"actorId\":" + member + "}";
        ToolTestRunResult result = toolExecutionService.invoke(member, 9L, tool.id(), clean);

        assertTrue(result.success(), result.errorMessage());
        // string-vs-number forms of the trusted value are identity-equivalent
        assertEquals(clean, lastBody, "allowed call delivers the payload unchanged");
        assertEquals(1, onlyTrace(tool.id()).success());
    }

    // ---- ⑮ : carrier-carried project segment on system-level tools ----
    // Shape knowledge at the single consumption point (R51 precedent): the two
    // dialog OCR read doors are system-level rows (tp_tool.project_id NULL) that
    // the conversation anchor stamps with the session project. Without the
    // asserted carrier value the trusted fact degenerates to "null" and every
    // server-stamped call reads as forgery — the doors were physically unusable
    // in the live dialog chain (root-cause, tp_tool_invocation 5753-5756).

    @Test
    void invokeSystemToolCarrierProjectMatchesSliceReachesExecution() {
        long sessionPid = createProjectRow("CR01");
        long member = 900031L;
        respond("/cr-ok", 200, "application/json", utf8("{\"lines\":1}"), 0);
        ToolInfo tool = publishedHttpTool("系统级OCR岗",
                "{\"url\":\"" + targetUrl("/cr-ok") + "\"}", 3000);

        String stamped = "{\"objectKey\":\"k\",\"projectId\":" + sessionPid
                + ",\"operatorId\":" + member + "}";
        ToolTestRunResult result = toolExecutionService.invoke(
                member, 9L, tool.id(), stamped, null, sessionPid);

        assertTrue(result.success(), result.errorMessage());
        assertEquals(stamped, lastBody, "allowed call delivers the payload unchanged");
        assertEquals(1, onlyTrace(tool.id()).success());
    }

    @Test
    void invokeSystemToolPayloadContradictsCarrierRejectedWithTrace() {
        long sessionPid = createProjectRow("CR02");
        long otherPid = createProjectRow("CR03");
        long member = 900032L;
        respond("/cr-x", 200, "application/json", utf8("{\"ok\":1}"), 0);
        ToolInfo tool = publishedHttpTool("系统级走私岗",
                "{\"url\":\"" + targetUrl("/cr-x") + "\"}", 3000);

        ToolTestRunResult refusal = toolExecutionService.invoke(
                member, 9L, tool.id(), "{\"projectId\":" + otherPid + "}", null, sessionPid);

        assertFalse(refusal.success());
        assertEquals("identity", refusal.errorCategory());
        assertTrue(refusal.errorMessage().contains("projectId"), refusal.errorMessage());
        assertNull(lastBody, "refused before the execution boundary");
        assertEquals(0, onlyTrace(tool.id()).success());
    }

    @Test
    void invokeSystemToolCarrierWithoutAnchorStillRejectsSpoofedKey() {
        long sessionPid = createProjectRow("CR04");
        respond("/cr-y", 200, "application/json", utf8("{\"ok\":1}"), 0);
        ToolInfo tool = publishedHttpTool("无锚载具岗",
                "{\"url\":\"" + targetUrl("/cr-y") + "\"}", 3000);

        ToolTestRunResult numeric = toolExecutionService.invoke(
                9L, 9L, tool.id(), "{\"projectId\":" + sessionPid + "}", null, null);
        assertEquals("identity", numeric.errorCategory(), "carrier without anchor is still refused on the async generation path");

        // The old implementation degenerated the absent trusted value to the
        // text "null", so a literal "null" claim rode through. Fail-closed now.
        ToolTestRunResult textual = toolExecutionService.invoke(
                9L, 9L, tool.id(), "{\"projectId\":\"null\"}", null, null);
        assertEquals("identity", textual.errorCategory(), "textual null spoof is refused");
        assertNull(lastBody);
    }

    @Test
    void invokeProjectToolLedgerFactPrecedesCarrierClaim() {
        long toolPid = createProjectRow("CR05");
        long carrierPid = createProjectRow("CR06");
        long member = 900033L;
        addMember(toolPid, member);
        respond("/cr-z", 200, "application/json", utf8("{\"ok\":1}"), 0);
        ToolInfo tool = idTool(toolPid, "项目行岗", "/cr-z");

        ToolTestRunResult pass = toolExecutionService.invoke(member, 9L, tool.id(),
                "{\"projectId\":" + toolPid + "}", null, carrierPid);
        assertTrue(pass.success(), pass.errorMessage());

        ToolTestRunResult refuse = toolExecutionService.invoke(member, 9L, tool.id(),
                "{\"projectId\":" + carrierPid + "}", null, carrierPid);
        assertEquals("identity", refuse.errorCategory(), "carrier claim must not override the tool ledger row");
    }


    @Autowired
    private McpServerService mcpServerService;

    
    private long registerMcpServer(String name, String endpoint, String toolsJson) {
        SharedDbFixtureSweep.byIdTree(jdbcTemplate, "tp_mcp_server",
                jdbcTemplate.queryForList("SELECT id FROM tp_mcp_server WHERE name = ?",
                        Long.class, name));
        var info = mcpServerService.create(1L, new McpServerCreateInput(
                name, endpoint, 2, "tok-" + name));
        mcpServerIds.add(info.id());
        jdbcTemplate.update("UPDATE tp_mcp_server SET tools_json = ?::jsonb, enabled = 1,"
                + " health_status = 1, last_probe_at = now() WHERE id = ?", toolsJson, info.id());
        return info.id();
    }

    private ToolInfo publishedBridgeTool(String name, long serverId, String remoteTool, int timeoutMs) {
        ToolInfo created = toolService.create(1L, new ToolCreateInput(null, name, 2, null,
                null, null, null, null, null, 3,
                "{\"serverId\":" + serverId + ",\"toolName\":\"" + remoteTool + "\"}",
                timeoutMs, null));
        ToolInfo submitted = toolService.submit(1L, created.id(), created.version());
        return toolService.approve(2L, submitted.id(), submitted.version());
    }

    @Test
    void mcpBridgeForwardSucceedsWithServerIdAuthPassthroughAuditOnce() throws Exception {
        try (MockMcpServerFixture fixture = MockMcpServerFixture.start("normal", "bridge-forward")) {
            long sid = registerMcpServer("bridge-ok", fixture.endpoint(),
                    "[{\"name\":\"kb_search\",\"description\":\"检索\",\"enabled\":true},"
                            + "{\"name\":\"shell_exec\",\"description\":\"危险\",\"enabled\":false}]");
            ToolInfo tool = publishedBridgeTool("桥接检索", sid, "kb_search", 5000);

            LocalDateTime since = LocalDateTime.now().minusSeconds(5);
            ToolTestRunResult result = run(tool, INPUT_JSON);

            assertTrue(result.success(), result.errorMessage());
            assertTrue(result.output().contains("mock result of kb_search"), result.output());
            TraceRow trace = onlyTrace(tool.id());
            assertEquals("user", trace.caller());
            assertEquals(sid, trace.serverId(), "MCP_BRIDGE trace must record serverId for the reference");
            assertEquals(1, trace.success());
            assertEquals(DigestHex.sha256(INPUT_JSON), trace.digestHash());
            assertEquals(1, auditCount(tool.id(), since));
            assertTrue(fixture.authLogContent().contains("Bearer tok-bridge-ok"),
                    fixture.authLogContent());
        }
    }

    /**
     * A tool-run of an MCP_BRIDGE tool IS an outbound call, so the trace row
     * must carry the honest desensitization facet. With the gate at its
     * fail-closed default (key absent = ON) a successful outbound body is
     * recorded masked=1 — the audit trail never pretends the facet does not
     * apply to this face.
     */
    @Test
    void mcpBridgeTrialOutboundSucceedsTraceRedactionFlagSet() throws Exception {
        try (MockMcpServerFixture fixture = MockMcpServerFixture.start("normal", "bridge-masked")) {
            long sid = registerMcpServer("bridge-masked", fixture.endpoint(),
                    "[{\"name\":\"kb_search\",\"enabled\":true}]");
            ToolInfo tool = publishedBridgeTool("桥接脱敏留痕", sid, "kb_search", 5000);

            ToolTestRunResult result = run(tool, INPUT_JSON);

            assertTrue(result.success(), result.errorMessage());
            assertEquals(Integer.valueOf(1), onlyTrace(tool.id()).masked(),
                    "gate on by default: the MCP_BRIDGE outbound body must record masked=1");
        }
    }

    @Test
    void mcpBridgeToolOutsideSelectionRejectedWithoutTrace() throws Exception {
        try (MockMcpServerFixture fixture = MockMcpServerFixture.start("normal", "bridge-whitelist-reject")) {
            long sid = registerMcpServer("bridge-wl", fixture.endpoint(),
                    "[{\"name\":\"kb_search\",\"enabled\":true},{\"name\":\"shell_exec\",\"enabled\":false}]");
            ToolInfo tool = publishedBridgeTool("桥接越权", sid, "shell_exec", 5000);

            ServiceException err = assertThrows(ServiceException.class,
                    () -> run(tool, INPUT_JSON));
            assertEquals(BizErrorCode.VALIDATION_ERROR, err.getCode());
            assertTrue(err.getMessage().contains("whitelist"), err.getMessage());
            assertTrue(err.getMessage().contains("shell_exec"), err.getMessage());
            assertEquals(0L, runTraceCount());
        }
    }

    @Test
    void mcpBridgeEndpointUnreachableClassifiedAsNetworkNo5xx() {
        int deadPort;
        try (java.net.ServerSocket s = new java.net.ServerSocket(0)) {
            deadPort = s.getLocalPort();
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        long sid = registerMcpServer("bridge-dead", "http://127.0.0.1:" + deadPort + "/mcp",
                "[{\"name\":\"kb_search\",\"enabled\":true}]");
        ToolInfo tool = publishedBridgeTool("桥接不可达", sid, "kb_search", 5000);

        ToolTestRunResult result = run(tool, INPUT_JSON);

        assertFalse(result.success());
        assertEquals("network", result.errorCategory());
        assertEquals(0, onlyTrace(tool.id()).success());
    }


    @Test
    void invokeHttpSucceedsTracesAiCallerWithTaskIdAuditInvokeOnly() {
        respond("/ai-ok", 200, "application/json", utf8("{\"answer\":7}"), 0);
        ToolInfo tool = publishedHttpTool("AI取数", "{\"url\":\"" + targetUrl("/ai-ok") + "\"}", 5000);

        LocalDateTime since = LocalDateTime.now().minusSeconds(5);
        ToolTestRunResult result = toolExecutionService.invoke(7L, 4242L, tool.id(), INPUT_JSON);

        assertTrue(result.success(), result.errorMessage());
        assertTrue(result.output().contains("\"answer\":7"), result.output());
        TraceRow trace = onlyTrace(tool.id());
        assertEquals("ai", trace.caller());
        assertEquals(7L, trace.actorId());
        assertEquals(4242L, trace.taskId());
        assertEquals(1, trace.success());
        assertEquals(DigestHex.sha256(INPUT_JSON), trace.digestHash());
        assertEquals(1, auditCount(tool.id(), "invoke", since));
        assertEquals(0, auditCount(tool.id(), "test-run", since));
    }

    @Test
    void invokeUnpublishedAndRetiredToolsRejected40001NoTraceNoAudit() {
        ToolInfo draft = toolService.create(1L, new ToolCreateInput(null, "草稿工具", 2, "数据",
                null, null, null, null, null, 1, "{\"url\":\"http://127.0.0.1:9/x\"}", 3000, null));
        ServiceException err = assertThrows(ServiceException.class,
                () -> toolExecutionService.invoke(1L, 1L, draft.id(), INPUT_JSON));
        assertEquals(BizErrorCode.VALIDATION_ERROR, err.getCode());
        assertTrue(err.getMessage().contains("not published"), err.getMessage());

        ToolInfo pub = publishedHttpTool("将下架", "{\"url\":\"http://127.0.0.1:9/x\"}", 3000);
        toolService.retire(2L, pub.id(), pub.version());
        ServiceException err2 = assertThrows(ServiceException.class,
                () -> toolExecutionService.invoke(1L, 1L, pub.id(), INPUT_JSON));
        assertEquals(BizErrorCode.VALIDATION_ERROR, err2.getCode());
        assertTrue(err2.getMessage().contains("retired") || err2.getMessage().contains("not published"),
                err2.getMessage());

        assertEquals(0L, runTraceCount());
        assertEquals(0L, runToolActionAuditCount(),
                "new tools must not leave test-run/invoke audit rows, so counts are taken by id");
    }

    @Test
    void invokeDocumentToolRejected40001Missing40401() {
        ToolInfo docDraft = toolService.create(1L, new ToolCreateInput(null, "AI规范文档", 1, "规范",
                null, "正文", null, null, null, null, null, null, null));
        ToolInfo submitted = toolService.submit(1L, docDraft.id(), docDraft.version());
        ToolInfo doc = toolService.approve(2L, submitted.id(), submitted.version());
        ServiceException docErr = assertThrows(ServiceException.class,
                () -> toolExecutionService.invoke(1L, 1L, doc.id(), INPUT_JSON));
        assertEquals(BizErrorCode.VALIDATION_ERROR, docErr.getCode());
        assertTrue(docErr.getMessage().contains("document tool has no execution config"), docErr.getMessage());

        ServiceException nf = assertThrows(ServiceException.class,
                () -> toolExecutionService.invoke(1L, 1L, 999_998L, INPUT_JSON));
        assertEquals(BizErrorCode.NOT_FOUND, nf.getCode());
        assertEquals(0L, runTraceCount());
    }


    
    private ToolInfo publishedWriteHttpTool(String name, String execSpecJson) {
        ToolInfo created = toolService.create(1L, new ToolCreateInput(null, name, 2, "写入",
                null, null, null, "{\"type\":\"object\",\"x-write\":true}", null,
                1, execSpecJson, 5000, null));
        ToolInfo submitted = toolService.submit(1L, created.id(), created.version());
        return toolService.approve(2L, submitted.id(), submitted.version());
    }

    @Test
    void confirmTokenIssueSucceedsReturningTokenAndTtl() {
        ToolInfo tool = publishedWriteHttpTool("写门签发", "{\"url\":\"http://127.0.0.1:9/x\"}");
        ToolConfirmTicket ticket = toolExecutionService.issueConfirmToken(7L, tool.id());
        assertNotNull(ticket.token(), "issue must return a non-empty token");
        assertTrue(ticket.token().length() >= 32, "token entropy guards against enumeration: " + ticket.token());
        assertTrue(ticket.expiresInSeconds() > 0, "ttl must be positive");
        assertEquals(0L, runTraceCount());
    }

    @Test
    void confirmTokenUnpublishedToolRejectedWithoutPersistence() {
        ToolInfo draft = toolService.create(1L, new ToolCreateInput(null, "写门草稿", 2, "写入",
                null, null, null, "{\"type\":\"object\",\"x-write\":true}", null,
                1, "{\"url\":\"http://127.0.0.1:9/x\"}", 3000, null));
        ServiceException err = assertThrows(ServiceException.class,
                () -> toolExecutionService.issueConfirmToken(1L, draft.id()));
        assertTrue(err.getMessage().contains("not published"), err.getMessage());
    }

    @Test
    void invokeXwriteWithoutTokenRejected40001NoTrace() {
        respond("/wo", 200, "application/json", utf8("{\"ok\":1}"), 0);
        ToolInfo tool = publishedWriteHttpTool("写门裸调", "{\"url\":\"" + targetUrl("/wo") + "\"}");
        LocalDateTime since = LocalDateTime.now().minusSeconds(5);
        ServiceException err = assertThrows(ServiceException.class,
                () -> toolExecutionService.invoke(7L, 4242L, tool.id(), INPUT_JSON));
        assertEquals(BizErrorCode.VALIDATION_ERROR, err.getCode());
        assertTrue(err.getMessage().contains("confirm token"), "refusal must point at the confirm action: " + err.getMessage());
        assertEquals(0L, runTraceCount());
        assertEquals(0, auditCount(tool.id(), "invoke", since));
    }

    @Test
    void invokeXwriteWithTokenSucceedsAndTokenReuseRejected() {
        respond("/wt", 200, "application/json", utf8("{\"answer\":7}"), 0);
        ToolInfo tool = publishedWriteHttpTool("写门放行", "{\"url\":\"" + targetUrl("/wt") + "\"}");
        LocalDateTime since = LocalDateTime.now().minusSeconds(5);
        ToolConfirmTicket ticket = toolExecutionService.issueConfirmToken(7L, tool.id());

        ToolTestRunResult ok = toolExecutionService.invoke(
                7L, 4242L, tool.id(), INPUT_JSON, ticket.token());
        assertTrue(ok.success(), ok.errorMessage());
        TraceRow trace = onlyTrace(tool.id());
        assertEquals("ai", trace.caller());
        assertEquals(4242L, trace.taskId());
        assertEquals(1, auditCount(tool.id(), "invoke", since));

        lastBody = null;
        ServiceException err = assertThrows(ServiceException.class,
                () -> toolExecutionService.invoke(
                        7L, 4242L, tool.id(), INPUT_JSON, ticket.token()));
        assertTrue(err.getMessage().contains("manual confirmation"), err.getMessage());
        assertNull(lastBody, "an expired token must not reach the target");
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_tool_invocation WHERE tool_id = ?",
                Integer.class, tool.id()));
    }

    @Test
    void invokeXwriteForgedTokenRejected40001NoTrace() {
        respond("/wf", 200, "application/json", utf8("{\"ok\":1}"), 0);
        ToolInfo tool = publishedWriteHttpTool("写门伪造", "{\"url\":\"" + targetUrl("/wf") + "\"}");
        ServiceException err = assertThrows(ServiceException.class,
                () -> toolExecutionService.invoke(
                        7L, 1L, tool.id(), INPUT_JSON, "deadbeef".repeat(8)));
        assertTrue(err.getMessage().contains("manual confirmation"), err.getMessage());
        assertEquals(0L, runTraceCount());
    }

    @Test
    void invokeXwriteReadOnlyToolIgnoresToken() {
        respond("/ro", 200, "application/json", utf8("{\"ok\":1}"), 0);
        ToolInfo tool = publishedHttpTool("只读带token", "{\"url\":\"" + targetUrl("/ro") + "\"}", 5000);
        ToolTestRunResult ok = toolExecutionService.invoke(
                7L, 1L, tool.id(), INPUT_JSON, "any-token-ignored");
        assertTrue(ok.success(), ok.errorMessage());
        assertEquals(1, onlyTrace(tool.id()).success());
    }


    
    private ToolInfo genkitTool(String name, String execSpecJson) {
        return toolService.create(1L, new ToolCreateInput(null, name, 2, "造数",
                null, null, null, null, null, 4, execSpecJson, 5000, null));
    }

    @Test
    void genkitFunctionToolTrialReturnsRealValueAuditOnce() {
        ToolInfo tool = genkitTool("MD5摘要", "{\"function\":\"md5\"}");
        LocalDateTime since = LocalDateTime.now().minusSeconds(5);

        ToolTestRunResult ok = toolExecutionService.testRun(1L, tool.id(), "{\"text\":\"hello\"}");
        assertTrue(ok.success(), ok.errorMessage());
        assertEquals("5d41402abc4b2a76b9719d911017c592", ok.output());

        TraceRow trace = onlyTrace(tool.id());
        assertEquals("user", trace.caller());
        assertEquals(1, trace.success());
        assertEquals(1, auditCount(tool.id(), since));
    }

    @Test
    void genkitRandomFamilyReplaysWithSameSeedAndVariesAcrossSeeds() {
        ToolInfo tool = genkitTool("身份证生成", "{\"function\":\"idCard\"}");

        ToolTestRunResult first = toolExecutionService.testRun(1L, tool.id(), "{\"seed\":12345}");
        ToolTestRunResult second = toolExecutionService.testRun(1L, tool.id(), "{\"seed\":12345}");
        assertTrue(first.success(), first.errorMessage());
        assertEquals(first.output(), second.output());
        assertEquals(18, first.output().length());
        assertEquals(GenKit.idCardCheckDigit(first.output().substring(0, 17)),
                first.output().charAt(17), "output must pass the GB11643 checksum");

        ToolTestRunResult other = toolExecutionService.testRun(1L, tool.id(), "{\"seed\":999}");
        assertEquals(18, other.output().length());
        assertEquals(3, jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_tool_invocation WHERE tool_id = ?",
                Integer.class, tool.id()));
    }

    @Test
    void genkitUnregisteredFunctionRejectedWithoutTrace() {
        ToolInfo tool = genkitTool("坏函数", "{\"function\":\"noSuchFn\"}");

        ServiceException err = assertThrows(ServiceException.class,
                () -> toolExecutionService.testRun(1L, tool.id(), "{}"));
        assertEquals(BizErrorCode.VALIDATION_ERROR, err.getCode());
        assertTrue(err.getMessage().contains("noSuchFn"), err.getMessage());
        assertTrue(err.getMessage().contains("idCard"), "message must list the currently available functions: " + err.getMessage());
        assertEquals(0L, runTraceCount());
    }

    @Test
    void genkitSaveWithoutFunctionFieldRejected() {
        ServiceException err = assertThrows(ServiceException.class,
                () -> genkitTool("缺函数", "{\"lang\":\"js\"}"));
        assertEquals(BizErrorCode.VALIDATION_ERROR, err.getCode());
        assertTrue(err.getMessage().contains("function"), err.getMessage());
    }

    @Test
    void genkitArgumentsNotJsonObjectRejectedWithoutTrace() {
        ToolInfo tool = genkitTool("编码工具", "{\"function\":\"base64Encode\"}");

        ServiceException err = assertThrows(ServiceException.class,
                () -> toolExecutionService.testRun(1L, tool.id(), "[1,2]"));
        assertEquals(BizErrorCode.VALIDATION_ERROR, err.getCode());
        assertTrue(err.getMessage().contains("JSON object"), err.getMessage());
        assertEquals(0L, runTraceCount());
    }
}
