package com.sixbean.testpike.core.linkage.domain.component;

import com.sixbean.testpike.core.CoreApplication;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Orphan impact-ledger sweep contract: a pending impact row whose upstream
 * object row no longer exists can never be acted on — the grouped-card
 * panel, the urge scan and the escalation all resolve the upstream row
 * first. Such rows must reach the ledger's consumed terminal (status 4 +
 * consumed_at) through the sweep, live rows must be untouched, and a second
 * sweep must be a no-op (idempotent replay, same shape as the migration
 * backfill).
 */
@SpringBootTest(classes = CoreApplication.class)
class LinkageImpactOrphanSweepTest {

    /** Consumed terminal of tp_linkage_impact.status. */
    private static final int STATUS_CONSUMED = 4;

    @Autowired
    private LinkageImpactOrphanSweeper sweeper;

    @Autowired
    private com.sixbean.testpike.core.mock.domain.service.MockStubService mockStubService;

    @Autowired
    private NamedParameterJdbcTemplate jdbc;

    private final List<String> ownedEdgeKeys = new ArrayList<>();
    private final List<Long> ownedCaseIds = new ArrayList<>();
    private final List<Long> ownedProjectIds = new ArrayList<>();
    private final List<Long> ownedSpaceIds = new ArrayList<>();
    private final List<Long> ownedStubIds = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        if (!ownedStubIds.isEmpty()) {
            jdbc.update("DELETE FROM tp_mock_stub WHERE id IN (:ids)",
                    new MapSqlParameterSource("ids", ownedStubIds));
            ownedStubIds.clear();
        }
        if (!ownedSpaceIds.isEmpty()) {
            jdbc.update("DELETE FROM tp_mock_space WHERE id IN (:ids)",
                    new MapSqlParameterSource("ids", ownedSpaceIds));
            ownedSpaceIds.clear();
        }
        if (!ownedEdgeKeys.isEmpty()) {
            jdbc.update("DELETE FROM tp_linkage_impact WHERE edge_key IN (:keys)",
                    new MapSqlParameterSource("keys", ownedEdgeKeys));
            ownedEdgeKeys.clear();
        }
        if (!ownedCaseIds.isEmpty()) {
            jdbc.update("DELETE FROM tp_test_case WHERE id IN (:ids)",
                    new MapSqlParameterSource("ids", ownedCaseIds));
            ownedCaseIds.clear();
        }
        if (!ownedProjectIds.isEmpty()) {
            com.sixbean.testpike.core.support.SharedDbFixtureSweep.byProject(
                    jdbc.getJdbcTemplate(),
                    ownedProjectIds.stream().mapToLong(Long::longValue).toArray());
            ownedProjectIds.clear();
        }
    }

    private long seedImpact(String upstreamType, long upstreamId, int status) {
        String edgeKey = "t768sweep." + System.nanoTime() + "." + ownedEdgeKeys.size();
        ownedEdgeKeys.add(edgeKey);
        jdbc.update("INSERT INTO tp_linkage_impact (edge_key, upstream_object_type,"
                        + " upstream_object_id, upstream_version, downstream_object_type,"
                        + " downstream_id, disposition_strategy, status, consumed_at)"
                        + " VALUES (:key, :utype, :uid, 1, 'script', 990000001,"
                        + " 'grouped_draft', :status, NULL)",
                new MapSqlParameterSource("key", edgeKey)
                        .addValue("utype", upstreamType)
                        .addValue("uid", upstreamId)
                        .addValue("status", status));
        return upstreamId;
    }

    private Map<String, Object> rowOf(String edgeKey) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT status, consumed_at FROM tp_linkage_impact WHERE edge_key = :key",
                new MapSqlParameterSource("key", edgeKey));
        assertTrue(!rows.isEmpty(), "fixture row must exist: " + edgeKey);
        return rows.get(0);
    }

    @Test
    void orphanPendingRowsReachTheConsumedTerminal() {
        long ghostCase = 991_000_001L;
        long ghostDoc = 991_000_002L;
        seedImpact("case", ghostCase, 2);
        seedImpact("doc", ghostDoc, 1);
        int swept = sweeper.sweepAll();
        assertTrue(swept >= 2, "both ghost-kind pending rows must be swept, got " + swept);
        String firstKey = ownedEdgeKeys.get(0);
        String secondKey = ownedEdgeKeys.get(1);
        assertEquals(STATUS_CONSUMED, ((Number) rowOf(firstKey).get("status")).intValue());
        assertNotNull(rowOf(firstKey).get("consumed_at"));
        assertEquals(STATUS_CONSUMED, ((Number) rowOf(secondKey).get("status")).intValue());
        assertNotNull(rowOf(secondKey).get("consumed_at"));
    }

    @Test
    void rowsWithLiveUpstreamStayPending() {
        long projectId = 988_000_001L + System.nanoTime() % 1000L;
        ownedProjectIds.add(projectId);
        jdbc.update("INSERT INTO tp_project (id, name, code) OVERRIDING SYSTEM VALUE "
                        + "VALUES (:id, :name, :code)",
                new MapSqlParameterSource("id", projectId)
                        .addValue("name", "清扫保留夹具项目" + projectId)
                        .addValue("code", "SWPQ" + projectId));
        long caseId = 992_000_001L + System.nanoTime() % 1000L;
        ownedCaseIds.add(caseId);
        jdbc.update("INSERT INTO tp_test_case (id, case_no, project_id, title)"
                        + " OVERRIDING SYSTEM VALUE VALUES (:id, :no, :pid, '清扫保留夹具用例')",
                new MapSqlParameterSource("id", caseId)
                        .addValue("no", "TC-SWEEP-" + caseId)
                        .addValue("pid", projectId));
        seedImpact("case", caseId, 2);
        String liveKey = ownedEdgeKeys.get(ownedEdgeKeys.size() - 1);
        sweeper.sweepAll();
        assertEquals(2, ((Number) rowOf(liveKey).get("status")).intValue(),
                "a live upstream row must never be swept to the terminal");
    }

    @Test
    void sweepIsIdempotentOnReplay() {
        seedImpact("case", 991_000_003L, 3);
        sweeper.sweepAll();
        int secondRound = sweeper.sweepAll();
        assertEquals(0, secondRound,
                "already-terminal rows must not be counted again by a replayed sweep");
    }

    /**
     * Delete-path hook: removing a mock rule through the real service must
     * finalize its pending impact rows in the same call — no waiting for the
     * daily backstop. This is the functional witness for the one-line hooks in
     * the document/perf/mock delete paths (single-source sweeper, R40).
     */
    @Test
    void ruleDeleteHookFinalizesImpactsSynchronously() {
        long projectId = 988_000_002L + System.nanoTime() % 1000L;
        ownedProjectIds.add(projectId);
        jdbc.update("INSERT INTO tp_project (id, name, code) OVERRIDING SYSTEM VALUE "
                        + "VALUES (:id, :name, :code)",
                new MapSqlParameterSource("id", projectId)
                        .addValue("name", "同步清扫夹具项目" + projectId)
                        .addValue("code", "SYNQ" + projectId));
        Long space = jdbc.queryForObject(
                "INSERT INTO tp_mock_space (project_id, name, space_key) VALUES (:p, :n, :k) RETURNING id",
                new MapSqlParameterSource("p", projectId)
                        .addValue("n", "同步清扫夹具空间" + projectId)
                        .addValue("k", "syncs" + projectId),
                Long.class);
        assertNotNull(space);
        ownedSpaceIds.add(space);
        Long stub = jdbc.queryForObject(
                "INSERT INTO tp_mock_stub (space_id, name, method, path_pattern, source)"
                        + " VALUES (:s, :n, 'GET', '/sync-sweep', 'manual') RETURNING id",
                new MapSqlParameterSource("s", space)
                        .addValue("n", "同步清扫夹具桩" + projectId),
                Long.class);
        assertNotNull(stub);
        ownedStubIds.add(stub);

        seedImpact("mock", stub, 1);
        String key = ownedEdgeKeys.get(ownedEdgeKeys.size() - 1);

        mockStubService.delete(stub);

        assertEquals(STATUS_CONSUMED, ((Number) rowOf(key).get("status")).intValue(),
                "the delete hook must finalize the removed rule's pending impact row");
        assertNotNull(rowOf(key).get("consumed_at"));
    }
}
