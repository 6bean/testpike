package com.sixbean.testpike.aiservice.explore.domain.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.explore.infrastructure.remote.ExploreEvidenceGateway;
import com.sixbean.testpike.aiservice.explore.infrastructure.remote.ExploreSessionBrief;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.domain.component.AiCallLogWriter;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmEndpointConfig;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.LoopContextFitting;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import com.sixbean.testpike.aiservice.tool.domain.FcPlan;
import com.sixbean.testpike.aiservice.tool.domain.component.LlmFunctionCalling;
import com.sixbean.testpike.aiservice.tool.domain.component.ToolDispatcher;
import com.sixbean.testpike.aiservice.tool.domain.component.ToolResultBudgetFolder;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Page-survey try-it wiring: the kernel replays the request picture a survey
 * session froze at dispatch time exactly once, before the first collection
 * round, and a try-it door failure never blocks the collection.
 * <p>Faces: one POST on the session probe door for a page-survey session with
 * empty step books; zero probe calls for a free-exploration goal; an
 * answering door does not stop the loop from reaching the model; a refusing
 * door is swallowed and the loop still reaches the model (execution marker
 * thrown by the scripted chain proves the run passed the probe step).
 * <p>L2 isolation follows ExploreLoopKernelTest: the core endpoint is a JDK
 * HttpServer stub, CoreGateway is the real gateway body.
 */
class ExploreLoopKernelSurveyTryItTest {

    private static final long SESSION_ID = 88L;
    private static final long PROJECT_ID = 1L;
    private static final long ACTOR_ID = 7L;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static HttpServer server;
    private static String baseUrl;
    private static final AtomicInteger PROBE_CALLS = new AtomicInteger();
    private static final List<String> PROBE_PATHS = new CopyOnWriteArrayList<>();
    private static volatile int probeStatusCode = 200;

    private LlmFallbackChain llmChain;
    private ExploreLoopKernel kernel;

    @BeforeAll
    static void startStub() throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        baseUrl = "http://localhost:" + server.getAddress().getPort();
        server.createContext("/internal/web-elements/survey/sessions/",
                ExploreLoopKernelSurveyTryItTest::handleProbe);
        server.start();
    }

    @AfterAll
    static void stopStub() {
        if (server != null) {
            server.stop(0);
        }
    }

    private static void handleProbe(HttpExchange exchange) throws IOException {
        PROBE_CALLS.incrementAndGet();
        PROBE_PATHS.add(exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath());
        String body = probeStatusCode == 200
                ? "{\"code\":\"0\",\"msg\":\"ok\",\"data\":{\"sessionId\":88,\"method\":\"POST\","
                        + "\"url\":\"https://shop.test/order\",\"family\":\"ok\",\"statusCode\":200,"
                        + "\"elapsedMillis\":12,\"summary\":\"HTTP 200\","
                        + "\"authHeaderApplied\":true,\"maskedEntries\":1}}"
                : "{\"code\":\"50000\",\"msg\":\"probe door down\",\"data\":null}";
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(probeStatusCode, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    @BeforeEach
    void setUp() {
        PROBE_CALLS.set(0);
        PROBE_PATHS.clear();
        probeStatusCode = 200;
        llmChain = mock(LlmFallbackChain.class);
        // The scripted chain proves how far the run got: reaching it means the
        // try-it step returned instead of aborting the collection.
        when(llmChain.chat(any(), anyLong(), any()))
                .thenThrow(new IllegalStateException("llm-reached"));
        LlmFunctionCalling functionCalling = mock(LlmFunctionCalling.class);
        when(functionCalling.assemblePlan(anyLong(), anyLong())).thenReturn(FcPlan.EMPTY);
        ProjectLlmRouter router = mock(ProjectLlmRouter.class);
        when(router.route(anyLong())).thenReturn(new LlmEndpointConfig(
                "stub", "stub-model", null, "http://localhost:9", "stub", 8000, 1L, "cl100k"));
        kernel = new ExploreLoopKernel(
                llmChain,
                router,
                mock(ExploreBuiltinToolCatalog.class),
                functionCalling,
                mock(ToolDispatcher.class),
                mock(ExploreEvidenceGateway.class),
                new CoreGateway(baseUrl),
                mock(AiCallLogWriter.class),
                MAPPER,
                mock(LoopContextFitting.class),
                mock(ToolResultBudgetFolder.class));
    }

    @AfterEach
    void noProbeOnCleanup() {
        // Nothing to clean: the stub server is shared and stateless.
    }

    private static ExploreSessionBrief session(String goalText, Integer stepsUsed) {
        return new ExploreSessionBrief(SESSION_ID, PROJECT_ID, goalText,
                "https://shop.test/order", 1, stepsUsed, 0, 0L, null, ACTOR_ID,
                "{\"maxSteps\":30,\"maxPages\":10,\"noProgressLimit\":3}",
                null, null, null, "POST", "{}");
    }

    @Test
    void firstRoundOfPageSurveyReplaysTheDeclaredRequestOnceBeforeCollection() {
        ExploreSessionBrief survey = session("整页测绘：页面元素库采集 https://shop.test/order", 0);

        assertThrows(IllegalStateException.class, () -> kernel.run(survey, ACTOR_ID),
                "the scripted chain marker proves the run continued past the try-it step");

        assertEquals(1, PROBE_CALLS.get(), "one try-it exchange per survey start");
        assertEquals(List.of("POST /internal/web-elements/survey/sessions/88/probe"),
                PROBE_PATHS, "the try-it door is the core session probe endpoint");
    }

    @Test
    void refusedTryItDoorIsSwallowedAndTheCollectionStillRuns() {
        probeStatusCode = 500;
        ExploreSessionBrief survey = session("整页测绘：页面元素库采集 https://shop.test/order", 0);

        assertThrows(IllegalStateException.class, () -> kernel.run(survey, ACTOR_ID),
                "a refusing door must not abort the run; the chain marker is still reached");

        assertEquals(1, PROBE_CALLS.get(), "the door was attempted once");
    }

    @Test
    void freeExplorationNeverTouchesTheTryItDoor() {
        ExploreSessionBrief free = session("摸清下单流程", 0); // no-cjk-keep: free-exploration goal corpus mirrors the sibling kernel test

        assertThrows(IllegalStateException.class, () -> kernel.run(free, ACTOR_ID));

        assertEquals(0, PROBE_CALLS.get(), "only survey sessions replay a declared request");
    }

    @Test
    void resumedSurveyRoundDoesNotProbeAgain() {
        ExploreSessionBrief resumed = session("整页测绘：页面元素库采集 https://shop.test/order", 3);

        assertThrows(IllegalStateException.class, () -> kernel.run(resumed, ACTOR_ID));

        assertEquals(0, PROBE_CALLS.get(), "the try-it runs on the first round only");
    }
}
