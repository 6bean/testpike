package com.sixbean.testpike.aiservice.explore.domain.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.aichat.domain.component.AiCtxConfigResolver;
import com.sixbean.testpike.aiservice.explore.infrastructure.remote.ExploreEvidenceGateway;
import com.sixbean.testpike.aiservice.explore.infrastructure.remote.ExploreSessionBrief;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.ToolFcAssemblyRemoteItem;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatCompletionRequest;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatMessage;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatToolDef;
import com.sixbean.testpike.aiservice.llm.domain.LlmChatResult;
import com.sixbean.testpike.aiservice.llm.domain.LlmToolCall;
import com.sixbean.testpike.aiservice.llm.domain.component.AiCallLogWriter;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmProperties;
import com.sixbean.testpike.aiservice.llm.domain.component.LoopContextFitting;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import com.sixbean.testpike.aiservice.tool.domain.component.ClarifyAskBridge;
import com.sixbean.testpike.aiservice.tool.domain.component.LlmFunctionCalling;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.aiservice.tool.domain.component.ToolDispatcher;
import com.sixbean.testpike.aiservice.taskstream.domain.component.TaskProcessEvent;
import com.sixbean.testpike.aiservice.taskstream.domain.component.TaskProcessEventStore;
import com.sun.net.httpserver.HttpExchange;
import com.sixbean.testpike.aiservice.support.CoreStubHttp;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;


class ExploreLoopKernelTest {

    private static final long SESSION_ID = 77L;
    private static final long PROJECT_ID = 1L;
    private static final long ACTOR_ID = 7L;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static HttpServer server;
    private static String baseUrl;
    private static final List<String> ACT_CALLS = new CopyOnWriteArrayList<>();
    private static final List<String> ACT_BODIES = new CopyOnWriteArrayList<>();
    private static final List<String> STEP_CALLS = new CopyOnWriteArrayList<>();
    private static final List<String> STEP_BODIES = new CopyOnWriteArrayList<>();
    private static final List<String> STATUS_CALLS = new CopyOnWriteArrayList<>();
    private static final List<String> STATUS_BODIES = new CopyOnWriteArrayList<>();
    private static final List<String> STATS_BODIES = new CopyOnWriteArrayList<>();
    private static final List<String> GRANT_QUERIES = new CopyOnWriteArrayList<>();
    private static final List<String> EVIDENCE_PUTS = new CopyOnWriteArrayList<>();
    private static final List<String> INVOKE_CALLS = new CopyOnWriteArrayList<>();
 
    private static final List<String> TASK_POLL_CALLS = new CopyOnWriteArrayList<>();
    
    private static volatile String assemblyJson = "{\"code\":\"0\",\"msg\":\"ok\",\"data\":[]}";
    
    private static volatile String taskJson = buildTaskJson(3, null,
            "[\"1/explore/202609/shot-9001.png\"]");
    
    private static final Deque<String> TASK_JSON_QUEUE = new ConcurrentLinkedDeque<>();
    /** Step stub conflict switch (true = core answers 40904 (duplicate seq), simulating a redelivered replay). */
    private static volatile boolean stepConflict;

    @BeforeAll
    static void startStub() throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        baseUrl = "http://localhost:" + server.getAddress().getPort();
        server.createContext("/internal/explore/sessions/", ExploreLoopKernelTest::handleSessions);
        server.createContext("/internal/tools/", ExploreLoopKernelTest::handleTools);
        server.createContext("/internal/executors/tasks/", ExploreLoopKernelTest::handleExecTask);
        server.createContext("/evidence/put", ExploreLoopKernelTest::handleEvidencePut);
        server.createContext("/internal/page-write-profiles/",
                ExploreLoopKernelTest::handleRiskPages);
        server.createContext("/internal/prompt-templates/", CoreStubHttp::respondAbsentConfig);
        server.createContext("/internal/projects/", CoreStubHttp::respondAbsentConfig);
        server.createContext("/internal/configs/", CoreStubHttp::respondAbsentConfig);
        server.start();
    }

    /** Write-risk door stub (GET /internal/page-write-profiles/risk-pages):
     * an empty ledger keeps the clean-page path intact for these cases. */
    private static void handleRiskPages(HttpExchange exchange) throws IOException {
        writeJson(exchange, "{\"code\":\"0\",\"msg\":\"ok\",\"data\":[]}");
    }

    private static void handleExecTask(HttpExchange exchange) throws IOException {
        TASK_POLL_CALLS.add(exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath());
        String next = TASK_JSON_QUEUE.isEmpty() ? taskJson : TASK_JSON_QUEUE.poll();
        writeJson(exchange, next);
    }

    @AfterAll
    static void stopStub() {
        if (server != null) {
            server.stop(0);
        }
    }

    @BeforeEach
    void reset() {
        ACT_CALLS.clear();
        ACT_BODIES.clear();
        STEP_CALLS.clear();
        STEP_BODIES.clear();
        STATUS_CALLS.clear();
        STATUS_BODIES.clear();
        STATS_BODIES.clear();
        GRANT_QUERIES.clear();
        EVIDENCE_PUTS.clear();
        INVOKE_CALLS.clear();
        TASK_POLL_CALLS.clear();
        TASK_JSON_QUEUE.clear();
        assemblyJson = "{\"code\":\"0\",\"msg\":\"ok\",\"data\":[]}";
        taskJson = buildTaskJson(3, null, "[\"1/explore/202609/shot-9001.png\"]");
        stepConflict = false;
    }

    
    private static String buildTaskJson(int status, String errorDetail, String screenshotsJson) {
        return buildTaskJson(status, errorDetail, screenshotsJson, null, null);
    }

 
    private static String buildTaskJson(int status, String errorDetail, String screenshotsJson,
                                        String timelineArtifactKey, String evidenceScreenshotKey) {
        try {
            Map<String, Object> timelineEntry = new LinkedHashMap<>();
            timelineEntry.put("stepNo", 1);
            timelineEntry.put("action", "snapshot");
            timelineEntry.put("startAt", "2026-09-14T15:00:00");
            timelineEntry.put("endAt", "2026-09-14T15:00:01");
            timelineEntry.put("status", "ok");
            timelineEntry.put("detail", "页面下单列表可见提交按钮"); // no-cjk-keep: timeline detail is the CJK observation corpus replayed to the model
            timelineEntry.put("screenshotKey", null);
            if (timelineArtifactKey != null) {
                timelineEntry.put("artifactKey", timelineArtifactKey);
            }
            if (evidenceScreenshotKey != null) {
                timelineEntry.put("evidence", Map.of("screenshot", evidenceScreenshotKey));
            }
            return ExploreTaskRowFixture.taskRowJson(status, errorDetail,
                    MAPPER.writeValueAsString(List.of(timelineEntry)), screenshotsJson,
                    1234, "2026-09-14T15:00:00", "2026-09-14T15:00:01", "2026-09-14T14:59:59");
        } catch (Exception e) {
            throw new IllegalStateException("failed to assemble stub task json", e);
        }
    }

    private static void handleSessions(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        if (path.endsWith("/acts")) {
            ACT_CALLS.add(exchange.getRequestMethod() + " " + path);
            ACT_BODIES.add(readBody(exchange));
            writeJson(exchange, "{\"code\":\"0\",\"msg\":\"ok\",\"data\":9001}");
            return;
        }
        if (path.endsWith("/steps")) {
            STEP_CALLS.add(exchange.getRequestMethod() + " " + path);
            STEP_BODIES.add(readBody(exchange));
            if (stepConflict) {
                writeJson(exchange, "{\"code\":\"40904\",\"msg\":\"步序 1 已存在（重复回写）\"" // no-cjk-keep: simulated core duplicate-seq refusal payload is business data
                        + ",\"data\":null}");
                return;
            }
            writeJson(exchange, "{\"code\":\"0\",\"msg\":\"ok\",\"data\":null}");
            return;
        }
        if (path.endsWith("/status")) {
            STATUS_CALLS.add(exchange.getRequestMethod() + " " + path);
            STATUS_BODIES.add(readBody(exchange));
            writeJson(exchange, "{\"code\":\"0\",\"msg\":\"ok\",\"data\":null}");
            return;
        }
        if (path.endsWith("/stats")) {
            STATS_BODIES.add(readBody(exchange));
            writeJson(exchange, "{\"code\":\"0\",\"msg\":\"ok\",\"data\":null}");
            return;
        }
        if (path.endsWith("/evidence-grant")) {
            GRANT_QUERIES.add(exchange.getRequestURI().getRawQuery());
            writeJson(exchange, "{\"code\":\"0\",\"msg\":\"ok\",\"data\":{\"sessionId\":"
                    + SESSION_ID + ",\"objectKey\":\"1/explore/202609/abc-"
                    + Math.abs(GRANT_QUERIES.size()) + "-dom.txt\",\"uploadUrl\":\""
                    + baseUrl + "/evidence/put\"}}");
            return;
        }
        writeJson(exchange, "{\"code\":\"40401\",\"msg\":\"unexpected stub path " + path + "\",\"data\":null}");
    }

    private static void handleTools(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        if (path.endsWith("/assembly")) {
            writeJson(exchange, assemblyJson);
            return;
        }
        INVOKE_CALLS.add(exchange.getRequestMethod() + " " + path);
        readBody(exchange);
        writeJson(exchange, "{\"code\":\"0\",\"msg\":\"ok\",\"data\":{\"toolId\":11,"
                + "\"toolName\":\"kb_http\",\"success\":true,\"output\":\"{\\\"data\\\":1}\","
                + "\"errorCategory\":null,\"errorMessage\":null,\"errorCode\":null,\"durationMs\":9}}");
    }

    private static void handleEvidencePut(HttpExchange exchange) throws IOException {
        EVIDENCE_PUTS.add(exchange.getRequestMethod() + " "
                + exchange.getRequestHeaders().getFirst("Content-Type"));
        readBody(exchange);
        exchange.sendResponseHeaders(200, -1);
        exchange.close();
    }

    private static String readBody(HttpExchange exchange) throws IOException {
        return new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
    }

    private static void writeJson(HttpExchange exchange, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private final LlmFallbackChain chain = mock(LlmFallbackChain.class);
    private final AiCallLogWriter aiCallLog = mock(AiCallLogWriter.class);
    private final Deque<LlmChatResult> script = new ArrayDeque<>();
    private final List<ChatCompletionRequest> sentRequests = new ArrayList<>();

    private ExploreLoopKernel kernel() {
        // Single build point (R40): the no-seam case is the explicit identity
        // fitting, never a second constructor copy of the collaborator list.
        return kernel(com.sixbean.testpike.aiservice.llm.domain.component.LoopContextFitting.NONE);
    }

    /** Same kernel with an explicit per-round budget fitting seam (AP-2 seam test). */
    private ExploreLoopKernel kernel(
            com.sixbean.testpike.aiservice.llm.domain.component.LoopContextFitting fitting) {
        return kernel(fitting, null);
    }

    /** Kernel with an explicit tool-result budget folder seam (AP-1 built-in fold test). */
    private ExploreLoopKernel kernel(
            com.sixbean.testpike.aiservice.llm.domain.component.LoopContextFitting fitting,
            com.sixbean.testpike.aiservice.tool.domain.component.ToolResultBudgetFolder folder) {
        CoreGateway gateway = new CoreGateway(baseUrl);
        LlmProperties routerProps = new LlmProperties();
        routerProps.setModel("route-test-model");
        return new ExploreLoopKernel(chain,
                new ProjectLlmRouter(gateway, routerProps),
                new ExploreBuiltinToolCatalog(MAPPER),
                new LlmFunctionCalling(gateway, MAPPER),
                new ToolDispatcher(gateway, MAPPER),
                new ExploreEvidenceGateway(gateway, RestClient.builder()),
                gateway, aiCallLog, MAPPER, fitting, folder);
    }

    /**
 * AP-2 per-round seam : the
 * budget fitting must run before EVERY provider round (one judgement per
 * round, never one pre-loop pass), receive the decorated packet plus the
 * project segment, and what the provider finally gets must be the fitted
 * output — a silently bypassed seam (regression to NONE, or a fit call moved
 * out of the round loop) turns this red.
 */
    @Test
    void budgetFittingJudgedPerRoundAndProviderReceivesFittedPackets() {
        List<ChatCompletionRequest> fittedPackets = new ArrayList<>();
        List<Long> fittedProjects = new ArrayList<>();
        com.sixbean.testpike.aiservice.llm.domain.component.LoopContextFitting seamSpy =
                (request, projectId) -> {
                    fittedPackets.add(request);
                    fittedProjects.add(projectId);
                    List<ChatMessage> marked = new ArrayList<>(request.messages());
                    ChatMessage head = marked.get(0);
                    marked.set(0, new ChatMessage(head.role(),
                            head.textContent() + "[fit" + fittedPackets.size() + "]"));
                    return new ChatCompletionRequest(request.model(), List.copyOf(marked),
                            request.temperature(), request.maxTokens(), request.tools(),
                            request.toolChoice());
                };
        scriptChain();
        script.add(withTools(new LlmToolCall("c1", "page-snapshot",
                "{\"url\":\"http://localhost:5173/list\"}")));
        script.add(finalAnswer("GOAL_REACHED 两轮循环已验证")); // no-cjk-keep: answer tail text is CJK corpus the kernel may echo into the report

        kernel(seamSpy).run(session("{\"maxSteps\":30,\"maxPages\":10,\"noProgressLimit\":3}"),
                ACTOR_ID);

        assertEquals(2, sentRequests.size(), "fixture runs two rounds (action + goal), outbound=" + sentRequests.size());
        assertEquals(2, fittedPackets.size(),
                "budget fitting must be judged once per round (two rounds = two judgements, never one pre-loop pass), actual=" + fittedPackets.size());
        assertEquals(List.of(PROJECT_ID, PROJECT_ID), fittedProjects,
                "fitting judgement must carry the project slice (budget keys route per project)");
        assertNotNull(fittedPackets.get(0).tools(),
                "judgement runs on the decorated packet (FC tool declarations already in place), otherwise oversized-packet estimation skews");
        assertTrue(sentRequests.get(0).messages().get(0).textContent().contains("[fit1]"),
                "round 1 outbound packet must be the fitted output, actual=" + sentRequests.get(0).messages().get(0).textContent());
        assertTrue(sentRequests.get(1).messages().get(0).textContent().contains("[fit2]"),
                "round 2 outbound packet must be that round's fitted output (never reuse the round 1 result), actual="
                        + sentRequests.get(1).messages().get(0).textContent());
    }

    /**
     * Budget-refuse posture (CTXCURVE r9 root cause, L2): the per-round
     * LoopContextBudgetGate throws ServiceException(41301) when a packet stays
     * over the prompt limit after folding. Letting that refuse propagate out of
     * the consumer hands it to the stateless MQ retry, which re-runs the whole
     * exploration and dies on the duplicate step write-back — the session never
     * reaches a terminal state and the refusal never reaches the report. The
     * kernel must terminalize the run HERE (status + stats report naming the
     * refusal reason) so the message is acked exactly once.
     */
    @Test
    void budgetRefuseTerminalizesRunInsteadOfPropagatingToMqRetry() {
        LoopContextFitting refusing = (request, projectId) -> {
            throw new ServiceException("对话上下文超出模型上限（实际 99999 tokens > 上限 1），" // no-cjk-keep: simulated product refusal text the kernel may echo into the report
                    + "无法继续本轮对话，请新开对话或缩短本轮输入", BizErrorCode.AI_PROMPT_TOO_LARGE); // no-cjk-keep: continuation of the simulated product refusal text
        };
        kernel(refusing).run(session("{\"maxSteps\":30,\"maxPages\":10,\"noProgressLimit\":3}"),
                ACTOR_ID);
        assertEquals(1, STATUS_BODIES.size(), "refusal must terminalize the run (exactly one status write-back)");
        assertTrue(STATUS_BODIES.get(0).contains("\"status\":4"),
                "budget refusal terminalizes as partial(4), actual=" + STATUS_BODIES.get(0));
        assertEquals(1, STATS_BODIES.size(), "stats report must be written back before terminalizing");
        assertTrue(STATS_BODIES.get(0).contains("本次自动浏览提前结束"), // no-cjk-keep: report literal emitted verbatim by ExploreLoopKernel
                "report must name the early-stop reason on the user-facing side, actual=" + STATS_BODIES.get(0));
        verify(chain, never()).chat(any(), anyLong(), any());
    }

    /**
     * Step write-back re-entry (CTXCURVE r9 second defect): when a retried or
     * replayed delivery re-records a seq core already journaled, core answers
     * 40904 (duplicate step seq). That is NOT a run failure — the step fact is on the
     * books — so the kernel skips the duplicate write and keeps looping.
     * Propagating it would wedge every transient mid-run failure into the DLQ
     * with the session stuck non-terminal.
     */
    @Test
    void duplicateStepWriteBackIsSkippedAndRunContinues() {
        scriptChain();
        script.add(withTools(new LlmToolCall("c1", "page-snapshot",
                "{\"url\":\"http://localhost:5173/list\"}")));
        script.add(finalAnswer("GOAL_REACHED 重复步序已跳过")); // no-cjk-keep: answer tail text is CJK corpus the kernel may echo into the report
        stepConflict = true;

        kernel().run(session("{\"maxSteps\":30,\"maxPages\":10,\"noProgressLimit\":3}"),
                ACTOR_ID);

        assertEquals(1, STATUS_BODIES.size(), "duplicate-seq conflict must not abort the run; the terminal state is still written");
        assertTrue(STATUS_BODIES.get(0).contains("\"status\":2"),
                "goal reached terminalizes as done(2), actual=" + STATUS_BODIES.get(0));
    }

    /**
     * Seam-less default = send-as-built identity fitting: the kernel built
     * with LoopContextFitting.NONE must hand the provider exactly what the
     * loop built, keeping existing fixtures byte-compatible with no fold section.
     */
    @Test
    void defaultFittingSendsBuiltPacketWithoutFolding() {
        scriptChain();
        script.add(finalAnswer("GOAL_REACHED 单轮即终")); // no-cjk-keep: answer tail text is CJK corpus the kernel may echo into the report

        kernel().run(session(null), ACTOR_ID);

        assertEquals(1, sentRequests.size(), "run terminalizes in one round, actual=" + sentRequests.size());
        String head = sentRequests.get(0).messages().get(0).textContent();
        assertTrue(head.indexOf("[fit") < 0 && head.indexOf("已压缩") < 0, // no-cjk-keep: absence guard against the product fold-section marker wording
                "default fitting sends the built packet unchanged (NONE identity), no fold section allowed, actual=" + head);
    }

    private void scriptChain() {
        when(chain.chat(any(), anyLong(), any())).thenAnswer(inv -> {
            sentRequests.add(inv.getArgument(0));
            LlmChatResult next = script.poll();
            if (next == null) {
                throw new AssertionError("provider script exhausted (the run must not request a further round)");
            }
            return next;
        });
    }

    
    private static ExploreSessionBrief session(String budgetSnapshot) {
        return new ExploreSessionBrief(SESSION_ID, PROJECT_ID, "摸清下单流程", // no-cjk-keep: goal description is CJK business corpus routed verbatim into the user message
                "http://localhost:5173", 1, 0, 0, 0L, null, ACTOR_ID, budgetSnapshot);
    }

    /** Session already carrying step books from a paused round. */
    private static ExploreSessionBrief session(int status, int stepsUsed, int pagesVisited) {
        return new ExploreSessionBrief(SESSION_ID, PROJECT_ID, "摸清下单流程", // no-cjk-keep: goal description is CJK business corpus routed verbatim into the user message
                "http://localhost:5173", status, stepsUsed, pagesVisited, 0L, null,
                ACTOR_ID, null);
    }

    private static ToolFcAssemblyRemoteItem item(long id, String name, int kind, boolean write) {
        return new ToolFcAssemblyRemoteItem(id, name, 2, kind, "{\"type\":\"object\"}", 5000, write);
    }

    private static void setAssembly(ToolFcAssemblyRemoteItem... items) throws Exception {
        assemblyJson = "{\"code\":\"0\",\"msg\":\"ok\",\"data\":"
                + MAPPER.writeValueAsString(List.of(items)) + "}";
    }

    private static LlmChatResult withTools(LlmToolCall... calls) {
        return new LlmChatResult("", "mock", "mock-model", 10, 20, 1L, List.of(calls));
    }

    private static LlmChatResult finalAnswer(String content) {
        return new LlmChatResult(content, "mock", "mock-model", 10, 20, 1L, null);
    }

    
    @Test
    void builtinActGoesSubmitChainWithStepEvidenceBackfillAndGoalMarksDone() throws Exception {
        scriptChain();
        script.add(withTools(new LlmToolCall("c1", "page-snapshot",
                "{\"url\":\"http://localhost:5173/list\"}")));
        script.add(finalAnswer("GOAL_REACHED 列表页搜索已验证")); // no-cjk-keep: answer tail text is CJK corpus the kernel may echo into the report

        kernel().run(session("{\"maxSteps\":30,\"maxPages\":10,\"noProgressLimit\":3}"),
                ACTOR_ID);

        assertEquals(List.of("POST /internal/explore/sessions/77/acts"), ACT_CALLS,
                "builtin exploration acts must POST the acts submit chain (core ExploreActInput contract)");
        String actBody = ACT_BODIES.get(0);
        assertTrue(actBody.contains("\"actionJson\""), "envelope body field must be actionJson, actual=" + actBody);
        assertTrue(actBody.contains("explore-act"), "envelope kind=explore-act, actual=" + actBody);
        assertTrue(actBody.contains("page-snapshot"), "envelope action passes through, actual=" + actBody);
        assertTrue(actBody.contains("http://localhost:5173/list"), "envelope url passes through, actual=" + actBody);

        assertEquals(1, STEP_BODIES.size(), "each step is written back one by one");
        String step = STEP_BODIES.get(0);
        assertTrue(step.contains("\"seq\":1"), "seq=1, actual=" + step);
        assertTrue(step.contains("page-snapshot"), "stepAction carries the action name");
        assertTrue(step.contains("domSnapshotKey"), "domSnapshotKey backfills through the evidence gateway");
        assertTrue(step.contains("abc-1-dom.txt"), "key equals the grant-issued objectKey verbatim");
        JsonNode rec = MAPPER.readTree(step);
        assertEquals("1/explore/202609/shot-9001.png", rec.path("screenshotKey").asText(null),
                "screenshotKey reads the first key of the screenshots array via the read path, actual=" + step);
        JsonNode res = MAPPER.readTree(rec.path("stepResult").asText());
        assertTrue(res.path("ok").asBoolean(), "stepResult observation ok=true, actual=" + res);
        assertTrue(res.path("observation").asText().contains("页面下单列表可见提交按钮"), // no-cjk-keep: asserted against the same CJK detail corpus fixture
                "stepsTimeline detail composes into the observation backfilled to the LLM, actual=" + res);
        assertEquals(1, TASK_POLL_CALLS.size(),
                "the read path must be polled exactly once after submit (stops at the terminal frame), actual=" + TASK_POLL_CALLS);
        assertEquals("GET /internal/executors/tasks/9001", TASK_POLL_CALLS.get(0),
                "read path reuses the existing core GET /internal/executors/tasks/{id} (zero core change)");
        assertEquals(1, EVIDENCE_PUTS.size(), "evidence PUT really direct-uploads once");
        assertTrue(GRANT_QUERIES.get(0).contains("kind=dom_snapshot"),
                "grant query pins the kind, actual=" + GRANT_QUERIES.get(0));

        assertEquals(List.of("PUT /internal/explore/sessions/77/status"), STATUS_CALLS);
        assertTrue(STATUS_BODIES.get(0).contains("\"status\":2"),
                "goalReached terminalizes as done(2), actual=" + STATUS_BODIES.get(0));
        assertEquals(1, STATS_BODIES.size(), "stats report is written back before exit (budget exhausted still reports)");
        assertTrue(STATS_BODIES.get(0).contains("reportMd"), "partial/full reports persist through the stats chain");
    }

    /**
     * AP-1(1) built-in act fold seam (L4 r19 defect: anchored=0/33): the
     * page-snapshot observation backfills OUTSIDE the dispatcher, so it must
     * still pass the single tool-block budget gate — an oversized observation
     * reaches the wire as a head/tail window carrying the retrieval anchor,
     * and the verbatim full text goes to the externalizer seam.
     */
    @Test
    void oversizedBuiltinObservationFoldedWithAnchorPointerOnToolWire() throws Exception {
        AiCtxConfigResolver resolver = mock(AiCtxConfigResolver.class);
        when(resolver.toolBlockMaxTokens()).thenReturn(120);
        java.util.concurrent.atomic.AtomicReference<String> stored =
                new java.util.concurrent.atomic.AtomicReference<>();
        com.sixbean.testpike.aiservice.tool.domain.component.ToolResultExternalizer
                externalizer = (full, taskId, projectId) -> {
                    stored.set(full);
                    return "anch-kernel-77";
                };
        com.sixbean.testpike.aiservice.tool.domain.component.ToolResultBudgetFolder folder =
                new com.sixbean.testpike.aiservice.tool.domain.component
                        .ToolResultBudgetFolder(resolver,
                        java.util.Optional.of(externalizer));
        TASK_JSON_QUEUE.add(buildTaskJson(3, "X".repeat(4000),
                "[\"1/explore/202609/shot-9001.png\"]"));
        scriptChain();
        script.add(withTools(new LlmToolCall("c1", "page-snapshot",
                "{\"url\":\"http://localhost:5173/list\"}")));
        script.add(finalAnswer("GOAL_REACHED 折叠观测已核验")); // no-cjk-keep: answer tail text is CJK corpus the kernel may echo into the report

        kernel(com.sixbean.testpike.aiservice.llm.domain.component.LoopContextFitting.NONE,
                folder).run(session("{\"maxSteps\":30,\"maxPages\":10,\"noProgressLimit\":3}"),
                ACTOR_ID);

        String toolWire = sentRequests.stream()
                .flatMap(r -> r.messages().stream())
                .filter(m -> "tool".equals(m.role()))
                .map(m -> m.content() == null ? "" : m.content())
                .collect(java.util.stream.Collectors.joining("\n"));
        assertTrue(toolWire.contains("全文已落盘 anchor=anch-kernel-77"), // no-cjk-keep: fold marker literal emitted by ToolResultBudgetFolder
                "oversized builtin observation must reach the wire folded with an anchor pointer, actual=" + toolWire);
        assertNotNull(stored.get(), "externalizer must receive the pre-fold full text");
        assertTrue(stored.get().contains("XXXX"), "externalized text is the verbatim observation body");
    }

    
    @Test
    void goalMarkerTakesPriorityAndAchievedRoundSkipsActions() {
        scriptChain();
        script.add(new LlmChatResult("GOAL_REACHED", "mock", "mock-model", 10, 20, 1L,
                List.of(new LlmToolCall("c1", "assert", "{\"url\":\"http://a/x\"}"))));

        kernel().run(session("{\"maxSteps\":1,\"maxPages\":10,\"noProgressLimit\":3}"),
                ACTOR_ID);

        assertEquals(0, ACT_CALLS.size(), "goal priority: the actions of that round never execute");
        assertTrue(STATUS_BODIES.get(0).contains("\"status\":2"),
                "goal priority terminalizes as done(2), actual=" + STATUS_BODIES.get(0));
    }

    
    @Test
    void maxStepsTruncatesRunAndTerminalizesAsBudgetStop() {
        scriptChain();
        script.add(withTools(new LlmToolCall("c1", "page-snapshot", "{\"url\":\"http://a/1\"}")));
        script.add(withTools(new LlmToolCall("c2", "page-snapshot", "{\"url\":\"http://a/2\"}")));

        kernel().run(session("{\"maxSteps\":2,\"maxPages\":10,\"noProgressLimit\":3}"),
                ACTOR_ID);

        assertEquals(2, ACT_CALLS.size(), "maxSteps=2 truncates at exactly 2 actions");
        assertEquals(2, STEP_CALLS.size(), "exactly 2 step write-backs");
        assertTrue(STATUS_BODIES.get(0).contains("\"status\":3"),
                "budget exhausted terminalizes as budget-stop(3), never as failure, actual=" + STATUS_BODIES.get(0));
    }

 
    @Test
    void repeatedSamePageReachesNoProgressThresholdAndTerminalizesAsPartial() {
        scriptChain();
        script.add(withTools(new LlmToolCall("c1", "click-path", "{\"url\":\"http://a/same\"}")));
        script.add(withTools(new LlmToolCall("c2", "click-path", "{\"url\":\"http://a/same\"}")));
        script.add(withTools(new LlmToolCall("c3", "click-path", "{\"url\":\"http://a/same\"}")));

        kernel().run(session("{\"maxSteps\":30,\"maxPages\":10,\"noProgressLimit\":2}"),
                ACTOR_ID);

        assertEquals(3, ACT_CALLS.size(), "threshold 2: step 1 counts a new page, steps 2-3 hit the same-page cap and terminate");
        assertTrue(STATUS_BODIES.get(0).contains("\"status\":4"),
                "no progress terminalizes as partial(4), actual=" + STATUS_BODIES.get(0));
    }

    
    @Test
    void projectToolGoesDispatcherInvokeAndSkipsExploreSubmitChain() throws Exception {
        setAssembly(item(11, "kb_http", 1, false));
        scriptChain();
        script.add(withTools(new LlmToolCall("c1", "kb_http", "{\"q\":\"登录\"}"))); // no-cjk-keep: tool query value is CJK business corpus passed to the invoke body
        script.add(finalAnswer("GOAL_REACHED"));

        kernel().run(session("{\"maxSteps\":30,\"maxPages\":10,\"noProgressLimit\":3}"),
                ACTOR_ID);

        assertEquals(List.of("POST /internal/tools/11/invoke"), INVOKE_CALLS,
                "assembled HTTP tools must route through the Dispatcher to core invoke (never the explore submit chain)");
        assertEquals(0, ACT_CALLS.size(), "non-builtin actions produce zero acts outbound calls");
        assertEquals(1, STEP_BODIES.size(), "tool steps also journal a step write-back");
    }

    
    @Test
    void writeToolRefusedWithoutTicketAndLoopContinues() throws Exception {
        setAssembly(item(12, "kb_write", 1, true));
        scriptChain();
        script.add(withTools(new LlmToolCall("c1", "kb_write", "{\"q\":\"x\"}")));
        script.add(finalAnswer("GOAL_REACHED"));

        kernel().run(session("{\"maxSteps\":30,\"maxPages\":10,\"noProgressLimit\":3}"),
                ACTOR_ID);

        assertEquals(0, INVOKE_CALLS.size(), "an x-write tool without a ticket refuses by default with zero outbound");
        assertEquals(0, ACT_CALLS.size(), "non-builtin names never enter the submit chain");
        assertEquals(1, STEP_BODIES.size(), "a refusal still journals one observation (the loop continues after backfill)");
        assertTrue(STEP_BODIES.get(0).contains("写语义") || STEP_BODIES.get(0).contains("x-write"), // no-cjk-keep: refusal wording literal comes from the ToolDispatcher write-semantic refuse message
                "stepResult carries the refusal reason in model-readable wording, actual=" + STEP_BODIES.get(0));
        assertTrue(STATUS_BODIES.get(0).contains("\"status\":2"), "the loop continues until the goal");
    }

    
    @Test
    void finalAnswerWithoutMarkerTerminalizesAsPartialWithoutSpinning() {
        scriptChain();
        script.add(finalAnswer("我没有任何可做的了")); // no-cjk-keep: model answer corpus without the goal marker

        kernel().run(session("{\"maxSteps\":30,\"maxPages\":10,\"noProgressLimit\":3}"),
                ACTOR_ID);

        assertEquals(0, ACT_CALLS.size(), "a round without tools issues no outbound calls");
        assertEquals(0, STEP_CALLS.size(), "no action means no step write-back");
        assertTrue(STATUS_BODIES.get(0).contains("\"status\":4"),
                "no actionable answer terminalizes as partial(4), actual=" + STATUS_BODIES.get(0));
    }

    
    @Test
    void executionFailureBackfillsReadableObservationAndLoopSurvives() throws Exception {
        taskJson = buildTaskJson(4, "定位器未匹配到提交按钮", "[]"); // no-cjk-keep: errorDetail is the CJK failure corpus replayed verbatim into the observation
        scriptChain();
        script.add(withTools(new LlmToolCall("c1", "click-path",
                "{\"url\":\"http://a/1\",\"target\":{\"css\":\"#submit\"}}")));
        script.add(finalAnswer("GOAL_REACHED 已观察到失败现场")); // no-cjk-keep: answer tail text is CJK corpus the kernel may echo into the report

        kernel().run(session("{\"maxSteps\":30,\"maxPages\":10,\"noProgressLimit\":3}"),
                ACTOR_ID);

        assertEquals(1, TASK_POLL_CALLS.size(), "a failed terminal frame also stops the polling once");
        JsonNode rec = MAPPER.readTree(STEP_BODIES.get(0));
        assertTrue(rec.path("screenshotKey").isNull(), "an empty screenshots array keeps the key null");
        JsonNode res = MAPPER.readTree(rec.path("stepResult").asText());
        assertEquals(false, res.path("ok").asBoolean(), "a failed terminal frame backfills ok=false");
        assertTrue(res.path("observation").asText().contains("定位器未匹配到提交按钮"), // no-cjk-keep: asserted against the same CJK errorDetail corpus fixture
                "errorDetail enters the observation so the model can correct course, actual=" + res);
        assertTrue(STATUS_BODIES.get(0).contains("\"status\":2"), "the loop continues until the goal");
    }

    
    @Test
    void pollingUntilTerminalFrameBackfillsScreenshotKey() throws Exception {
        TASK_JSON_QUEUE.add(buildTaskJson(2, null, "[]"));
        TASK_JSON_QUEUE.add(buildTaskJson(3, null, "[\"1/explore/202609/shot-9002.png\"]"));
        scriptChain();
        script.add(withTools(new LlmToolCall("c1", "page-snapshot", "{\"url\":\"http://a/1\"}")));
        script.add(finalAnswer("GOAL_REACHED"));

        kernel().run(session("{\"maxSteps\":30,\"maxPages\":10,\"noProgressLimit\":3}"),
                ACTOR_ID);

        assertEquals(2, TASK_POLL_CALLS.size(), "running then success stops after exactly two polls");
        JsonNode rec = MAPPER.readTree(STEP_BODIES.get(0));
        assertEquals("1/explore/202609/shot-9002.png", rec.path("screenshotKey").asText(null),
                "the screenshot key backfills from the terminal frame, not the interim one");
    }

    
    @Test
    void emptyAssemblyStillCarriesBuiltinExplorationToolDeclarations() {
        scriptChain();
        script.add(finalAnswer("GOAL_REACHED"));

        kernel().run(session(null), ACTOR_ID);

        ChatCompletionRequest first = sentRequests.get(0);
        assertNotNull(first.tools(), "exploration requests must carry tool declarations (the builtin catalog keeps them present)");
        List<String> names = first.tools().stream()
                .map(t -> t.function().name()).toList();
        assertTrue(names.containsAll(List.of("page-snapshot", "click-path",
                        "input-path", "assert", "element-candidates")),
                "builtin exploration actions must all be declared (including page probing), actual=" + names);
    }

    
    @Test
    void firstRequestCarriesRoutedModelAndGoalDeclarationContract() {
        scriptChain();
        script.add(finalAnswer("GOAL_REACHED"));

        kernel().run(session(null), ACTOR_ID);

        ChatCompletionRequest first = sentRequests.get(0);
        assertEquals("route-test-model", first.model(),
                "the first request must carry the routed model name (same router shape as AiGen), actual=" + first.model());
        String system = first.messages().get(0).content();
        assertTrue(system.contains("GOAL_REACHED"),
                "the system prompt must declare the goal-reached contract marker, actual=" + system);
        assertTrue(first.messages().get(1).content().contains("摸清下单流程"), // no-cjk-keep: goal corpus asserted verbatim from the session fixture
                "the user message carries the goal description");
    }


 
    private static ExploreSessionBrief mobileSession(String budgetSnapshot) {
        return new ExploreSessionBrief(SESSION_ID, PROJECT_ID, "漫游下单流程找崩溃", // no-cjk-keep: mobile goal description is CJK business corpus routed into the user message
                "app://com.demo.shop", 1, 0, 0, 0L, null, ACTOR_ID, budgetSnapshot,
                3L, "acct-buyer");
    }

    
    private static String buildCrashTaskJson() {
        try {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("stepNo", 1);
            entry.put("action", "app.tap");
            entry.put("status", "fail");
            entry.put("detail", "FATAL EXCEPTION: main 进程 com.demo.shop"); // no-cjk-keep: crash journal line is business corpus replayed into the report
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("id", 9001);
            data.put("status", 4);
            data.put("errorDetail", "应用崩溃（崩溃哨兵事件回传）"); // no-cjk-keep: crash errorDetail is business corpus replayed into the report
            data.put("stepsTimeline", MAPPER.writeValueAsString(List.of(entry)));
            data.put("screenshots", "[]");
            return "{\"code\":\"0\",\"msg\":\"ok\",\"data\":"
                    + MAPPER.writeValueAsString(data) + "}";
        } catch (Exception e) {
            throw new IllegalStateException("failed to assemble crash stub json", e);
        }
    }

    
    @Test
    void mobileActSendsSemanticEnvelopeWithoutEngineOrLease() throws Exception {
        scriptChain();
        script.add(withTools(new LlmToolCall("c1", "tree-snapshot", "{}")));
        script.add(finalAnswer("GOAL_REACHED 已见首页")); // no-cjk-keep: answer tail text is CJK corpus the kernel may echo into the report

        kernel().run(mobileSession("{\"noProgressLimit\":3,\"appauto\":{\"maxSteps\":60,"
                + "\"maxTokens\":1000000,\"maxDurationSeconds\":3600}}"), ACTOR_ID);

        assertEquals(1, ACT_CALLS.size(), "mobile acts still submit through the /acts chain (zero new channel)");
        JsonNode envelope = MAPPER.readTree(MAPPER.readTree(ACT_BODIES.get(0))
                .path("actionJson").asText());
        assertEquals("explore-act", envelope.path("kind").asText());
        assertEquals("mobile", envelope.path("target").asText(), "target=mobile is the semantic discriminator");
        assertEquals("tree-snapshot", envelope.path("action").asText());
        assertTrue(envelope.path("engine").isMissingNode(),
                "engine must stay unset (ai-service has no engine catalog access; core enrichment owns it in one place)");
        assertTrue(envelope.path("leaseRef").isMissingNode(), "leaseRef must stay unset");
        assertTrue(envelope.path("url").isMissingNode(), "the mobile envelope carries no url semantics");
    }

    
    @Test
    void mobileSystemPromptCoversAccessibilityTreeRoamingAndCredentialRefs() {
        scriptChain();
        script.add(finalAnswer("GOAL_REACHED"));

        kernel().run(mobileSession(null), ACTOR_ID);

        String system = sentRequests.get(0).messages().get(0).content();
        assertTrue(system.contains("无障碍树"), "mobile shape explains tree-driven roaming, actual=" + system); // no-cjk-keep: accessibility-tree literal emitted by the product mobile system prompt
        for (String action : List.of("tree-snapshot", "tap", "back", "swipe", "home")) {
            assertTrue(system.contains(action), "roaming candidates must appear in the prompt, missing=" + action);
        }
        assertTrue(system.contains("GOAL_REACHED"), "the goal contract marker holds in both shapes");
        String user = sentRequests.get(0).messages().get(1).content();
        assertTrue(user.contains("com.demo.shop"), "the user message carries the package context, actual=" + user);
        assertTrue(user.contains("acct-buyer") && !user.contains("密码"), // no-cjk-keep: plaintext-password guard token matches the product credential wording
                "credentials expose only the {{CRED:key}} reference name, never plaintext, actual=" + user);
    }

    
    @Test
    void mobileToolListCarriesExactlyTheFiveRoamingActions() {
        scriptChain();
        script.add(finalAnswer("GOAL_REACHED"));

        kernel().run(mobileSession(null), ACTOR_ID);

        List<String> names = sentRequests.get(0).tools().stream()
                .map(t -> t.function().name()).toList();
        assertTrue(names.containsAll(List.of("tree-snapshot", "tap", "back", "swipe", "home")),
                "the five roaming actions must be declared, actual=" + names);
        assertTrue(!names.contains("page-snapshot") && !names.contains("click-path"),
                "web builtins must not leak into the mobile tool list, actual=" + names);
    }

    
    @Test
    void mobileTokenBudgetHitTerminalizesAsBudgetStop() {
        scriptChain();
        script.add(withTools(new LlmToolCall("c1", "tap",
                "{\"target\":{\"text\":\"下单\"}}"))); // no-cjk-keep: tap target label is CJK business corpus passed to the executor
        script.add(withTools(new LlmToolCall("c2", "back", "{}")));
        kernel().run(mobileSession("{\"noProgressLimit\":99,\"appauto\":{\"maxSteps\":60,"
                + "\"maxTokens\":50,\"maxDurationSeconds\":3600}}"), ACTOR_ID);

        assertTrue(STATUS_BODIES.get(0).contains("\"status\":3"),
                "token budget hit terminalizes as budget-stop(3), actual=" + STATUS_BODIES.get(0));
    }

    
    @Test
    void aiCallLogSplitsExploreAndAppautoFunctionNames() {
        scriptChain();
        script.add(finalAnswer("GOAL_REACHED"));
        kernel().run(mobileSession(null), ACTOR_ID);
        verify(aiCallLog).insert(eq(PROJECT_ID), any(), any(), eq("explore-appauto"),
                anyInt(), anyInt(), anyLong());

        script.add(finalAnswer("GOAL_REACHED"));
        kernel().run(session(null), ACTOR_ID);
        verify(aiCallLog).insert(eq(PROJECT_ID), any(), any(), eq("explore"),
                anyInt(), anyInt(), anyLong());
    }

    
    @Test
    void crashStepSequenceAssembledIntoReportSection() {
        scriptChain();
        TASK_JSON_QUEUE.add(buildCrashTaskJson());
        script.add(withTools(new LlmToolCall("c1", "tap",
                "{\"target\":{\"text\":\"下单\"}}"))); // no-cjk-keep: tap target label is CJK business corpus passed to the executor
        script.add(finalAnswer("GOAL_REACHED 复现崩溃")); // no-cjk-keep: answer tail text is CJK corpus the kernel may echo into the report

        kernel().run(mobileSession(null), ACTOR_ID);

        String report = STATS_BODIES.get(0);
        assertTrue(report.contains("崩溃现场步骤序列"), // no-cjk-keep: report section title literal emitted by ExploreLoopKernel
                "a crash hit must render the IR step-sequence section, actual=" + report);
        assertTrue(report.contains("app.tap"), "step verbs stay in app.* IR form so the sequence is reusable as a case, actual=" + report);
    }

    
    @Test
    void blacklistedVerbRejectedWithZeroSubmitAndLoopContinues() {
        scriptChain();
        script.add(withTools(new LlmToolCall("c1", "uninstall", "{\"pkg\":\"a\"}")));
        script.add(withTools(new LlmToolCall("c2", "tap", "{}")));
        script.add(finalAnswer("GOAL_REACHED 已绕行")); // no-cjk-keep: answer tail text is CJK corpus the kernel may echo into the report

        kernel().run(mobileSession("{\"noProgressLimit\":99,\"appauto\":{\"maxSteps\":60,"
                + "\"maxTokens\":1000000,\"maxDurationSeconds\":3600}}"), ACTOR_ID);

        assertEquals(1, ACT_CALLS.size(), "blacklisted verbs never enter the submit chain; only the legal tap journals");
        assertTrue(ACT_BODIES.get(0).contains("tap"), "the only submit is the legal tap action");
        assertTrue(!ACT_BODIES.get(0).contains("uninstall"), "blacklisted verbs produce zero outbound");
        assertEquals(0, INVOKE_CALLS.size(), "blacklisted verbs never reach the Dispatcher remote call");
        assertEquals(1, STEP_BODIES.size(), "the blacklisted round is outbound-free (no execution = no step journal = no evidence residue)");
        assertTrue(STATUS_BODIES.get(0).contains("\"status\":2"),
                "the loop continues after the refusal and legal steps proceed, actual=" + STATUS_BODIES.get(0));
        assertEquals(1, TASK_POLL_CALLS.size(), "the legal tap step still submits and polls normally");
    }

    
    @Test
    void webEnvelopeKeepsUrlAndOmitsMobileTarget() throws Exception {
        scriptChain();
        script.add(withTools(new LlmToolCall("c1", "page-snapshot",
                "{\"url\":\"http://localhost:5173/list\"}")));
        script.add(finalAnswer("GOAL_REACHED"));

        kernel().run(session("{\"maxSteps\":30,\"maxPages\":10,\"noProgressLimit\":3}"),
                ACTOR_ID);

        JsonNode envelope = MAPPER.readTree(MAPPER.readTree(ACT_BODIES.get(0))
                .path("actionJson").asText());
        assertEquals("http://localhost:5173/list", envelope.path("url").asText());
        assertTrue(envelope.path("target").isMissingNode(),
                "the web envelope omits target so core enrichment passes through untouched");
    }

    
    @Test
    void mobileEmptyScreenshotsFallsBackToStepArtifactKey() throws Exception {
        taskJson = buildTaskJson(3, null, "[]",
                "testpike/1/9001/exec-artifact/202610/ab12cd34-screenshot_step-1.png", null);
        scriptChain();
        script.add(withTools(new LlmToolCall("c1", "tree-snapshot", "{}")));
        script.add(finalAnswer("GOAL_REACHED 已见首页")); // no-cjk-keep: answer tail text is CJK corpus the kernel may echo into the report

        kernel().run(mobileSession(null), ACTOR_ID);

        JsonNode rec = MAPPER.readTree(STEP_BODIES.get(0));
        assertEquals("testpike/1/9001/exec-artifact/202610/ab12cd34-screenshot_step-1.png",
                rec.path("screenshotKey").asText(null),
                "the mobile screenshot key falls back to the stepsTimeline artifactKey, actual=" + rec);
    }

 
    @Test
    void mobileFailedStepFallsBackToEvidenceScreenshotSlot() throws Exception {
        taskJson = buildTaskJson(4, "第 1 步 app.tap 失败：元素不可见", "[]", null, // no-cjk-keep: failed-step errorDetail is CJK business corpus from the executor journal
                "testpike/1/9001/exec-artifact/202610/ff00aa11-screenshot_fail-1.png");
        scriptChain();
        script.add(withTools(new LlmToolCall("c1", "tap",
                "{\"target\":{\"text\":\"下单\"}}"))); // no-cjk-keep: tap target label is CJK business corpus passed to the executor
        script.add(finalAnswer("GOAL_REACHED 已见失败现场")); // no-cjk-keep: answer tail text is CJK corpus the kernel may echo into the report

        kernel().run(mobileSession(null), ACTOR_ID);

        JsonNode rec = MAPPER.readTree(STEP_BODIES.get(0));
        assertEquals("testpike/1/9001/exec-artifact/202610/ff00aa11-screenshot_fail-1.png",
                rec.path("screenshotKey").asText(null),
                "the failed step falls back to the evidence.screenshot slot, actual=" + rec);
    }

    
    @Test
    void nonScreenshotFallbackKeyKeepsScreenshotSlotNull() throws Exception {
        taskJson = buildTaskJson(3, null, "[]",
                "testpike/1/9001/exec-artifact/202610/920b2cc6-dom_snapshot_step-1-viewtree.json",
                null);
        scriptChain();
        script.add(withTools(new LlmToolCall("c1", "tree-snapshot", "{}")));
        script.add(finalAnswer("GOAL_REACHED"));

        kernel().run(mobileSession(null), ACTOR_ID);

        JsonNode rec = MAPPER.readTree(STEP_BODIES.get(0));
        assertTrue(rec.path("screenshotKey").isNull(),
                "non-screenshot kind keys must not occupy the screenshot slot, actual=" + rec);
    }

    @Test
    void clarifyCallParksTheSessionAndMountsTheCardDefinition() {
        scriptChain();
        script.add(withTools(new LlmToolCall("c1", "chat.clarify",
                "{\"question\":\"Which date range should be used?\","
                        + "\"options\":[\"last week\",\"last month\"],"
                        + "\"missingSlot\":\"date range\"}")));

        kernel().run(session(null), ACTOR_ID);

        assertEquals(1, STATUS_BODIES.size(),
                "parking writes exactly one status back, actual=" + STATUS_BODIES);
        assertTrue(STATUS_BODIES.get(0).contains("\"status\":6"),
                "a clarify call parks the session awaiting an answer, actual=" + STATUS_BODIES.get(0));
        assertTrue(sentRequests.get(0).toString().contains("chat_clarify"),
                "the card definition must be mounted on the exploration plan "
                        + "(under its provider-legal wire alias)");
        assertTrue(ACT_CALLS.isEmpty(), "a card executes nothing: no act may be submitted");
        assertTrue(STEP_CALLS.isEmpty(), "a card journals no step: it is not an action");
    }

    @Test
    void resumedRoundCarriesTheAnswerAndKeepsTheStepBooks() {
        scriptChain();
        script.add(finalAnswer("GOAL_REACHED 已按回答完成核对")); // no-cjk-keep: answer tail text is CJK corpus the kernel may echo into the report

        TaskProcessEventStore store = mock(TaskProcessEventStore.class);
        when(store.fetchSince(eq(ExploreLoopKernel.PROCESS_JOB_KIND),
                eq(String.valueOf(SESSION_ID)), eq(String.valueOf(SESSION_ID)),
                anyLong(), anyInt()))
                .thenReturn(List.of(new TaskProcessEvent(42L, "step",
                        ClarifyAskBridge.ANSWER_KIND,
                        "{\"kind\":\"clarify-answer\",\"answer\":\"last month\"}",
                        java.time.LocalDateTime.now())));

        ExploreLoopKernel kernel = kernel();
        kernel.setProcessEvents(store);
        kernel.run(session(ExploreSessionBrief.STATUS_AWAITING_ANSWER, 3, 2), ACTOR_ID);

        assertEquals(1, sentRequests.size(),
                "the resumed park runs exactly one provider round, actual=" + sentRequests.size());
        assertTrue(sentRequests.get(0).toString().contains("last month"),
                "the operator answer rides into the resumed round, actual="
                        + sentRequests.get(0));
        assertEquals(1, STATS_BODIES.size(), "the resumed round still exits through the report chain");
        assertTrue(STATS_BODIES.get(0).contains("步数：3"), // no-cjk-keep: report literal emitted verbatim by ExploreLoopKernel
                "the paused step books continue instead of resetting to zero, actual="
                        + STATS_BODIES.get(0));
    }

    @Test
    void awaitingAnswerWithoutAnAnswerFrameStartsNoRound() {
        TaskProcessEventStore store = mock(TaskProcessEventStore.class);
        when(store.fetchSince(any(), any(), any(), anyLong(), anyInt()))
                .thenReturn(List.of());

        ExploreLoopKernel kernel = kernel();
        kernel.setProcessEvents(store);
        kernel.run(session(ExploreSessionBrief.STATUS_AWAITING_ANSWER, 2, 1), ACTOR_ID);

        assertTrue(sentRequests.isEmpty(),
                "a parked session with no readable answer must not burn a round, actual="
                        + sentRequests);
        assertTrue(STATUS_BODIES.isEmpty(),
                "the parked status stays untouched, actual=" + STATUS_BODIES);
    }

    /**
     * Wire-name contract (survey window r1530 root cause): strict providers
     * reject the WHOLE request with HTTP 400 when any tools[].function.name
     * breaks ^[A-Za-z0-9_-]{1,64}$ (the observed violation was the mounted
     * chat.clarify card at index 5). The explore loop must ship the same
     * provider-legal wire aliases the dialog runner ships (FcWireNames single
     * source) while the plan index keeps the contract names routable.
     */
    @Test
    void outboundRequestShipsOnlyProviderLegalWireNames() throws Exception {
        setAssembly(item(11, "kb.http.fetch", 1, false));
        scriptChain();
        script.add(finalAnswer("GOAL_REACHED single round"));

        kernel().run(session(null), ACTOR_ID);

        assertEquals(1, sentRequests.size(), "run terminalizes in one round");
        List<ChatToolDef> shipped = sentRequests.get(0).tools();
        assertNotNull(shipped, "the mounted FC plan must ride the outbound request");
        List<String> illegal = shipped.stream()
                .map(def -> def.function().name())
                .filter(name -> !name.matches("[A-Za-z0-9_-]{1,64}"))
                .toList();
        assertEquals(List.of(), illegal,
                "every tools[].function.name must be provider-legal, actual="
                        + shipped.stream().map(def -> def.function().name()).toList());
        assertTrue(shipped.stream()
                        .anyMatch(def -> "chat_clarify".equals(def.function().name())),
                "the dotted clarify built-in must travel under its wire alias, actual="
                        + shipped.stream().map(def -> def.function().name()).toList());
        assertTrue(shipped.stream()
                        .anyMatch(def -> "kb_http_fetch".equals(def.function().name())),
                "the dotted catalog row must travel under its assembly wire alias");
    }

    /**
     * Response-side contract of the same seam: the provider echoes the wire
     * alias back, so the loop must invert-map the echoed name before the
     * clarify predicate runs — otherwise the card falls through to the
     * dispatcher and the parked session never reaches awaiting-answer(6).
     */
    @Test
    void clarifyEchoedUnderWireAliasStillParksTheSession() {
        scriptChain();
        script.add(withTools(new LlmToolCall("c1", "chat_clarify",
                "{\"question\":\"Which checkout path?\",\"options\":[\"Card\",\"Cash\"]}")));
        script.add(finalAnswer("GOAL_REACHED must not be reached after parking"));

        kernel().run(session(null), ACTOR_ID);

        assertTrue(STATUS_BODIES.stream().anyMatch(b -> b.contains("\"status\":6")),
                "a wire-aliased clarify echo must park the run, actual=" + STATUS_BODIES);
        assertEquals(1, sentRequests.size(),
                "parking ends the run without burning a further provider round, actual="
                        + sentRequests.size());
    }
}
