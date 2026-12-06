package com.sixbean.testpike.core.explore.domain.service.impl;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.CoreApplication;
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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Close loop of the roam agent: the anomalies one walk booked become defect
 * drafts on the generic dialog-draft ledger (no second write path), and one
 * anomaly converts into a regression case carrying a stable roam anchor so the
 * case traces back to the exact run and anomaly row.
 * <p>Replay safety is asserted on both halves — a second click over a consumed
 * pool adds nothing, and converting twice returns the case already on record
 * instead of minting a twin. A foreign anomaly id refuses with the number it was
 * given plus where to recover the right row.
 * <p>Real dev database, no mocks. Cleanup deletes only rows created here.
 */
@SpringBootTest(classes = CoreApplication.class)
@TestPropertySource(properties = {
        "testpike.scheduling.enabled=false",
        "testpike.prod-blacklist=prod.example.com"})
class RoamCloseLoopTest {

    private static final String PAGE = "https://shop.example.test/cart";

    @Autowired
    private RoamCloseLoopService roamCloseLoopService;
    @Autowired
    private RoamFixtureHarness harness;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final List<Long> createdCaseIds = new java.util.ArrayList<>();

    @Test
    void openAnomaliesRaiseOneDefectDraftEachAndASecondClickAddsNothing() {
        long projectId = harness.openProject("漫游闭环项目");
        long runId = harness.openRun(projectId, "走通购物车结算", PAGE);
        harness.bookAnomaly(runId, projectId, "console", PAGE,
                Map.of("text", "Uncaught TypeError: cannot read plan list"));
        harness.bookAnomaly(runId, projectId, "dead-link", PAGE + "/missing",
                Map.of("url", PAGE + "/missing", "status", 404));

        assertEquals(2, roamCloseLoopService.raiseDefectDrafts(1L, runId));
        assertEquals(2, defectDraftsOf(projectId));
        assertEquals(List.of("drafted", "drafted"), harness.statusesOf(runId),
                "each anomaly records who consumed it");

        assertEquals(0, roamCloseLoopService.raiseDefectDrafts(1L, runId),
                "a second click over a drained pool must not duplicate the cards");
        assertEquals(2, defectDraftsOf(projectId));
    }

    @Test
    void oneAnomalyConvertsToASingleRegressionCaseCarryingTheRoamAnchor() {
        long projectId = harness.openProject("漫游闭环项目");
        long runId = harness.openRun(projectId, "走通购物车结算", PAGE);
        long anomalyId = harness.bookAnomaly(runId, projectId, "not-in-ledger", PAGE,
                Map.of("reference", "{{ELEM:结算按钮}}"));

        long caseId = roamCloseLoopService.convertAnomalyToCase(1L, runId, anomalyId);
        createdCaseIds.add(caseId);
        String sourceRef = "roam:" + runId + ":" + anomalyId;

        assertEquals(sourceRef, jdbcTemplate.queryForObject(
                "SELECT source_ref FROM tp_test_case WHERE id = ?", String.class, caseId));
        assertTrue(count("SELECT COUNT(*) FROM tp_case_step WHERE case_id = ?", caseId) >= 1,
                "the regression case needs at least the replay step of the anomaly");

        assertEquals(caseId, roamCloseLoopService.convertAnomalyToCase(1L, runId, anomalyId),
                "replaying the conversion returns the case on record");
        assertEquals(1, count("SELECT COUNT(*) FROM tp_test_case WHERE source_ref = ?", sourceRef),
                "no twin case may appear for the same anomaly");
    }

    @Test
    void conversionRefusesAnAnomalyOutsideTheRunAndNamesWhatItReceived() {
        long runId = harness.openRun(harness.openProject("漫游闭环项目"),
                "走通购物车结算", PAGE);
        long foreignRun = harness.openRun(harness.openProject("漫游他项目"),
                "走通别家流程", "https://other.example.test/home");
        long foreignAnomaly = harness.bookAnomaly(foreignRun,
                harness.projectIds().get(harness.projectIds().size() - 1),
                "console", "https://other.example.test/home",
                Map.of("text", "belongs to another walk"));

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> roamCloseLoopService.convertAnomalyToCase(1L, runId, foreignAnomaly));
        assertTrue(refusal.getMessage().contains(String.valueOf(foreignAnomaly)),
                "the refusal must point at the id it was given: " + refusal.getMessage());
        assertTrue(refusal.getMessage().contains("autonomous exploration")
                        || refusal.getMessage().contains("Process details"),
                "the refusal must say where to recover the right row: " + refusal.getMessage());
        assertEquals(0, count("SELECT COUNT(*) FROM tp_test_case WHERE source_ref = ?",
                "roam:" + runId + ":" + foreignAnomaly));
    }

    private int defectDraftsOf(long projectId) {
        return count("SELECT COUNT(*) FROM tp_ai_chat_draft WHERE project_id = ?"
                + " AND object_type = 'DEFECT_WRITE' AND session_id IS NULL", projectId);
    }

    private int count(String sql, Object arg) {
        Integer rows = jdbcTemplate.queryForObject(sql, Integer.class, arg);
        return rows == null ? 0 : rows;
    }

    @AfterEach
    void cleanupFixtureRows() {
        for (Long caseId : createdCaseIds) {
            jdbcTemplate.update("DELETE FROM tp_case_step WHERE case_id = ?", caseId);
            jdbcTemplate.update("DELETE FROM tp_test_case WHERE id = ?", caseId);
        }
        createdCaseIds.clear();
        for (Long projectId : harness.projectIds()) {
            jdbcTemplate.update("DELETE FROM tp_defect WHERE project_id = ?", projectId);
            jdbcTemplate.update("DELETE FROM tp_ai_chat_draft WHERE project_id = ?", projectId);
            jdbcTemplate.update("DELETE FROM tp_test_case WHERE project_id = ?", projectId);
        }
        harness.release();
    }
}
