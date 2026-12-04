package com.sixbean.testpike.core.explore.domain.service.impl;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.explore.api.dto.RoamAnomalyRowView;
import com.sixbean.testpike.core.explore.api.dto.RoamRunInfoView;
import com.sixbean.testpike.core.explore.domain.service.RoamCloseLoopService;
import com.sixbean.testpike.core.support.RoamFixtureHarness;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Read door of the roam close loop: the close list must resolve the ledger
 * row from the session the operator is looking at (attribution comes from the
 * database, never from a caller-supplied project), must show consumed rows
 * next to open ones so a second click cannot hide what was already handled,
 * and must answer a session without a roam ledger honestly with nothing
 * instead of an error.
 * <p>Real dev database, no mocks. Cleanup deletes only rows created here.
 */
@SpringBootTest(classes = CoreApplication.class)
@TestPropertySource(properties = {
        "testpike.scheduling.enabled=false",
        "testpike.prod-blacklist=prod.example.com"})
class RoamCloseLoopReadDoorTest {

    private static final String PAGE = "https://shop.example.test/cart";

    @Autowired
    private RoamCloseLoopService roamCloseLoopService;
    @Autowired
    private RoamFixtureHarness harness;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private com.sixbean.testpike.core.config.domain.component.ConfigCacheHolder configCacheHolder;

    @Test
    void runOfSessionResolvesAttributionForADispatchedWalk() {
        long projectId = harness.openProject("漫游读门项目");
        long runId = harness.openRun(projectId, "走通购物车结算", PAGE);
        long sessionId = harness.sessionOf(runId);

        RoamRunInfoView run = roamCloseLoopService.runOfSession(sessionId);
        assertNotNull(run, "a dispatched walk owns exactly one roam ledger row");
        assertEquals(runId, run.runId());
        assertEquals(projectId, run.projectId());
        assertTrue(run.targetText().contains("走通购物车结算"),
                "the stored goal carries the operator's own words: " + run.targetText());
        assertEquals(PAGE, run.startUrl());
    }

    @Test
    void anomalyListingCoversOpenAndConsumedRowsWithTheirState() {
        long projectId = harness.openProject("漫游读门项目");
        long runId = harness.openRun(projectId, "走通购物车结算", PAGE);
        harness.bookAnomaly(runId, projectId, "console", PAGE,
                Map.of("text", "Uncaught TypeError: cannot read plan list"));
        harness.bookAnomaly(runId, projectId, "dead-link", PAGE + "/missing",
                Map.of("url", PAGE + "/missing", "status", 404));
        assertEquals(2, roamCloseLoopService.raiseDefectDrafts(1L, runId));
        harness.bookAnomaly(runId, projectId, "network", PAGE,
                Map.of("url", PAGE + "/api/plan", "status", 500));

        List<RoamAnomalyRowView> rows = roamCloseLoopService.listAnomalies(runId).rows();
        assertEquals(3, rows.size(), "consumed rows stay on the close list");
        assertEquals(List.of("drafted", "drafted", "open"),
                rows.stream().map(RoamAnomalyRowView::status).toList());
        assertEquals(List.of("console", "dead-link", "network"),
                rows.stream().map(RoamAnomalyRowView::anomalyKind).toList());
        assertTrue(rows.stream().allMatch(r -> !r.evidenceDigest().isBlank()),
                "every row shows what the channel recorded");
        assertTrue(rows.get(2).pageUrl().contains("/cart"));
    }

    @Test
    void doorsAnswerHonestEmptyForUnknownIds() {
        assertNull(roamCloseLoopService.runOfSession(999999999L),
                "a session without a roam ledger reads as none, not as an error");
        com.sixbean.testpike.core.explore.api.dto.RoamAnomalyListView emptyWindow =
                roamCloseLoopService.listAnomalies(999999999L);
        assertEquals(List.of(), emptyWindow.rows());
        assertEquals(0, emptyWindow.total());
    }

    @Test
    void anomalyListingWindowsToTheCapAndCarriesHonestTotal() {
        long projectId = harness.openProject("漫游窗口项目");
        long runId = harness.openRun(projectId, "走查目录页", PAGE);
        java.util.List<String> previous = jdbcTemplate.queryForList(
                "SELECT config_value FROM tp_sys_config WHERE config_key = ?",
                String.class, "explore.roam.anomaly-list-cap");
        jdbcTemplate.update("""
                INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description)
                VALUES ('explore.roam.anomaly-list-cap', '20', '系统', 'int', 0, 'fixture window cap')
                ON CONFLICT (config_key) DO UPDATE SET config_value = '20'""");
        configCacheHolder.put("explore.roam.anomaly-list-cap", "20");
        try {
            for (int i = 0; i < 25; i++) {
                harness.bookAnomaly(runId, projectId, "network", PAGE + "?probe=" + i,
                        Map.of("url", PAGE + "?probe=" + i, "status", 500));
            }
            com.sixbean.testpike.core.explore.api.dto.RoamAnomalyListView window =
                    roamCloseLoopService.listAnomalies(runId);
            assertEquals(25, window.total(), "the honest total counts every booked anomaly");
            assertEquals(20, window.listCap(), "the hot key value is served, not the default");
            assertEquals(20, window.rows().size(), "the window keeps the newest rows only");
            assertTrue(window.rows().get(0).pageUrl().contains("probe=5"),
                    "the oldest served row is the sixth booking, older ones are dropped");
            assertTrue(window.rows().get(19).pageUrl().contains("probe=24"),
                    "the last served row is the newest booking");
        } finally {
            if (previous.isEmpty()) {
                jdbcTemplate.update("DELETE FROM tp_sys_config WHERE config_key = 'explore.roam.anomaly-list-cap'");
                configCacheHolder.remove("explore.roam.anomaly-list-cap");
            } else {
                jdbcTemplate.update("UPDATE tp_sys_config SET config_value = ? WHERE config_key = 'explore.roam.anomaly-list-cap'",
                        previous.get(0));
                configCacheHolder.put("explore.roam.anomaly-list-cap", previous.get(0));
            }
        }
    }

    @AfterEach
    void cleanupFixtureRows() {
        for (Long projectId : harness.projectIds()) {
            jdbcTemplate.update("DELETE FROM tp_defect WHERE project_id = ?", projectId);
            jdbcTemplate.update("DELETE FROM tp_ai_chat_draft WHERE project_id = ?", projectId);
            jdbcTemplate.update("DELETE FROM tp_test_case WHERE project_id = ?", projectId);
        }
        harness.release();
    }
}
