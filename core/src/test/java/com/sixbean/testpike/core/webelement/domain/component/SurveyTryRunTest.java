package com.sixbean.testpike.core.webelement.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.events.api.dto.TaskEventRunRow;
import com.sixbean.testpike.core.webelement.api.dto.SurveyTryView;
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
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contract of the pre-dispatch test door: one real exchange per ticked verb,
 * frames on the door's own process face, secrets masked on the trail, a
 * terminal frame on both accepted and refused answers, and refusals that leave
 * no event row behind.
 */
@SpringBootTest(classes = CoreApplication.class)
class SurveyTryRunTest {

    private static final String SECRET = "Bearer eyJhbGciOi.door-test.signature";

    @Autowired
    private SurveyTryRun tryRun;

    @Autowired
    private JdbcTemplate jdbc;

    private HttpServer server;
    private int port;
    private long projectId;
    private final AtomicReference<String> seenMethod = new AtomicReference<>();
    private final AtomicReference<String> seenBody = new AtomicReference<>();
    private final Map<String, String> seenHeaders = new LinkedHashMap<>();

    @BeforeEach
    void startTarget() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        port = server.getAddress().getPort();
        server.createContext("/accept", exchange -> {
            seenMethod.set(exchange.getRequestMethod());
            seenBody.set(new String(exchange.getRequestBody().readAllBytes(),
                    StandardCharsets.UTF_8));
            seenHeaders.clear();
            exchange.getRequestHeaders().forEach((name, values) ->
                    seenHeaders.put(name.toLowerCase(), String.join(",", values)));
            answer(exchange, 200, "{\"ok\":true}");
        });
        server.createContext("/refuse", exchange -> answer(exchange, 404, "{\"error\":\"gone\"}"));
        server.start();
        // Task events carry no foreign key to tp_project; a random id keeps the
        // run isolated from every other face of the ledger.
        projectId = 9_100_000L + ThreadLocalRandom.current().nextLong(100_000L);
    }

    @AfterEach
    void sweep() {
        jdbc.update("DELETE FROM tp_ai_task_event WHERE job_kind=? AND job_ref=?",
                SurveyTryRun.JOB_KIND, SurveyTryRun.anchorOf(projectId));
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

    private static SurveyRequestSnapshot snapshot(String method, Map<String, String> headers,
                                                  String bodyJson) {
        return new SurveyRequestSnapshot(method, headers, bodyJson, Map.of(), "none", null, "{}");
    }

    /** Frames of one run, in ledger order, waiting for the terminal row. */
    private List<Map<String, Object>> awaitRun(String runToken) throws InterruptedException {
        String anchor = SurveyTryRun.anchorOf(projectId);
        long deadline = System.currentTimeMillis() + 20_000L;
        List<Map<String, Object>> rows = List.of();
        while (System.currentTimeMillis() < deadline) {
            rows = jdbc.queryForList(
                    "SELECT level, summary, detail FROM tp_ai_task_event "
                            + "WHERE job_kind=? AND job_ref=? AND run_token=? ORDER BY id",
                    SurveyTryRun.JOB_KIND, anchor, runToken);
            if (!rows.isEmpty() && "terminal".equals(rows.get(rows.size() - 1).get("level"))) {
                return rows;
            }
            Thread.sleep(150L);
        }
        return rows;
    }

    private static String joined(List<Map<String, Object>> rows) {
        StringBuilder text = new StringBuilder();
        for (Map<String, Object> row : rows) {
            text.append(row.get("summary")).append('\n').append(row.get("detail")).append('\n');
        }
        return text.toString();
    }

    @Test
    void getAcceptedWritesTheFullExchangeAndOneTerminalFrame() throws Exception {
        SurveyTryView view = tryRun.start(projectId, "http://127.0.0.1:" + port + "/accept",
                snapshot("GET", Map.of("X-Trace", "abc123"), null), false);

        assertNotNull(view.runToken());
        assertEquals(projectId, view.projectId());
        assertEquals("GET", view.method());

        List<Map<String, Object>> rows = awaitRun(view.runToken());
        assertFalse(rows.isEmpty(), "no process frames landed");
        assertEquals("terminal", rows.get(rows.size() - 1).get("level"));
        String trail = joined(rows);
        assertTrue(trail.contains("请求行：GET http://127.0.0.1:" + port + "/accept"), trail);
        assertTrue(trail.contains("x-trace: abc123"), trail);
        assertTrue(trail.contains("HTTP 状态：200"), trail);
        assertTrue(trail.contains("{\"ok\":true}"), trail);
        assertTrue(String.valueOf(rows.get(rows.size() - 1).get("summary")).startsWith("测试结束"),
                "terminal frame must read as the end of the test: " + trail);
        assertEquals("GET", seenMethod.get());
        assertEquals("abc123", seenHeaders.get("x-trace"));
    }

    @Test
    void secretHeaderStaysMaskedOnTheTrailButReachesTheTarget() throws Exception {
        SurveyTryView view = tryRun.start(projectId, "http://127.0.0.1:" + port + "/accept",
                snapshot("GET", Map.of("Authorization", SECRET), null), false);

        String trail = joined(awaitRun(view.runToken()));
        assertTrue(trail.contains("authorization: Bearer"), trail);
        assertTrue(trail.contains("总长度"), "masked value must announce its length: " + trail);
        assertFalse(trail.contains("door-test.signature"),
                "secret value must never reach the process trail: " + trail);
        assertEquals(SECRET, seenHeaders.get("authorization"));
    }

    @Test
    void bodyCarryingVerbReachesTheTargetAndIsNotEchoedOnTheTrail() throws Exception {
        SurveyTryView view = tryRun.start(projectId, "http://127.0.0.1:" + port + "/accept",
                snapshot("POST", Map.of(), "{\"caseId\":7}"), false);

        String trail = joined(awaitRun(view.runToken()));
        assertEquals("POST", seenMethod.get());
        assertEquals("{\"caseId\":7}", seenBody.get());
        assertTrue(trail.contains("请求体 12 字节"), trail);
        assertFalse(trail.contains("caseId"), "request body stays out of the trail: " + trail);
    }

    @Test
    void refusedAnswerStillClosesTheWindow() throws Exception {
        SurveyTryView view = tryRun.start(projectId, "http://127.0.0.1:" + port + "/refuse",
                snapshot("GET", Map.of(), null), false);

        List<Map<String, Object>> rows = awaitRun(view.runToken());
        String trail = joined(rows);
        assertTrue(trail.contains("HTTP 状态：404"), trail);
        assertTrue(trail.contains("目标拒绝这个请求"), trail);
        assertTrue(String.valueOf(rows.get(rows.size() - 1).get("summary")).startsWith("测试结束"),
                trail);
    }

    @Test
    void oneRunCarriesExactlyOneTerminalFrame() throws Exception {
        SurveyTryView view = tryRun.start(projectId, "http://127.0.0.1:" + port + "/accept",
                snapshot("GET", Map.of(), null), false);

        List<Map<String, Object>> rows = awaitRun(view.runToken());
        long terminals = rows.stream().filter(r -> "terminal".equals(r.get("level"))).count();
        assertEquals(1L, terminals, "one test run ends with exactly one terminal frame");
    }

    @Test
    void nonHttpUrlRefusesBeforeAnyRowIsWritten() {
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> tryRun.start(projectId, "ftp://example.com/page",
                        snapshot("GET", Map.of(), null), false));
        assertTrue(String.valueOf(refusal.getMessage()).contains("ftp://example.com/page"),
                refusal.getMessage());
        Integer rows = jdbc.queryForObject(
                "SELECT count(*) FROM tp_ai_task_event WHERE job_kind=? AND job_ref=?",
                Integer.class, SurveyTryRun.JOB_KIND, SurveyTryRun.anchorOf(projectId));
        assertEquals(0, rows);
    }

    @Test
    void runHistoryListsNewestFirst() throws Exception {
        SurveyTryView first = tryRun.start(projectId, "http://127.0.0.1:" + port + "/accept",
                snapshot("GET", Map.of(), null), false);
        awaitRun(first.runToken());
        SurveyTryView second = tryRun.start(projectId, "http://127.0.0.1:" + port + "/refuse",
                snapshot("GET", Map.of(), null), false);
        awaitRun(second.runToken());

        List<TaskEventRunRow> runs = tryRun.runs(projectId, 10);
        assertEquals(2, runs.size(), "both runs must show up in the revisit list");
        assertEquals(second.runToken(), runs.get(0).runToken());
        assertTrue(runs.get(0).firstAt().compareTo(runs.get(0).lastAt()) <= 0);
    }
}
