package com.sixbean.testpike.aiservice.gen.domain.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.pipeline.FailureTriage;
import com.sixbean.testpike.aiservice.support.CoreStubHttp;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Wire and verdict contract of the real adaptive target door. The local core
 * stub is an environment-level stand-in (real socket, no business logic): it
 * records the draft-run body and walks the run row from queued to a terminal
 * status, so the assertions pin the dispatch shape the core controller expects
 * and the mapping from the run row to the answer the loop records.
 *
 * <p>Posture kept from the sibling gateway tests: a model proposal that cannot
 * be executed is reported as an answer with its own class (never a throw and
 * never a silent success), and an unanswered run at the window cap is named as
 * a timeout, both so the supervisor can correct the next turn.
 */
class AdaptiveRoundTargetImplTest {

    private static final long PROJECT_ID = 7L;
    private static final long RUN_ID = 501L;
    private static final long AWAIT_CAP_MS = 1500L;
    private static final long POLL_INTERVAL_MS = 20L;

    private final ObjectMapper mapper = new ObjectMapper();

    private HttpServer server;
    private final AtomicInteger draftCalls = new AtomicInteger();
    private final AtomicInteger runReads = new AtomicInteger();
    private final AtomicReference<String> lastDraftBody = new AtomicReference<>();
    private volatile int queuedReads;
    private volatile int terminalStatus;
    private volatile String terminalError;
    private volatile String draftRefusal;

    @BeforeEach
    void startStub() throws IOException {
        server = CoreStubHttp.startServer(this::handle);
    }

    @AfterEach
    void stopStub() {
        CoreStubHttp.shutdown(server);
    }

    private void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().toString();
        if ("/internal/apitest/runs/draft".equals(path)) {
            draftCalls.incrementAndGet();
            lastDraftBody.set(new String(exchange.getRequestBody().readAllBytes(),
                    StandardCharsets.UTF_8));
            String refusal = draftRefusal;
            if (refusal != null) {
                CoreStubHttp.respondRawJson(exchange,
                        "{\"code\":\"40001\",\"msg\":\"" + refusal + "\",\"data\":null}");
                return;
            }
            CoreStubHttp.respondRawJson(exchange, runJson(0, null));
            return;
        }
        if (path.startsWith("/internal/apitest/runs/")) {
            int seen = runReads.incrementAndGet();
            int status = seen > queuedReads ? terminalStatus : 0;
            CoreStubHttp.respondRawJson(exchange,
                    runJson(status, status == 3 ? terminalError : null));
            return;
        }
        if (("/internal/projects/" + PROJECT_ID + "/envs").equals(path)) {
            CoreStubHttp.respondRawJson(exchange, "{\"code\":\"0\",\"msg\":\"ok\",\"data\":["
                    + "{\"id\":5,\"envType\":4,\"baseUrl\":\"https://prod.test\",\"name\":\"PROD\"},"
                    + "{\"id\":9,\"envType\":2,\"baseUrl\":\"https://sit.test\",\"name\":\"SIT\"}]}");
            return;
        }
        CoreStubHttp.respondRawJson(exchange, "{\"code\":\"0\",\"msg\":\"ok\",\"data\":null}");
    }

    private static String runJson(int status, String errorMsg) {
        String error = errorMsg == null ? "null" : "\"" + errorMsg + "\"";
        return "{\"code\":\"0\",\"msg\":\"ok\",\"data\":{\"id\":" + RUN_ID
                + ",\"requestId\":7,\"envId\":9,\"status\":" + status
                + ",\"assertDetail\":null,\"errorMsg\":" + error + "}}";
    }

    private AdaptiveRoundTargetImpl target() {
        return new AdaptiveRoundTargetImpl(new CoreGateway(CoreStubHttp.baseUrl(server)),
                mapper, AWAIT_CAP_MS, POLL_INTERVAL_MS);
    }

    /** One supervisor turn as the API lane expects it: anchor plus frozen draft. */
    private static String apiProposal(Long envId, String method, String urlPath) {
        String env = envId == null ? "" : ",\"envId\":" + envId;
        return "{\"requestId\":7" + env + ",\"draft\":{\"method\":\"" + method
                + "\",\"urlPath\":\"" + urlPath + "\",\"headers\":{},\"body\":{}}}";
    }

    @Test
    void dispatchCarriesTheAnchorAndTheFrozenDraftThroughTheExistingDoor() throws IOException {
        queuedReads = 1;
        terminalStatus = 1;

        AdaptiveRoundAnswer answer = target().probe(PROJECT_ID,
                apiProposal(9L, "POST", "/orders"));

        assertEquals(1, draftCalls.get(), "one proposal = exactly one draft dispatch");
        JsonNode body = mapper.readTree(lastDraftBody.get());
        assertEquals(7L, body.path("requestId").asLong());
        assertEquals(9L, body.path("envId").asLong());
        JsonNode draft = mapper.readTree(body.path("draftJson").asText());
        assertEquals("POST", draft.path("method").asText());
        assertEquals("/orders", draft.path("urlPath").asText());
        assertTrue(runReads.get() >= 2, "the row must be read until it reaches a terminal status");
        assertNotNull(answer);
        assertEquals(AdaptiveRoundTargetImpl.SUCCESS, answer.classification());
        assertTrue(answer.answerText().contains("status=1"));
        assertTrue(answer.answerText().contains(String.valueOf(RUN_ID)));
    }

    @Test
    void missingEnvironmentFallsBackToTheExistingProjectEnvironmentPicker() throws IOException {
        queuedReads = 1;
        terminalStatus = 1;

        target().probe(PROJECT_ID, apiProposal(null, "GET", "/health"));

        JsonNode body = mapper.readTree(lastDraftBody.get());
        assertEquals(9L, body.path("envId").asLong(),
                "the lowest-id non-production environment with a base URL wins");
    }

    @Test
    void failedAssertionReadsAsABusinessRefusal() {
        queuedReads = 1;
        terminalStatus = 2;

        AdaptiveRoundAnswer answer = target().probe(PROJECT_ID,
                apiProposal(9L, "GET", "/orders"));

        assertEquals(AdaptiveRoundTargetImpl.BUSINESS_REFUSAL, answer.classification());
        assertTrue(answer.answerText().contains("status=2"));
    }

    @Test
    void executionErrorIsClassifiedByTheSharedFailureTriage() {
        queuedReads = 1;
        terminalStatus = 3;
        terminalError = "connection refused by the target service";

        AdaptiveRoundAnswer answer = target().probe(PROJECT_ID,
                apiProposal(9L, "GET", "/orders"));

        assertEquals(FailureTriage.ENVIRONMENT, answer.classification(),
                "the shared triage classifies the failure text, no second judgement");
        assertTrue(answer.answerText().contains("connection refused"));
    }

    @Test
    void aRunThatNeverReachesATerminalStatusIsNamedAsATimeout() {
        queuedReads = Integer.MAX_VALUE;
        terminalStatus = 1;

        AdaptiveRoundAnswer answer = target().probe(PROJECT_ID,
                apiProposal(9L, "GET", "/orders"));

        assertEquals(FailureTriage.ENVIRONMENT, answer.classification());
        assertTrue(answer.answerText().contains("timed out"),
                "the window cap must be named instead of a silent empty answer");
        assertTrue(answer.answerText().contains("status=0"));
    }

    @Test
    void aProposalWithoutAConcreteRequestIsReportedNotDispatched() {
        AdaptiveRoundAnswer answer = target().probe(PROJECT_ID,
                "please check the checkout flow");

        assertEquals(AdaptiveRoundTargetImpl.INVALID_PROPOSAL, answer.classification());
        assertEquals(0, draftCalls.get(), "an unexecutable turn must not reach the target");
        assertTrue(answer.answerText().contains("JSON"));
    }

    @Test
    void aRefusedDraftDispatchAnswersTheTurnInsteadOfThrowing() {
        draftRefusal = "header assertion still needs the header name: fill name (example name=Content-Type)";

        AdaptiveRoundAnswer answer = target().probe(PROJECT_ID,
                apiProposal(9L, "GET", "/orders"));

        assertEquals(1, draftCalls.get(), "the turn did reach the dispatch door");
        assertEquals(AdaptiveRoundTargetImpl.INVALID_PROPOSAL, answer.classification(),
                "a refusal from the dispatch door is the turn's own class, not a container error");
        assertTrue(answer.answerText().contains("header assertion still needs the header name"),
                "the refusal wording must reach the supervisor so it can correct the next turn");
        assertTrue(answer.answerText().contains("nothing was dispatched"),
                "the answer must say no run was created");
        assertEquals(0, runReads.get(), "a refused dispatch leaves no run to wait on");
    }
}
