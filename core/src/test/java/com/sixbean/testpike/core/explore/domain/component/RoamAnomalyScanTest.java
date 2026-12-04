package com.sixbean.testpike.core.explore.domain.component;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.explore.api.dto.ExploreSessionView;
import com.sixbean.testpike.core.explore.api.dto.ExploreStepInput;
import com.sixbean.testpike.core.project.domain.service.ProjectService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Roam anomaly detection wiring (segment two): one walk frame books every
 * channel hit on the shared anomaly door — console text, network failures
 * split by status into network vs dead-link with the executor attribution
 * payload passed through untouched, layout issues, and element references
 * the project page-element ledger does not cover. Replays of the same frame
 * never double rows (the door dedups per anchor), an empty ledger skips the
 * not-in-ledger channel honestly, and the run lookup routes only real roam
 * sessions (no run row means no booking).
 * <p>Real dev database, no mocks. Cleanup deletes only rows created here.
 */
@SpringBootTest(classes = CoreApplication.class)
@TestPropertySource(properties = {
        "testpike.scheduling.enabled=false",
        "testpike.prod-blacklist=prod.example.com"})
class RoamAnomalyScanTest {

    private static final String PAGE = "https://shop.example.test/checkout";

    @Autowired
    private RoamDispatch roamDispatch;
    @Autowired
    private RoamAnomalyLedger roamAnomalyLedger;
    @Autowired
    private RoamAnomalyScan roamAnomalyScan;
    @Autowired
    private ProjectService projectService;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final List<Long> fixtureRunIds = new java.util.ArrayList<>();
    private final List<Long> fixtureSessionIds = new java.util.ArrayList<>();
    private final List<Long> fixtureProjectIds = new java.util.ArrayList<>();
    private final List<Long> fixtureElementIds = new java.util.ArrayList<>();

    @Test
    void networkFailuresSplitByStatusAndKeepTheAttributionTriple() {
        long projectId = createProject();
        long runId = openRun(projectId);
        String frame = """
                {"name":"browser_action","arguments":{"url":"%s","netFailures":[
                  {"method":"POST","url":"https://shop.example.test/api/cart","status":500,"errorType":2},
                  {"method":"GET","url":"https://shop.example.test/promo/old","status":404,"errorType":1},
                  {"method":"GET","url":"https://shop.example.test/api/cfg","status":200}]}}"""
                .formatted(PAGE);
        int booked = roamAnomalyScan.scanFrame(projectId, runId, 0L, frame, null);
        assertEquals(2, booked, "one network failure + one dead link, the 200 stays out");

        List<String> kinds = jdbcTemplate.queryForList(
                "SELECT anomaly_kind || '@' || page_url FROM tp_roam_anomaly"
                        + " WHERE roam_run_id = ? ORDER BY anomaly_kind", String.class, runId);
        assertTrue(kinds.contains("dead-link@" + PAGE), kinds.toString());
        assertTrue(kinds.contains("network@" + PAGE), kinds.toString());
        String evidence = jdbcTemplate.queryForObject(
                "SELECT evidence::text FROM tp_roam_anomaly WHERE roam_run_id = ?"
                        + " AND anomaly_kind = 'network'", String.class, runId);
        assertTrue(evidence.contains("\"status\": \"500\""), evidence);
        assertTrue(evidence.contains("\"errorType\": 2"),
                "the executor attribution payload rides through un-reclassified");
    }

    @Test
    void consoleAndLayoutEntriesBookTheirOwnChannels() {
        long projectId = createProject();
        long runId = openRun(projectId);
        String frame = """
                {"arguments":{"url":"%s","consoleErrors":[
                    "Uncaught ReferenceError: cartTotal is not defined",
                    {"text":"Vue warn: Invalid prop passed"}],
                  "layoutIssues":[{"detail":"提交按钮溢出视口右缘"}]}}"""
                .formatted(PAGE);
        int booked = roamAnomalyScan.scanFrame(projectId, runId, 0L, frame, null);
        assertEquals(3, booked);
        List<String> byKind = jdbcTemplate.queryForList(
                "SELECT anomaly_kind || '#' || jsonb_extract_path_text(evidence, 'text')"
                        + " FROM tp_roam_anomaly WHERE roam_run_id = ? AND anomaly_kind = 'console'",
                String.class, runId);
        assertEquals(2, byKind.size(), byKind.toString());
        Integer layoutRows = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_roam_anomaly WHERE roam_run_id = ?"
                        + " AND anomaly_kind = 'layout'", Integer.class, runId);
        assertEquals(1, layoutRows);
    }

    @Test
    void elementReferenceMissingFromTheLedgerIsBookedAndCoveredNamesAreNot() {
        long projectId = createProject();
        long runId = openRun(projectId);
        seedLedgerElement(projectId, "加入购物车按钮");
        String frame = """
                {"arguments":{"url":"%s","target":"{{ELEM:立即购买按钮}}"}}"""
                .formatted(PAGE);
        String result = """
                {"observed":"点击 {{ELEM:加入购物车按钮}} 成功；{{ELEM:立即购买按钮}} 未见响应"}""";
        int booked = roamAnomalyScan.scanFrame(projectId, runId, 0L, frame, result);
        assertEquals(1, booked, "only the uncovered reference books");
        String anomaly = jdbcTemplate.queryForObject(
                "SELECT anomaly_kind || '#' || jsonb_extract_path_text(evidence, 'element')"
                        + " FROM tp_roam_anomaly WHERE roam_run_id = ?", String.class, runId);
        assertEquals("not-in-ledger#立即购买按钮", anomaly);
    }

    @Test
    void emptyLedgerProjectSkipsTheNotInLedgerChannelHonestly() {
        long projectId = createProject();
        long runId = openRun(projectId);
        String frame = """
                {"arguments":{"url":"%s","target":"{{ELEM:任意按钮}}"}}"""
                .formatted(PAGE);
        int booked = roamAnomalyScan.scanFrame(projectId, runId, 0L, frame, null);
        assertEquals(0, booked, "no ledger yet = nothing to be absent from");
    }

    @Test
    void replayingTheSameFrameNeverDoublesThePool() {
        long projectId = createProject();
        long runId = openRun(projectId);
        String frame = """
                {"arguments":{"url":"%s","consoleErrors":["boom"],"netFailures":[
                  {"method":"GET","url":"https://shop.example.test/api/x","status":503}]}}"""
                .formatted(PAGE);
        int first = roamAnomalyScan.scanFrame(projectId, runId, 0L, frame, null);
        int second = roamAnomalyScan.scanFrame(projectId, runId, 0L, frame, null);
        assertEquals(2, first);
        assertEquals(0, second, "the door dedups per anchor, replays book no new rows");
        Integer rows = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_roam_anomaly WHERE roam_run_id = ?",
                Integer.class, runId);
        assertEquals(2, rows);
    }

    @Test
    void stepWithoutARoamRunRowIsASilentNoOp() {
        long projectId = createProject();
        ExploreSessionView foreign = new ExploreSessionView();
        trySet(foreign, "setId", 999_999_999L);
        trySet(foreign, "setProjectId", projectId);
        int booked = roamAnomalyScan.onRoamStep(foreign,
                new ExploreStepInput(1, "{\"arguments\":{\"url\":\"" + PAGE
                        + "\",\"consoleErrors\":[\"orphan\"]}}", null, null, null, null, null));
        assertEquals(0, booked, "a session the roam ledger does not own books nothing");
    }

    // ---------------------------------------------------------------- fixtures

    private long openRun(long projectId) {
        long runId = roamDispatch.dispatch(1L, projectId,
                "走通结算流程", "https://shop.example.test/checkout", null);
        fixtureRunIds.add(runId);
        fixtureSessionIds.add(sessionIdOfRun(runId));
        return runId;
    }

    private long sessionIdOfRun(long runId) {
        Long sessionId = jdbcTemplate.queryForObject(
                "SELECT explore_session_id FROM tp_roam_run WHERE id = ?",
                Long.class, runId);
        return sessionId == null ? -1L : sessionId;
    }

    private void seedLedgerElement(long projectId, String name) {
        Long id = jdbcTemplate.queryForObject(
                "INSERT INTO tp_web_element (project_id, name, page_key, anchors, state)"
                        + " VALUES (?, ?, 'shop.example.test/checkout', '[]'::jsonb, 1)"
                        + " RETURNING id", Long.class, projectId, name);
        if (id != null) {
            fixtureElementIds.add(id);
        }
    }

    private static void trySet(Object target, String setter, Object value) {
        try {
            target.getClass().getMethod(setter, value.getClass()).invoke(target, value);
        } catch (Exception absent) {
            throw new AssertionError("ExploreSessionView setter missing: " + setter, absent);
        }
    }

    private long createProject() {
        String code = UUID.randomUUID().toString().substring(0, 8);
        return com.sixbean.testpike.core.support.ProjectFixtureRig.create(
                jdbcTemplate, projectService, 1L, fixtureProjectIds, "漫游检测项目" + code, code);
    }

    @AfterEach
    void cleanupFixtureRows() {
        for (Long id : fixtureElementIds) {
            jdbcTemplate.update("DELETE FROM tp_web_element WHERE id = ?", id);
        }
        com.sixbean.testpike.core.support.RoamFixtureSweep.releaseRunsAndSessions(
                jdbcTemplate, fixtureRunIds, fixtureSessionIds);
        fixtureElementIds.clear();
        com.sixbean.testpike.core.support.ProjectFixtureRig.sweep(
                jdbcTemplate, fixtureProjectIds);
        fixtureProjectIds.clear();
    }
}
