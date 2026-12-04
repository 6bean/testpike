package com.sixbean.testpike.core.tool.domain.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.mcp.McpOutboundDesensitizeGate;
import com.sixbean.testpike.core.config.domain.component.SystemConfigReader;
import com.sixbean.testpike.common.approval.ApprovalStateMachine;
import com.sixbean.testpike.common.approval.ApprovalStatus;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.genkit.GenKit;
import com.sixbean.testpike.core.audit.api.dto.AuditLogInput;
import com.sixbean.testpike.core.audit.domain.component.OperatorContext;
import com.sixbean.testpike.core.audit.domain.service.AuditLogService;
import com.sixbean.testpike.core.config.domain.component.ConfigCacheHolder;
import com.sixbean.testpike.core.executor.api.dto.ExecTaskInfo;
import com.sixbean.testpike.core.executor.domain.service.ExecTaskService;
import com.sixbean.testpike.core.executor.domain.service.ExecutorService;
import com.sixbean.testpike.core.mcp.api.dto.McpAssemblyServer;
import com.sixbean.testpike.core.mcp.api.dto.McpInvocationInput;
import com.sixbean.testpike.core.mcp.domain.component.McpEndpointPolicy;
import com.sixbean.testpike.core.mcp.domain.component.McpHandshakeClient;
import com.sixbean.testpike.core.mcp.domain.component.McpToolCallOutcome;
import com.sixbean.testpike.core.mcp.domain.service.McpConsumptionService;
import com.sixbean.testpike.core.tool.api.dto.ToolConfirmTicket;
import com.sixbean.testpike.core.tool.api.dto.ToolInfo;
import com.sixbean.testpike.core.tool.api.dto.ToolTestRunResult;
import com.sixbean.testpike.core.tool.domain.component.CappedBody;
import com.sixbean.testpike.core.tool.domain.component.McpBridgeCall;
import com.sixbean.testpike.core.tool.domain.component.ToolAccessGate;
import com.sixbean.testpike.core.tool.domain.component.ToolConfirmTokenStore;
import com.sixbean.testpike.core.tool.domain.component.ToolExecKind;
import com.sixbean.testpike.core.tool.domain.component.ToolWriteFlag;
import com.sixbean.testpike.core.tool.domain.service.ToolExecutionService;
import com.sixbean.testpike.core.tool.domain.service.ToolService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.ConnectException;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;


@Service
public class ToolExecutionServiceImpl implements ToolExecutionService {

    
    static final int MAX_OUTPUT_BYTES = 1024 * 1024;
    
    static final String TRUNCATED_SUFFIX = "…[响应超 1MB，已截断]"; // no-cjk-keep: trial-run result text awaits a messageKey channel on ToolTestRunResult (ticket due 2026-12-31)
    
    private static final int ERROR_MAX = 500;
    
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    
    static final String AUTH_REF_KEY_PREFIX = "tool.auth-ref.";
    private static final String AUDIT_ACTION = "test-run";
    
    private static final String TRACE_CALLER_AI = "ai";
    private static final String TRACE_CALLER_USER = "user";
    private static final String AUDIT_ACTION_INVOKE = "invoke";
    
    static final String AUDIT_ACTION_CONFIRM_ISSUE = "confirm-issue";
    
    static final int EXECUTOR_SANDBOX_MAX_MS = 30_000;
    
    private static final long EXECUTOR_POLL_INTERVAL_MS = 50;

    private final ToolService toolService;
    private final McpEndpointPolicy endpointPolicy;
    private final McpConsumptionService mcpConsumptionService;
    private final McpHandshakeClient mcpHandshakeClient;
    private final ConfigCacheHolder configCacheHolder;
    private final SystemConfigReader outboundConfigReader;
    private final AuditLogService auditLogService;
    private final ExecTaskService execTaskService;
    private final ExecutorService executorService;
    private final JdbcTemplate jdbcTemplate;
    private final ToolConfirmTokenStore confirmTokenStore;
    private final ToolAccessGate accessGate;
    /**
     * Same-instance dialing for this application's own pass-through doors: a stored url carries the
     * port of whichever instance seeded it, so the authority is corrected at dial time (never in the
     * registry row, where two stacks on one database would overwrite each other).
     */
    private final com.sixbean.testpike.core.apiaccess.domain.component.ApiAccessDoorAuthority doorAuthority;
    private final ObjectMapper objectMapper = new ObjectMapper();

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(CONNECT_TIMEOUT)
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    public ToolExecutionServiceImpl(ToolService toolService,
                                    McpEndpointPolicy endpointPolicy,
                                    McpConsumptionService mcpConsumptionService,
                                    McpHandshakeClient mcpHandshakeClient,
                                    ConfigCacheHolder configCacheHolder,
                                    AuditLogService auditLogService,
                                    ExecTaskService execTaskService,
                                    ExecutorService executorService,
                                    JdbcTemplate jdbcTemplate,
                                    ToolConfirmTokenStore confirmTokenStore,
                                    ToolAccessGate accessGate,
                                    com.sixbean.testpike.core.apiaccess.domain.component.ApiAccessDoorAuthority doorAuthority) {
        this.toolService = toolService;
        this.endpointPolicy = endpointPolicy;
        this.mcpConsumptionService = mcpConsumptionService;
        this.mcpHandshakeClient = mcpHandshakeClient;
        this.configCacheHolder = configCacheHolder;
        this.outboundConfigReader = new SystemConfigReader(configCacheHolder);
        this.auditLogService = auditLogService;
        this.execTaskService = execTaskService;
        this.executorService = executorService;
        this.jdbcTemplate = jdbcTemplate;
        this.confirmTokenStore = confirmTokenStore;
        this.accessGate = accessGate;
        this.doorAuthority = doorAuthority;
    }

    @Override
    public ToolTestRunResult testRun(Long operatorId, Long toolId, String inputJson) {
        ToolInfo tool = toolService.get(toolId);
        return execute(operatorId, null, tool, inputJson, TRACE_CALLER_USER, AUDIT_ACTION);
    }

    
    @Override
    public ToolTestRunResult invoke(Long actorId, Long taskId, Long toolId, String inputJson,
                                    String confirmToken, Long assertedProjectId) {
        ToolInfo tool = toolService.get(toolId);
        requirePublished(tool);
        // AO batch stage 1: per-call execution-point re-check of the
        // five-way gate (project visibility + execution-class switch). Lands
        // BEFORE confirm-token consumption so a privilege refusal never burns
        // a one-time ticket; guarded refusal = zero trace, zero audit.
        accessGate.requireInvokeAllowed(tool.projectId(), actorId, tool.execKind(), tool.name());
        // AO batch stage 3: identity-tampering seam on the AI chain — a
        // model-supplied reserved key (projectId/operatorId/actorId/userId)
        // that contradicts the trusted fact is refused before the execution
        // path runs, but WITH trace + audit (refuse-and-record, deliberately
        // split from the zero-trace visibility guard above). It also lands
        // before confirm-token consumption so a tampered payload never burns a
        // one-time ticket. The trusted project fact falls back to the value
        // the server asserted on the invoke carrier for system-level rows
        // (project_id NULL, ) — the model cannot write that field, and
        // with no anchor anywhere every project claim stays refused.
        String tampered = accessGate.findIdentityTampering(inputJson, tool.projectId(),
                assertedProjectId, actorId);
        if (tampered != null) {
            ToolTestRunResult refusal = fail(tool, "identity", BizErrorCode.FORBIDDEN, tampered);
            Long refusalServerId = tool.execKind() != null
                    && ToolExecKind.of(tool.execKind()) == ToolExecKind.MCP_BRIDGE
                    ? mcpServerIdOf(tool) : null;
            recordTraceAndAudit(actorId, taskId, tool, inputJson, refusal, 0L,
                    refusalServerId, // identity refusal = zero outbound body, facet not applicable
                    null, TRACE_CALLER_AI, AUDIT_ACTION_INVOKE);
            return refusal;
        }
        if (ToolWriteFlag.resolve(tool.inputSchemaJson())) {
            if (confirmToken == null || confirmToken.isBlank()) {
                throw new ServiceException("Tool \"" + tool.name() + "\" has write semantics (x-write): "
                        + "please issue a confirm token on the Tool management page, then retry with the ticket",
                        BizErrorCode.VALIDATION_ERROR).withMessageKey("tool.run.writeNeedsTicket", tool.name());
            }
            confirmTokenStore.consume(confirmToken, tool.id());
        }
        return execute(actorId, taskId, tool, inputJson, TRACE_CALLER_AI, AUDIT_ACTION_INVOKE);
    }

    
    @Override
    public ToolConfirmTicket issueConfirmToken(Long operatorId, Long toolId) {
        ToolInfo tool = toolService.get(toolId);
        requirePublished(tool);
        if (!ToolWriteFlag.resolve(tool.inputSchemaJson())) {
            throw new ServiceException("Tool \"" + tool.name() + "\" has no write semantics (no x-write), "
                    + "so it needs no confirm token: start a trial run on the Tool management page, or run it through the AI chain",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("tool.run.noTicketNeeded", tool.name());
        }
        ToolConfirmTicket ticket = confirmTokenStore.issue(tool.id());
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("id", tool.id());
        after.put("name", tool.name());
        after.put("expiresInSeconds", ticket.expiresInSeconds());
        auditLogService.record(new AuditLogInput(operatorId, tool.projectId(), "tool",
                String.valueOf(tool.id()), AUDIT_ACTION_CONFIRM_ISSUE, null, after));
        return ticket;
    }

    
    private void requirePublished(ToolInfo tool) {
        if (!ApprovalStateMachine.isPublished(tool.status())) {
            boolean retired = tool.status() == ApprovalStatus.RETIRED.code();
            throw new ServiceException("Tool \"" + tool.name() + "\" is "
                    + (retired ? "retired" : "not published (current status: " + ApprovalStatus.labelOf(tool.status()) + ")")
                    + ": the AI generation chain only calls published tools. Publish it on the Tool management page, then enable it again on the Tool enablement tab of the project detail",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey(retired ? "tool.run.retired" : "tool.run.notPublished",
                            tool.name(), ApprovalStatus.labelOf(tool.status()));
        }
    }

    
    private ToolTestRunResult execute(Long operatorId, Long taskId, ToolInfo tool,
                                      String inputJson, String caller, String action) {
        if (tool.execKind() == null) {
            throw new ServiceException("A document tool has no execution config: "
                    + (TRACE_CALLER_AI.equals(caller) ? "the AI generation chain" : "a trial run")
                    + " only works with executable tools. Pick a tool with an executable kind on the Tool management page and retry",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey(TRACE_CALLER_AI.equals(caller)
                            ? "tool.run.docNotExecutableAi" : "tool.run.docNotExecutableTrial");
        }
        ToolExecKind kind = ToolExecKind.of(tool.execKind());

        String input = inputJson == null ? "" : inputJson;
        long startedAt = System.nanoTime();
        // Honest outbound desensitization facet, only meaningful for the
        // MCP_BRIDGE branch (the other shapes never hand a body to an
        // external MCP server, so their trace keeps null).
        Integer outboundMasked = null;
        ToolTestRunResult result = switch (kind) {
            case EXECUTOR -> executeExecutor(tool, input);
            case MCP_BRIDGE -> {
                McpBridgeCall bridge = executeMcpBridge(tool, input);
                outboundMasked = bridge.masked();
                yield bridge.result();
            }
            case GENKIT -> executeGenkit(tool, input);
            // The ANALYSIS shape has no url/script/server: falling through to
            // the HTTP branch would dial a target that does not exist and write
            // a trace row pretending an analysis ran, so it is refused by name
            // before any trace is recorded (same zero-trace guard posture as the
            // GENKIT argument guard).
            case ANALYSIS -> throw new ServiceException("Tool \"" + tool.name()
                    + "\" is a read-only analysis tool that only runs inside the analysis channel of the AI conversation (the server reads data for the current project),"
                    + " not on trial runs or the generic call surface. Start it from the AI conversation instead, or confirm the tool kind on the Tool management page",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("tool.run.analysisOnly", tool.name());
            default -> executeHttp(tool, input, operatorId);
        };
        long durationMs = (System.nanoTime() - startedAt) / 1_000_000;

        Long traceServerId = kind == ToolExecKind.MCP_BRIDGE ? mcpServerIdOf(tool) : null;
        recordTraceAndAudit(operatorId, taskId, tool, input, result, durationMs,
                traceServerId, outboundMasked, caller, action);
        return new ToolTestRunResult(result.toolId(), result.toolName(), result.success(),
                result.output(), result.errorCategory(), result.errorCode(),
                result.errorMessage(), durationMs);
    }


    
    private ToolTestRunResult executeExecutor(ToolInfo tool, String input) {
        String script = jdbcTemplate.queryForObject(
                "SELECT COALESCE(body, '') FROM tp_tool WHERE id = ?", String.class, tool.id());
        if (script.isBlank()) {
            throw new ServiceException("The EXECUTOR tool script body is empty: fill the script body in the Edit tool dialog on the Tool management page, then start the trial run again",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("tool.run.executorScriptEmpty");
        }
        Map<String, Object> spec = parseSpec(tool);
        long budgetMs = Math.min(tool.timeoutMs(), EXECUTOR_SANDBOX_MAX_MS);

        String envelope = buildToolEnvelope(tool, script, input, budgetMs);
        long taskId = execTaskService.createToolTestRun(tool.projectId() == null ? 0L : tool.projectId(),
                envelope);

        if (!executorService.hasOnlineExecutor()) {
            return fail(tool, "executor", null,
                    "当前无可用执行器（未注册或全部离线），试跑任务已排队等待领取——执行器上线后重新试跑即可"); // no-cjk-keep: trial-run result text awaits a messageKey channel on ToolTestRunResult (ticket due 2026-12-31)
        }

        // Two clocks: the queue wait keeps its own bound, while the execution
        // budget starts when an executor claims the task, so a busy queue does not
        // eat into the sandbox run time.
        long deadline = System.currentTimeMillis() + budgetMs;
        boolean clockAnchored = false;
        while (System.currentTimeMillis() < deadline) {
            Map<String, Object> snap = jdbcTemplate.queryForList(
                    "SELECT status, log, error_detail FROM tp_exec_task WHERE id = ?", taskId)
                    .stream().findFirst().orElse(null);
            if (snap != null) {
                int status = ((Number) snap.get("status")).intValue();
                if (status == 2 && !clockAnchored) {
                    clockAnchored = true;
                    deadline = System.currentTimeMillis() + budgetMs;
                }
                if (status == 3) {
                    String out = (String) snap.get("log");
                    return ToolTestRunResult.ok(tool.id(), tool.name(),
                            out == null ? "" : out, 0L);
                }
                if (status == 4 || status == 5 || status == 6) {
                    String detail = (String) snap.get("error_detail");
                    return fail(tool, "executor", null,
                            "执行器沙箱运行失败：" + (detail == null || detail.isBlank() // no-cjk-keep: trial-run result text awaits a messageKey channel on ToolTestRunResult (ticket due 2026-12-31)
                                    ? "脚本非零退出（详情见执行任务记录）" : detail)); // no-cjk-keep: trial-run result text awaits a messageKey channel on ToolTestRunResult (ticket due 2026-12-31)
                }
            }
            try {
                Thread.sleep(EXECUTOR_POLL_INTERVAL_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return fail(tool, "timeout", BizErrorCode.AI_TIMEOUT, "沙箱试跑被中断"); // no-cjk-keep: trial-run result text awaits a messageKey channel on ToolTestRunResult (ticket due 2026-12-31)
            }
        }
        execTaskService.timeoutToolRun(taskId);
        return fail(tool, "timeout", BizErrorCode.AI_TIMEOUT,
                "执行器沙箱在 " + budgetMs + " 毫秒内未回传结果（沙箱单次限时 " // no-cjk-keep: trial-run result text awaits a messageKey channel on ToolTestRunResult (ticket due 2026-12-31)
                        + budgetMs / 1000 + " 秒，超时已终止），请精简脚本或调大该工具的执行超时后重试"); // no-cjk-keep: trial-run result text awaits a messageKey channel on ToolTestRunResult (ticket due 2026-12-31)
    }

    
    private String buildToolEnvelope(ToolInfo tool, String script, String input, long budgetMs) {
        Map<String, Object> spec = parseSpec(tool);
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("kind", "tool-test-run");
        envelope.put("toolId", tool.id());
        envelope.put("scriptEntry", stringOf(spec.get("scriptEntry")));
        envelope.put("script", script);
        envelope.put("input", input);
        envelope.put("timeoutMs", budgetMs);
        try {
            return objectMapper.writeValueAsString(envelope);
        } catch (Exception e) {
            throw new ServiceException("Failed to build the trial run envelope: the execution config or the input arguments cannot be serialized"
                    + " -- fix the script and input JSON in the Edit tool dialog on the Tool management page and retry",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("tool.run.envelopeBuildFailed");
        }
    }


    
    private ToolTestRunResult executeGenkit(ToolInfo tool, String input) {
        Map<String, Object> spec = parseSpec(tool);
        String function = stringOf(spec.get("function"));
        Map<String, Object> args = parseGenkitArgs(input);
        try {
            return ToolTestRunResult.ok(tool.id(), tool.name(), GenKit.invoke(function, args), 0L);
        } catch (ServiceException e) {
            throw new ServiceException(e.getMessage(), BizErrorCode.VALIDATION_ERROR);
        }
    }

    
    private Map<String, Object> parseGenkitArgs(String input) {
        if (input == null || input.isBlank()) {
            return Map.of();
        }
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> args = objectMapper.readValue(input, Map.class);
            return args;
        } catch (Exception e) {
            throw new ServiceException("GENKIT sample-data tool arguments must be a JSON object, use format: {\"seed\":123} or "
                    + "{\"text\":\"<text>\"}, then retry",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("tool.run.genkitArgsNotObject");
        }
    }


    /**
 * The returned seam also carries the honest outbound desensitization
 * facet ({@link McpBridgeCall}) consumed by the trace/audit single point.
 */
    private McpBridgeCall executeMcpBridge(ToolInfo tool, String input) {
        Map<String, Object> spec = parseSpec(tool);
        Long serverId = longOf(spec.get("serverId"));
        String remoteTool = stringOf(spec.get("toolName"));
        McpAssemblyServer server = serverId == null ? null
                : mcpConsumptionService.getAssemblyServers().stream()
                        .filter(s -> serverId.equals(s.serverId()))
                        .findFirst().orElse(null);
        if (server == null) {
            throw new ServiceException("MCP service " + serverId + " does not exist or is disabled"
                    + ": open the MCP services page and check the registration and enabled state of that service",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("tool.run.mcpServerMissing", serverId);
        }
        if (remoteTool == null || !server.toolNames().contains(remoteTool)) {
            throw new ServiceException("Remote tool \"" + remoteTool + "\" is not in the selected whitelist of MCP service \""
                    + server.name() + "\" (refused). Open the MCP services page, run Connection test on that service successfully,"
                    + " then tick that tool under Tool selection and retry",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("tool.run.mcpToolNotWhitelisted", remoteTool, server.name());
        }
        String endpoint = validateBridgeEndpoint(server.endpoint());
        JsonNode arguments = parseArguments(input);
        // : the body of a tools/call that leaves the platform toward an
        // external MCP server always runs through the shared outbound gate
        // (single source, fail-closed — a masking failure refuses the call,
        // it never degrades to sending the raw body).
        McpOutboundDesensitizeGate outboundGate = McpOutboundDesensitizeGate.fromRawValue(
                outboundConfigReader.getString(McpOutboundDesensitizeGate.ENFORCE_KEY, null));
        try {
            arguments = outboundGate.prepareNode(arguments, objectMapper);
        } catch (RuntimeException e) {
            // Refusal path: the body never left, so the trace facet stays
            // null ("no outbound body") instead of pretending 1 or 0.
            return new McpBridgeCall(fail(tool, "protocol", null,
                    "出站内容脱敏失败，本次调用已拒绝"), null); // no-cjk-keep: trial-run result text awaits a messageKey channel on ToolTestRunResult (ticket due 2026-12-31)
        }
        // The body handed to the MCP client is the prepared one either way;
        // the honest facet comes from the gate that prepared it (single
        // source — re-reading the config key here is banned).
        Integer outboundMasked = outboundGate.enforce() ? 1 : 0;

        McpToolCallOutcome outcome = mcpHandshakeClient.callTool(endpoint, server.auth(),
                remoteTool, arguments, Duration.ofMillis(tool.timeoutMs()));
        if (outcome.success()) {
            return new McpBridgeCall(
                    ToolTestRunResult.ok(tool.id(), tool.name(), outcome.text(), 0L),
                    outboundMasked);
        }
        return new McpBridgeCall(fail(tool, outcome.category(), null, outcome.message()),
                outboundMasked);
    }

    
    private Long mcpServerIdOf(ToolInfo tool) {
        try {
            return longOf(parseSpec(tool).get("serverId"));
        } catch (ServiceException e) {
            return null;
        }
    }

    
    private String validateBridgeEndpoint(String endpoint) {
        try {
            return endpointPolicy.validate(endpoint, "endpoint");
        } catch (ServiceException e) {
            String msg = e.getMessage() == null ? "" : e.getMessage().replaceFirst("^MCP ", "");
            throw new ServiceException("Invalid MCP bridge target endpoint: " + msg
                    + " -- change the endpoint to a reachable http/https address in the Edit MCP service dialog on the MCP services page and save again",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("tool.run.bridgeEndpointInvalid", msg);
        }
    }

    
    private JsonNode parseArguments(String input) {
        if (input == null || input.isBlank()) {
            return objectMapper.createObjectNode();
        }
        try {
            JsonNode node = objectMapper.readTree(input);
            if (node.isObject()) {
                return node;
            }
        } catch (IOException e) {
        }
        throw new ServiceException("MCP_BRIDGE trial run arguments must be a JSON object (the remote tool arguments)"
                + ", for example {\"key\":\"value\"}; fill the arguments in that shape and retry",
                BizErrorCode.VALIDATION_ERROR).withMessageKey("tool.run.bridgeArgsNotObject");
    }

    private static Long longOf(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number n) {
            return n.longValue();
        }
        try {
            return Long.parseLong(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }


    private ToolTestRunResult executeHttp(ToolInfo tool, String input, Long operatorId) {
        Map<String, Object> spec = parseSpec(tool);
        String url = doorAuthority.localize(validateTargetUrl(stringOf(spec.get("url"))));
        String authValue = resolveAuthRef(stringOf(spec.get("authRef")));

        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofMillis(tool.timeoutMs()))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(input, StandardCharsets.UTF_8));
        if (authValue != null) {
            builder.header("Authorization",
                    authValue.startsWith("Bearer ") ? authValue : "Bearer " + authValue);
        }
        // Identity travels on the trusted internal header, never inside the model-composed body:
        // a tool that reads this application's own doors has to be judged as the person who asked,
        // not as an unattributed system caller. Absent operator means no header is added, and the
        // door on the other end decides whether it can work without an identity.
        if (operatorId != null) {
            builder.header(OperatorContext.OPERATOR_ID_HEADER, String.valueOf(operatorId));
        }

        try {
            HttpResponse<InputStream> resp =
                    httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofInputStream());
            CappedBody capped = readCapped(resp.body());
            if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
                return fail(tool, "http", null, "目标服务返回 HTTP " + resp.statusCode() // no-cjk-keep: trial-run result text awaits a messageKey channel on ToolTestRunResult (ticket due 2026-12-31)
                        + "，响应：" + clipForError(capped.text(), 200)); // no-cjk-keep: trial-run result text awaits a messageKey channel on ToolTestRunResult (ticket due 2026-12-31)
            }
            if (capped.truncated()) {
                return ToolTestRunResult.ok(tool.id(), tool.name(), capped.text(), 0L);
            }
            try {
                objectMapper.readTree(capped.text());
            } catch (IOException e) {
                return fail(tool, "format", null, "目标响应不是 JSON，无法解析为工具出参。原文（截断）：" // no-cjk-keep: trial-run result text awaits a messageKey channel on ToolTestRunResult (ticket due 2026-12-31)
                        + clipForError(capped.text(), 300));
            }
            return ToolTestRunResult.ok(tool.id(), tool.name(), capped.text(), 0L);
        } catch (HttpTimeoutException e) {
            return fail(tool, "timeout", BizErrorCode.AI_TIMEOUT,
                    "目标服务在 " + tool.timeoutMs() + " 毫秒内未响应（试跑超时），" // no-cjk-keep: trial-run result text awaits a messageKey channel on ToolTestRunResult (ticket due 2026-12-31)
                            + "请检查目标地址连通性或调大该工具的执行超时"); // no-cjk-keep: trial-run result text awaits a messageKey channel on ToolTestRunResult (ticket due 2026-12-31)
        } catch (UnknownHostException e) {
            return fail(tool, "network", null, "无法连接目标服务（域名解析失败：" + e.getMessage() + "）"); // no-cjk-keep: trial-run result text awaits a messageKey channel on ToolTestRunResult (ticket due 2026-12-31)
        } catch (ConnectException e) {
            return fail(tool, "network", null, "无法连接目标服务（连接被拒绝：" + e.getMessage() // no-cjk-keep: trial-run result text awaits a messageKey channel on ToolTestRunResult (ticket due 2026-12-31)
                    + "），请检查地址与端口是否正确、服务是否已启动"); // no-cjk-keep: trial-run result text awaits a messageKey channel on ToolTestRunResult (ticket due 2026-12-31)
        } catch (IOException e) {
            return fail(tool, "network", null, "无法连接目标服务（" + e.getMessage() + "）"); // no-cjk-keep: trial-run result text awaits a messageKey channel on ToolTestRunResult (ticket due 2026-12-31)
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return fail(tool, "network", null, "试跑被中断"); // no-cjk-keep: trial-run result text awaits a messageKey channel on ToolTestRunResult (ticket due 2026-12-31)
        }
    }

    
    private CappedBody readCapped(InputStream in) throws IOException {
        try (InputStream stream = in) {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            int n;
            while (buf.size() < MAX_OUTPUT_BYTES + 1 && (n = stream.read(chunk)) != -1) {
                int room = MAX_OUTPUT_BYTES + 1 - buf.size();
                buf.write(chunk, 0, Math.min(n, room));
            }
            if (buf.size() <= MAX_OUTPUT_BYTES) {
                return new CappedBody(buf.toString(StandardCharsets.UTF_8), false);
            }
            String cut = new String(buf.toByteArray(), 0, MAX_OUTPUT_BYTES, StandardCharsets.UTF_8);
            return new CappedBody(cut + TRUNCATED_SUFFIX, true);
        }
    }


    private void recordTraceAndAudit(Long operatorId, Long taskId, ToolInfo tool, String input,
                                     ToolTestRunResult result, long durationMs, Long serverId,
                                     Integer outboundMasked,
                                     String caller, String action) {
        mcpConsumptionService.recordInvocations(List.of(new McpInvocationInput(
                caller, operatorId, taskId, tool.id(), serverId, tool.name(),
                result.success() ? 1 : 0, durationMs, result.errorMessage(), input,
                // Honest outbound facet of the MCP_BRIDGE branch (1 scrubbed /
                // 0 explicit downgrade / null = no outbound body left: the
                // other execution shapes and every refusal path keep null).
                outboundMasked)));

        Map<String, Object> after = new LinkedHashMap<>();
        after.put("id", tool.id());
        after.put("name", tool.name());
        after.put("success", result.success());
        after.put("durationMs", durationMs);
        if (taskId != null) {
            after.put("taskId", taskId);
        }
        if (result.errorCategory() != null) {
            after.put("errorCategory", result.errorCategory());
        }
        if (result.errorMessage() != null) {
            after.put("errorMessage", clipForError(result.errorMessage(), ERROR_MAX));
        }
        auditLogService.record(new AuditLogInput(operatorId, tool.projectId(), "tool",
                String.valueOf(tool.id()), action, null, after));
    }

    // ---- helpers ----

    private Map<String, Object> parseSpec(ToolInfo tool) {
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> spec = objectMapper.readValue(tool.execSpecJson(), Map.class);
            return spec;
        } catch (Exception e) {
            throw new ServiceException("The tool execution config is not a valid JSON object: fix the execution config field "
                    + "in the Edit tool dialog on the Tool management page, then retry",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("tool.run.specNotJsonObject");
        }
    }

    
    private String validateTargetUrl(String raw) {
        try {
            return endpointPolicy.validate(raw, "url");
        } catch (ServiceException e) {
            String msg = e.getMessage() == null ? "" : e.getMessage().replaceFirst("^MCP ", "");
            throw new ServiceException("Invalid tool execution target URL: " + msg
                    + " - fix the url field in the execution config of the Edit tool dialog on the Tool management page, then retry",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("tool.run.targetUrlInvalid", msg);
        }
    }

    
    private String resolveAuthRef(String authRef) {
        if (authRef == null || authRef.isBlank()) {
            return null;
        }
        return configCacheHolder.get(AUTH_REF_KEY_PREFIX + authRef.trim());
    }

    private ToolTestRunResult fail(ToolInfo tool, String category, Integer code, String message) {
        return ToolTestRunResult.fail(tool.id(), tool.name(), category, code, message, 0L);
    }

    private static String stringOf(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    
    private static String clipForError(String text, int max) {
        if (text == null || text.length() <= max) {
            return text;
        }
        return text.substring(0, max) + "…";
    }
}
