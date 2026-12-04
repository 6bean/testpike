package com.sixbean.testpike.core.webelement.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.credential.api.dto.CredentialInput;
import com.sixbean.testpike.core.credential.domain.service.CredentialService;
import com.sixbean.testpike.core.session.api.dto.LoginStateInput;
import com.sixbean.testpike.core.session.domain.service.LoginStateService;
import com.sixbean.testpike.core.webelement.api.dto.SurveyProbeView;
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
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contract of the session-scoped try-it door: the request picture frozen on the
 * survey session is replayed against a real local server, secret header values
 * stay masked at storage and are withheld rather than resent, the answer family
 * is reported, and a non-survey session is refused with the entry path named.
 */
@SpringBootTest(classes = CoreApplication.class)
class SurveySessionProbeTest {

    private static final String BODY = "{\"caseId\":7,\"note\":\"try\"}";

    @Autowired
    private SurveySessionProbe sessionProbe;

    @Autowired
    private LoginStateService loginStateService;

    @Autowired
    private CredentialService credentialService;

    @Autowired
    private JdbcTemplate jdbc;

    private HttpServer server;
    private int port;
    private long projectId;
    private final AtomicReference<String> seenMethod = new AtomicReference<>();
    private final AtomicReference<String> seenBody = new AtomicReference<>();
    private final AtomicInteger expiredHits = new AtomicInteger();
    private final AtomicInteger refreshHits = new AtomicInteger();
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
        server.createContext("/auth-expired", exchange -> {
            expiredHits.incrementAndGet();
            answer(exchange, 401, "{\"error\":\"expired\"}");
        });
        server.createContext("/auth-refresh", exchange -> {
            refreshHits.incrementAndGet();
            if (refreshHits.get() == 1) {
                answer(exchange, 401, "{\"error\":\"expired\"}");
                return;
            }
            answer(exchange, 200, "{\"ok\":true}");
        });
        server.start();
        projectId = jdbc.queryForObject("SELECT id FROM tp_project ORDER BY id LIMIT 1", Long.class);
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

    private long surveySession(String goalPrefix, String path, String method, String envelope) {
        long sessionId = jdbc.queryForObject("""
                INSERT INTO tp_explore_session (project_id, goal_text, start_url, status,
                                                budget_snapshot, created_by, request_method,
                                                request_envelope)
                VALUES (?, ?, ?, 1, CAST('{}' AS JSONB), 0, ?, CAST(? AS JSONB))
                RETURNING id
                """, Long.class, projectId, goalPrefix + "http://127.0.0.1:" + port + path,
                "http://127.0.0.1:" + port + path, method, envelope);
        return sessionId;
    }

    private void cleanSession(long sessionId) {
        jdbc.update("DELETE FROM tp_ai_task_event WHERE job_kind = ? AND job_ref = ?",
                SurveyRequestProbe.JOB_KIND, String.valueOf(sessionId));
        jdbc.update("DELETE FROM tp_explore_session WHERE id = ?", sessionId);
    }

    /** Binds a real token login state under the fixture project. */
    private void bindTokenState(String stateName, String secret) {
        cleanState(stateName);
        credentialService.create(projectId, new CredentialInput("survey probe token", stateName, secret, null));
        loginStateService.register(projectId, new LoginStateInput(stateName, null, null, "token",
                stateName, secret, null, List.of("http://127.0.0.1"), "survey probe fixture"));
    }

    private void cleanState(String stateName) {
        jdbc.update("DELETE FROM tp_login_state WHERE project_id = ? AND state_name = ?",
                projectId, stateName);
        jdbc.update("DELETE FROM tp_credential WHERE project_id = ? AND cred_key = ?",
                projectId, stateName);
    }

    /** Session row that also binds a login state, like the survey door writes. */
    private long surveySessionWithState(String path, String method, String stateName) {
        return jdbc.queryForObject("""
                INSERT INTO tp_explore_session (project_id, goal_text, start_url, status,
                                                budget_snapshot, created_by, request_method,
                                                request_envelope, login_state_name)
                VALUES (?, ?, ?, 1, CAST('{}' AS JSONB), 0, ?, CAST(? AS JSONB), ?)
                RETURNING id
                """, Long.class, projectId,
                WebElementSurveyCollector.SURVEY_GOAL_PREFIX + "http://127.0.0.1:" + port + path,
                "http://127.0.0.1:" + port + path, method,
                "{\"method\":\"" + method + "\",\"auth\":{\"mode\":\"login-state\",\"state\":\""
                        + stateName + "\"}}", stateName);
    }

    /** Every summary and detail line the tail holds for one probe session. */
    private java.util.List<String> eventLines(long sessionId) {
        return jdbc.queryForList("SELECT coalesce(summary, '') || ' ' || coalesce(detail, '')"
                + " FROM tp_ai_task_event WHERE job_kind = ? AND job_ref = ?",
                String.class, SurveyRequestProbe.JOB_KIND, String.valueOf(sessionId));
    }

    @Test
    void storedEnvelopeIsReplayedWhileMaskedSecretStaysWithheld() throws Exception {
        String envelope = "{\"method\":\"POST\",\"headers\":{\"X-Trace\":\"t-1\","
                + "\"Authorization\":\"***\"},\"body\":" + BODY + ","
                + "\"auth\":{\"mode\":\"none\"}}";
        long sessionId = surveySession(WebElementSurveyCollector.SURVEY_GOAL_PREFIX,
                "/accept", "POST", envelope);
        try {
            SurveyProbeView view = sessionProbe.probeSession(sessionId);

            assertEquals("ACCEPTED", view.family(), view.summary());
            assertEquals(200, view.statusCode());
            assertEquals("POST", seenMethod.get());
            // The stored envelope rides a JSONB column, which normalizes key
            // order on the way in; the body content is what matters, not bytes.
            com.fasterxml.jackson.databind.ObjectMapper mapper =
                    new com.fasterxml.jackson.databind.ObjectMapper();
            assertEquals(mapper.readTree(BODY), mapper.readTree(seenBody.get()));
            assertEquals("t-1", seenHeaders.get("x-trace"));
            assertFalse(seenHeaders.containsKey("authorization"),
                    "a masked secret value must never be resent as the literal placeholder");
            assertEquals(1, view.maskedEntries());
            assertFalse(view.authHeaderApplied());
        } finally {
            cleanSession(sessionId);
        }
    }

    @Test
    void refusingTargetIsClassifiedWithoutThrowing() {
        long sessionId = surveySession(WebElementSurveyCollector.SURVEY_GOAL_PREFIX,
                "/refuse", "GET", null);
        try {
            SurveyProbeView view = sessionProbe.probeSession(sessionId);
            assertEquals("REFUSED", view.family(), view.summary());
            assertEquals(404, view.statusCode());
            assertEquals("GET", view.method());
        } finally {
            cleanSession(sessionId);
        }
    }

    @Test
    void nonSurveySessionIsRefusedNamingTheEntryPath() {
        long sessionId = surveySession("自由探索：", "/accept", "GET", null);
        try {
            ServiceException refused = assertThrows(ServiceException.class,
                    () -> sessionProbe.probeSession(sessionId));
            assertTrue(refused.getMessage().contains("页面元素库"),
                    "the refusal names where the survey entry lives: " + refused.getMessage());
        } finally {
            cleanSession(sessionId);
        }
    }

    @Test
    void expiredCredentialIsRetriedOnceThenPointsAtTheLedger() {
        String secret = "tk" + "-probe-451";
        String stateName = "sp_expired";
        bindTokenState(stateName, secret);
        long sessionId = surveySessionWithState("/auth-expired", "POST", stateName);
        try {
            SurveyProbeView view = sessionProbe.probeSession(sessionId);

            assertEquals("REFUSED", view.family(), view.summary());
            assertEquals(401, view.statusCode());
            assertTrue(view.authHeaderApplied());
            assertTrue(view.authRetried(), "an expired bound credential must be retried once");
            assertEquals(2, expiredHits.get(), "exactly one retry, never a loop");
            assertEquals("probe.guidance.auth_expired", view.guidanceKey());
            assertTrue(view.guidance().contains("登录态账本"), // no-cjk-keep: asserts the fix sentence names the ledger entry
                    "the fix names the ledger entry: " + view.guidance());
            assertTrue(view.guidance().contains("POST") && view.guidance().contains("401"),
                    "the reason names the method and the answer: " + view.guidance());
            // Four faces stay masked: the view text and every tail frame.
            assertFalse(view.guidance().contains(secret));
            assertFalse(view.summary().contains(secret));
            for (String line : eventLines(sessionId)) {
                assertFalse(line.contains(secret), "secret leaked into the tail: " + line);
            }
        } finally {
            cleanSession(sessionId);
            cleanState(stateName);
        }
    }

    @Test
    void refreshedCredentialRecoversOnTheSingleRetry() {
        String stateName = "sp_refresh";
        bindTokenState(stateName, "tk" + "-probe-452");
        long sessionId = surveySessionWithState("/auth-refresh", "PUT", stateName);
        try {
            SurveyProbeView view = sessionProbe.probeSession(sessionId);

            assertEquals("ACCEPTED", view.family(), view.summary());
            assertEquals(200, view.statusCode());
            assertTrue(view.authRetried());
            assertEquals(2, refreshHits.get());
            assertEquals("probe.guidance.accepted", view.guidanceKey());
        } finally {
            cleanSession(sessionId);
            cleanState(stateName);
        }
    }

    @Test
    void refusalWithoutBoundLoginStateIsNotRetried() {
        long sessionId = surveySession(WebElementSurveyCollector.SURVEY_GOAL_PREFIX,
                "/auth-expired", "GET", null);
        try {
            SurveyProbeView view = sessionProbe.probeSession(sessionId);

            assertEquals("REFUSED", view.family(), view.summary());
            assertFalse(view.authRetried());
            assertEquals(1, expiredHits.get(), "no credential means nothing to retry");
            assertEquals("probe.guidance.refused", view.guidanceKey());
            assertTrue(view.guidance().contains("页面元素库"), // no-cjk-keep: asserts the fix sentence names the survey entry
                    "the fix names the survey entry: " + view.guidance());
        } finally {
            cleanSession(sessionId);
        }
    }
}
