package com.sixbean.testpike.core.webelement.domain.component;

import com.sixbean.testpike.core.CoreApplication;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Real exchange contract of the survey request probe: a local HTTP server is
 * the target (no mock of the transport), every answer family is proven, and the
 * explore tail receives the masked frames.
 */
@SpringBootTest(classes = CoreApplication.class)
class SurveyRequestProbeTest {

    private static final String BODY = "{\"caseId\":42,\"note\":\"probe\"}";

    @Autowired
    private SurveyRequestProbe probe;

    @Autowired
    private JdbcTemplate jdbc;

    private HttpServer server;
    private int port;
    private final AtomicReference<String> seenMethod = new AtomicReference<>();
    private final AtomicReference<String> seenBody = new AtomicReference<>();
    private final Map<String, String> seenHeaders = new LinkedHashMap<>();
    private final AtomicInteger calls = new AtomicInteger();

    @BeforeEach
    void startTarget() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        port = server.getAddress().getPort();
        server.createContext("/echo", exchange -> {
            calls.incrementAndGet();
            seenMethod.set(exchange.getRequestMethod());
            seenBody.set(new String(exchange.getRequestBody().readAllBytes(),
                    StandardCharsets.UTF_8));
            seenHeaders.clear();
            exchange.getRequestHeaders().forEach((name, values) ->
                    seenHeaders.put(name.toLowerCase(), String.join(",", values)));
            answer(exchange, 200, "{\"ok\":true}");
        });
        server.createContext("/client-error", exchange -> {
            calls.incrementAndGet();
            answer(exchange, 400, "{\"message\":\"bad request\"}");
        });
        server.createContext("/server-error", exchange -> {
            calls.incrementAndGet();
            answer(exchange, 503, "{\"message\":\"unavailable\"}");
        });
        server.start();
    }

    @AfterEach
    void stopTarget() {
        if (server != null) {
            server.stop(0);
        }
    }

    private static void answer(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private List<Map<String, Object>> tail(long sessionId) {
        return jdbc.queryForList("SELECT level, summary, detail, sealed FROM tp_ai_task_event"
                + " WHERE job_kind = ? AND job_ref = ? ORDER BY id", "explore",
                String.valueOf(sessionId));
    }

    private void cleanTail(long sessionId) {
        jdbc.update("DELETE FROM tp_ai_task_event WHERE job_kind = ? AND job_ref = ?",
                "explore", String.valueOf(sessionId));
    }

    @Test
    void postCarriesBodyAndDefaultJsonTypeWhileTailMasksTheCredential() {
        long sessionId = 990001L;
        try {
            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("Authorization", "Bearer top-secret-value");
            SurveyRequestProbe.ProbeOutcome outcome = probe.probe(sessionId, "POST",
                    "http://127.0.0.1:" + port + "/echo", headers, BODY);

            assertTrue(outcome.accepted(), outcome.summary());
            assertEquals(200, outcome.statusCode());
            assertEquals("POST", seenMethod.get());
            assertEquals(BODY, seenBody.get());
            assertEquals("application/json", seenHeaders.get("content-type"));
            assertEquals("Bearer top-secret-value", seenHeaders.get("authorization"));

            List<Map<String, Object>> rows = tail(sessionId);
            assertFalse(rows.isEmpty(), "probe frames must land on the explore tail");
            String joined = rows.stream().map(row -> String.valueOf(row.get("detail")))
                    .reduce("", (left, right) -> left + right);
            assertTrue(joined.contains("POST http://127.0.0.1:" + port + "/echo"),
                    "request line reaches the tail: " + joined);
            assertFalse(joined.contains("top-secret-value"),
                    "credential value must never be echoed in the tail");
            assertTrue(rows.stream().anyMatch(row -> row.get("sealed") != null),
                    "masked credential keeps a sealed sidecar for the reveal door");
        } finally {
            cleanTail(sessionId);
        }
    }

    @Test
    void refusalAndServerFailureKeepTheirOwnFamilies() {
        long sessionId = 990002L;
        try {
            SurveyRequestProbe.ProbeOutcome refused = probe.probe(sessionId, "PUT",
                    "http://127.0.0.1:" + port + "/client-error", Map.of(), BODY);
            assertEquals(SurveyRequestProbe.AnswerFamily.REFUSED, refused.family());
            assertEquals(400, refused.statusCode());

            SurveyRequestProbe.ProbeOutcome broken = probe.probe(sessionId, "PATCH",
                    "http://127.0.0.1:" + port + "/server-error", Map.of(), BODY);
            assertEquals(SurveyRequestProbe.AnswerFamily.SERVER_ERROR, broken.family());
            assertEquals(503, broken.statusCode());
            assertEquals(2, calls.get(), "both probes really reached the target");
        } finally {
            cleanTail(sessionId);
        }
    }

    @Test
    void unreachableTargetIsRecordedAsAnErrorInsteadOfThrowing() throws IOException {
        long sessionId = 990003L;
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }
        try {
            SurveyRequestProbe.ProbeOutcome outcome = probe.probe(sessionId, "GET",
                    "http://127.0.0.1:" + closedPort + "/echo", Map.of(), null);
            assertEquals(SurveyRequestProbe.AnswerFamily.UNREACHABLE, outcome.family());
            assertEquals(0, outcome.statusCode());
            List<Map<String, Object>> rows = tail(sessionId);
            assertTrue(rows.stream().anyMatch(row -> "error".equals(row.get("level"))),
                    "transport failure must be a tailed error line");
        } finally {
            cleanTail(sessionId);
        }
    }

    @Test
    void unsupportedVerbIsRefusedBeforeAnyRequestLeaves() {
        long sessionId = 990004L;
        try {
            SurveyRequestProbe.ProbeOutcome outcome = probe.probe(sessionId, "TRACE",
                    "http://127.0.0.1:" + port + "/echo", Map.of(), null);
            assertEquals(SurveyRequestProbe.AnswerFamily.REFUSED, outcome.family());
            assertEquals(0, calls.get());
            List<Map<String, Object>> rows = tail(sessionId);
            assertNotNull(rows);
            assertTrue(rows.stream().anyMatch(row -> "error".equals(row.get("level"))));
        } finally {
            cleanTail(sessionId);
        }
    }
}
