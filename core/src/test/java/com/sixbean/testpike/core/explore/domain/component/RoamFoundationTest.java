package com.sixbean.testpike.core.explore.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.util.ExploreEnvelopeContract;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.project.domain.service.ProjectService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Roam-testing agent foundation : the goal dialect is the shared routing
 * marker (one word list in the common contract, no overlap with the two
 * survey dialects); dispatch writes exactly one explore session through the
 * same create chain plus one running row in tp_roam_run whose rules_snapshot
 * freezes the budget keys at dispatch time. Production hosts stay refused
 * while the allow switch is off and the refusal names host + settings path +
 * key literal. The anomaly ledger is idempotent per dedup anchor (a replay
 * returns the SAME row, zero extra writes) and refuses a channel outside the
 * five with the invalid value and the legal list named.
 * <p>Real dev database, no mocks. Cleanup deletes only rows created here.
 */
@SpringBootTest(classes = CoreApplication.class)
@TestPropertySource(properties = {
        "testpike.scheduling.enabled=false",
        "testpike.prod-blacklist=prod.example.com"})
class RoamFoundationTest {

    @Autowired
    private RoamDispatch roamDispatch;
    @Autowired
    private RoamAnomalyLedger roamAnomalyLedger;
    @Autowired
    private ProjectService projectService;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final List<Long> fixtureRunIds = new java.util.ArrayList<>();
    private final List<Long> fixtureSessionIds = new java.util.ArrayList<>();
    private final List<Long> fixtureProjectIds = new java.util.ArrayList<>();

    // ---------------------------------------------------------------- dialect

    @Test
    void roamGoalDialectIsSharedAndDisjointFromSurveyDialects() {
        assertTrue(ExploreEnvelopeContract.isRoamGoal("探索测试：走完下单流程"));
        assertFalse(ExploreEnvelopeContract.isRoamGoal("整站测绘：42 https://xx.com/"));
        assertFalse(ExploreEnvelopeContract.isRoamGoal("自由探索登录"));
        assertFalse(ExploreEnvelopeContract.isRoamGoal(null));
        assertFalse(ExploreEnvelopeContract.isSiteSurveyGoal("探索测试：走完下单流程"));
    }

    // ---------------------------------------------------------------- dispatch

    @Test
    void dispatchWritesOneSessionRowAndOneRunningLedgerRow() {
        long projectId = createProject();
        long runId = roamDispatch.dispatch(1L, projectId,
                "走完下单流程并核对订单号", "https://shop.example.test/checkout", null);
        fixtureRunIds.add(runId);
        assertTrue(runId > 0, "the dispatch returns its ledger row id");

        Map<String, Object> run = jdbcTemplate.queryForMap(
                "SELECT * FROM tp_roam_run WHERE id = ?", runId);
        long sessionId = ((Number) run.get("explore_session_id")).longValue();
        fixtureSessionIds.add(sessionId);
        assertEquals("running", run.get("status"));
        assertEquals("走完下单流程并核对订单号", run.get("target_text"));

        String goal = jdbcTemplate.queryForObject(
                "SELECT goal_text FROM tp_explore_session WHERE id = ?",
                String.class, sessionId);
        assertEquals("探索测试：走完下单流程并核对订单号", goal);

        String snapshot = jdbcTemplate.queryForObject(
                "SELECT rules_snapshot::text FROM tp_roam_run WHERE id = ?",
                String.class, runId);
        assertTrue(snapshot.contains("\"maxPages\""),
                "the walk budget is frozen at dispatch time");
        assertTrue(snapshot.contains("\"deadlineSeconds\""));
    }

    @Test
    void prePrefixedGoalNeverDoublesTheMarker() {
        long projectId = createProject();
        long runId = roamDispatch.dispatch(1L, projectId,
                "探索测试：再走一次首页", "https://shop.example.test/", null);
        fixtureRunIds.add(runId);
        Map<String, Object> run = jdbcTemplate.queryForMap(
                "SELECT * FROM tp_roam_run WHERE id = ?", runId);
        long sessionId = ((Number) run.get("explore_session_id")).longValue();
        fixtureSessionIds.add(sessionId);
        String goal = jdbcTemplate.queryForObject(
                "SELECT goal_text FROM tp_explore_session WHERE id = ?",
                String.class, sessionId);
        assertEquals("探索测试：再走一次首页", goal);
        assertEquals("再走一次首页", run.get("target_text"));
    }

    @Test
    void productionHostIsRefusedWithGuidance() {
        long projectId = createProject();
        ServiceException refusal = assertThrowsServiceException(() ->
                roamDispatch.dispatch(1L, projectId, "走一遍后台",
                        "https://prod.example.com/admin", null));
        String message = refusal.getMessage();
        assertTrue(message.contains("prod.example.com"), "the matched host is named");
        assertTrue(message.contains("系统设置"), "the settings path is named");
        assertTrue(message.contains("explore.roam.allow-prod"), "the key literal is named");
        assertEquals(0, sessionCountOf(projectId), "nothing is written before the guard");
    }

    @Test
    void blankGoalAndBlankUrlNameTheMissingField() {
        long projectId = createProject();
        ServiceException goalRefusal = assertThrowsServiceException(() ->
                roamDispatch.dispatch(1L, projectId, "   ", "https://x.test/", null));
        assertTrue(goalRefusal.getMessage().contains("目标描述为空"));
        ServiceException urlRefusal = assertThrowsServiceException(() ->
                roamDispatch.dispatch(1L, projectId, "走通登录", "  ", null));
        assertTrue(urlRefusal.getMessage().contains("起始地址为空"));
    }

    // ---------------------------------------------------------------- ledger

    @Test
    void anomalyReplayWithSameDedupAnchorKeepsOneRow() {
        long projectId = createProject();
        long runId = roamDispatch.dispatch(1L, projectId,
                "核对价格展示", "https://shop.example.test/item/1", null);
        fixtureRunIds.add(runId);
        long sessionId = sessionIdOfRun(runId);
        fixtureSessionIds.add(sessionId);

        long first = roamAnomalyLedger.record(projectId, runId, sessionId,
                "console", "https://shop.example.test/item/1", null,
                Map.of("text", "Uncaught TypeError: price is undefined"));
        long second = roamAnomalyLedger.record(projectId, runId, sessionId,
                "CONSOLE ", "https://shop.example.test/item/1", null,
                Map.of("text", "Uncaught TypeError: price is undefined"));
        assertTrue(first > 0);
        assertEquals(first, second, "a replay resolves to the same ledger row");
        Integer rows = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_roam_anomaly WHERE roam_run_id = ?",
                Integer.class, runId);
        assertEquals(1, rows, "replays never double the pool");
        assertEquals(1, roamAnomalyLedger.listOpen(runId).size());
    }

    @Test
    void unknownChannelIsRefusedNamingValueAndLegalList() {
        long projectId = createProject();
        long runId = roamDispatch.dispatch(1L, projectId,
                "检查死链", "https://shop.example.test/blog", null);
        fixtureRunIds.add(runId);
        long sessionId = sessionIdOfRun(runId);
        fixtureSessionIds.add(sessionId);

        ServiceException refusal = assertThrowsServiceException(() ->
                roamAnomalyLedger.record(projectId, runId, sessionId,
                        "telepathy", "https://shop.example.test/blog", null, Map.of()));
        String message = refusal.getMessage();
        assertTrue(message.contains("telepathy"), "the invalid value is named");
        assertTrue(message.contains("not-in-ledger"), "the five channels are listed");
        assertTrue(message.contains("Process details"), "a revisit entry is named: " + message);
    }

    @Test
    void consumedStatusMovesOutOfTheOpenPoolAndStaleUpdateReportsFalse() {
        long projectId = createProject();
        long runId = roamDispatch.dispatch(1L, projectId,
                "浏览商品列表", "https://shop.example.test/list", null);
        fixtureRunIds.add(runId);
        long sessionId = sessionIdOfRun(runId);
        fixtureSessionIds.add(sessionId);
        long anomalyId = roamAnomalyLedger.record(projectId, runId, sessionId,
                "dead-link", "https://shop.example.test/list", null,
                Map.of("href", "/gone", "statusCode", 404));

        assertTrue(roamAnomalyLedger.markConsumed(anomalyId, "drafted"));
        assertEquals(0, roamAnomalyLedger.listOpen(runId).size());
        assertFalse(roamAnomalyLedger.markConsumed(anomalyId, "drafted"),
                "the row already left the open pool");
        assertThrowsServiceException(() ->
                roamAnomalyLedger.markConsumed(anomalyId, "telepathy"));
    }

    // ---------------------------------------------------------------- fixtures

    private long sessionIdOfRun(long runId) {
        Long sessionId = jdbcTemplate.queryForObject(
                "SELECT explore_session_id FROM tp_roam_run WHERE id = ?",
                Long.class, runId);
        return sessionId == null ? -1L : sessionId;
    }

    private int sessionCountOf(long projectId) {
        Integer counted = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_explore_session WHERE project_id = ?",
                Integer.class, projectId);
        return counted == null ? 0 : counted;
    }

    private static ServiceException assertThrowsServiceException(Runnable action) {
        try {
            action.run();
        } catch (ServiceException expected) {
            return expected;
        }
        throw new AssertionError("expected a ServiceException, got none");
    }

    private long createProject() {
        String code = UUID.randomUUID().toString().substring(0, 8);
        return com.sixbean.testpike.core.support.ProjectFixtureRig.create(
                jdbcTemplate, projectService, 1L, fixtureProjectIds, "探索测试项目" + code, code);
    }

    @AfterEach
    void cleanupFixtureRows() {
        com.sixbean.testpike.core.support.RoamFixtureSweep.releaseRunsAndSessions(
                jdbcTemplate, fixtureRunIds, fixtureSessionIds);
        com.sixbean.testpike.core.support.ProjectFixtureRig.sweep(
                jdbcTemplate, fixtureProjectIds);
        fixtureProjectIds.clear();
    }
}
