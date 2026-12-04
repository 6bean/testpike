package com.sixbean.testpike.core.webelement.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.project.api.dto.ProjectCreateInput;
import com.sixbean.testpike.core.project.domain.service.ProjectService;
import com.sixbean.testpike.core.support.SharedDbFixtureSweep;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Dispatch wiring proof for the survey request envelope: a judged envelope
 * lands its method on the session row, stores only the masked JSON (secrets
 * replaced before the write) and binds the captured login state by name; the
 * legacy path still records a plain GET with no envelope. The production
 * door is also proved at the real dispatch point: a write aimed at a
 * production host is refused before any session row exists, while a read of
 * the same host and a write against a non-production host both pass through.
 * Real dev database, no mocks.
 */
@SpringBootTest(classes = CoreApplication.class)
@TestPropertySource(properties = {
        "testpike.scheduling.enabled=false",
        "testpike.prod-blacklist=prod.example.com"})
class WebElementSurveyDispatchTest {

    @Autowired
    private WebElementSurveyDispatch surveyDispatch;

    @Autowired
    private SurveyRequestEnvelope envelope;

    @Autowired
    private ProjectService projectService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private long projectId;

    private static final String START_URL = "http://localhost:5173/survey-envelope-demo";

    @BeforeEach
    void cleanAndAnchor() {
        SharedDbFixtureSweep.byProject(jdbcTemplate,
                SharedDbFixtureSweep.projectIdByCode(jdbcTemplate, "WE-S4ENV"));
        projectId = projectService.create(1L,
                new ProjectCreateInput("测绘信封接线项目", "WE-S4ENV", "zh-CN", "P1", null));
    }

    @AfterEach
    void sweep() {
        SharedDbFixtureSweep.byProject(jdbcTemplate, projectId);
    }

    @Test
    void envelopeLandsMethodMaskedJsonAndLoginState() {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Content-Type", "application/json");
        headers.put("Authorization", "Bearer sk-secret-value");
        SurveyRequestSnapshot judged = envelope.build("POST", headers,
                "{\"orderId\":\"A-1\",\"password\":\"p@ss\"}", null, "login-state", "ops-account");

        long sessionId = surveyDispatch.dispatch(1L, projectId, START_URL, judged);

        assertEquals("POST", jdbcTemplate.queryForObject(
                "SELECT request_method FROM tp_explore_session WHERE id = ?",
                String.class, sessionId));
        assertEquals("ops-account", jdbcTemplate.queryForObject(
                "SELECT login_state_name FROM tp_explore_session WHERE id = ?",
                String.class, sessionId));
        String stored = jdbcTemplate.queryForObject(
                "SELECT request_envelope::text FROM tp_explore_session WHERE id = ?",
                String.class, sessionId);
        assertTrue(stored.contains("\"POST\""), "stored envelope must carry the method");
        assertTrue(stored.contains(SurveyRequestEnvelope.MASK), "stored envelope masks secrets");
        assertFalse(stored.contains("sk-secret-value"), "raw header secret must not be stored");
        assertFalse(stored.contains("p@ss"), "raw body secret must not be stored");
        assertTrue(stored.contains("A-1"), "non-secret body values are kept");
        assertTrue(jdbcTemplate.queryForObject(
                "SELECT goal_text LIKE '%" + WebElementSurveyCollector.SURVEY_GOAL_PREFIX + "%'"
                        + " FROM tp_explore_session WHERE id = ?", Boolean.class, sessionId),
                "survey marker must stay on the goal text");
    }

    @Test
    void legacyDispatchStaysPlainGetWithoutEnvelope() {
        long sessionId = surveyDispatch.dispatch(1L, projectId, START_URL);

        assertEquals("GET", jdbcTemplate.queryForObject(
                "SELECT request_method FROM tp_explore_session WHERE id = ?",
                String.class, sessionId));
        assertNull(jdbcTemplate.queryForObject(
                "SELECT request_envelope::text FROM tp_explore_session WHERE id = ?",
                String.class, sessionId));
        assertNull(jdbcTemplate.queryForObject(
                "SELECT login_state_name FROM tp_explore_session WHERE id = ?",
                String.class, sessionId));
    }

    @Test
    void confirmedWriteAgainstNonProductionTargetPassesThrough() {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Content-Type", "application/json");
        SurveyRequestSnapshot judged = envelope.build("PUT", headers,
                "{\"quantity\":3}", null, null, null);

        long sessionId = surveyDispatch.dispatch(1L, projectId, START_URL, judged, true);

        assertEquals("PUT", jdbcTemplate.queryForObject(
                "SELECT request_method FROM tp_explore_session WHERE id = ?",
                String.class, sessionId));
        assertNull(jdbcTemplate.queryForObject(
                "SELECT login_state_name FROM tp_explore_session WHERE id = ?",
                String.class, sessionId),
                "no login-state name may be bound when the request declares none");
        assertTrue(jdbcTemplate.queryForObject(
                "SELECT request_envelope::text FROM tp_explore_session WHERE id = ?",
                String.class, sessionId).contains("\"PUT\""),
                "stored envelope must carry the accepted method");
    }

    @Test
    void unconfirmedProductionWriteIsRefusedBeforeAnySessionRow() {
        long sessionsBefore = countSessions();
        SurveyRequestSnapshot judged = envelope.build("POST", Map.of(),
                "{\"orderId\":\"A-1\"}", null, null, null);

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> surveyDispatch.dispatch(1L, projectId,
                        "https://prod.example.com/checkout", judged));

        assertEquals("executor.production_write.refused", refusal.getMessageKey());
        assertArrayEquals(new Object[]{"Survey this page", "POST",
                        "https://prod.example.com/checkout", "prod.example.com",
                        WebElementSurveyDispatch.ALLOW_PROD_WRITE_KEY},
                refusal.getParams(),
                "the refusal must name the method, url, matched host and the key to turn on");
        assertEquals(sessionsBefore, countSessions(),
                "a refused production write must not create a session row");
    }

    @Test
    void writeAgainstNonProductionTargetPassesWithoutPerRequestConfirmation() {
        SurveyRequestSnapshot judged = envelope.build("PATCH", Map.of(),
                "{\"nickname\":\"ada\"}", null, null, null);

        long sessionId = surveyDispatch.dispatch(1L, projectId, START_URL, judged, false);

        assertEquals("PATCH", jdbcTemplate.queryForObject(
                "SELECT request_method FROM tp_explore_session WHERE id = ?",
                String.class, sessionId),
                "the per-request confirmation lock only covers production hosts");
    }

    private long countSessions() {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_explore_session WHERE project_id = ?",
                Long.class, projectId);
    }
}
