package com.sixbean.testpike.core.apiaccess.domain.component;

import com.sixbean.testpike.core.CoreApplication;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Governance catalog posture of the execution and report-center read doors.
 *
 * <p>Three read entries were kept closed while their data visibility was not yet provably
 * equal to the page contract (the batch verdict and process-run reads, and the program
 * overview). The alignment evidence lives in the change-eval verdict table: 228 and 918 now
 * share the exact row-anchor shape already shipped for the batch detail rows (row_owner_entity = batch,
 * row_owner_id_param = id, membership guarding through the same single-source row lookup),
 * and 885 filters inside the core service through the same visible-project source the page
 * uses, so no row anchor is needed on the door. The report-center detail read takes the
 * report row anchor: the new bridge reproduces the page's two visibility tiers (project rows
 * guarded by membership, global/program rows administrator-only), so the door's visible range
 * equals the page contract. The report-center list read is aligned through the core door
 * component ReportCenterListScopeDoor, which mirrors the page chain's three refusal tiers on
 * the same shared membership decision; because the alignment lives inside core rather than on
 * an addressable row, the catalog row carries no anchor either.
 *
 * <p>Real dev database, no mocks: governance registering is a data-side action that takes
 * effect without a rebuild, so the only honest check is the live table matching the verdict.
 */
@SpringBootTest(classes = CoreApplication.class)
class ExecutionReportDoorAlignmentGovernanceTest {

    // Rows are addressed by endpoint key: a numeric id is a projection of one
    // database's replay order, and on a fresh schema-init database the same ids
    // designate different endpoints (which is why this test passed locally and
    // failed on the first-install check).
    private static final String VERDICT_ROW = "GET /internal/batches/{id}/verdict";
    private static final String PROCESS_RUNS_ROW = "GET /internal/batches/{id}/process-runs";
    private static final String PROGRAM_OVERVIEW_ROW = "GET /internal/report-center/program-overview";
    private static final String CENTER_LIST_ROW = "GET /internal/report-center";
    private static final String CENTER_GET_ROW = "GET /internal/report-center/{id}";

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Map<String, Object> row(String endpointKey) {
        return jdbcTemplate.queryForMap(
                "select reachable, scope_verified, row_owner_entity, row_owner_id_param,"
                        + " exclude_reason from tp_ai_api_access_governance where endpoint_key = ?", endpointKey);
    }

    @Test
    void batchVerdictReadCarriesTheBatchRowAnchor() {
        assertBatchAnchored(row(VERDICT_ROW));
    }

    @Test
    void processRunsReadCarriesTheBatchRowAnchor() {
        assertBatchAnchored(row(PROCESS_RUNS_ROW));
    }

    @Test
    void programOverviewReadIsAlignedThroughTheServiceScopeSource() {
        assertServiceAlignedWithoutAnchor(row(PROGRAM_OVERVIEW_ROW));
    }

    @Test
    void reportCenterListIsAlignedThroughTheCoreScopeDoor() {
        assertServiceAlignedWithoutAnchor(row(CENTER_LIST_ROW));
    }

    @Test
    void reportCenterDetailCarriesTheReportRowAnchor() {
        Map<String, Object> row = row(CENTER_GET_ROW);
        assertEquals(1, intValue(row, "reachable"));
        assertEquals(1, intValue(row, "scope_verified"));
        assertEquals("report", row.get("row_owner_entity"));
        assertEquals("id", row.get("row_owner_id_param"));
        assertNull(row.get("exclude_reason"));
    }

    private void assertBatchAnchored(Map<String, Object> row) {
        assertEquals(1, intValue(row, "reachable"));
        assertEquals(1, intValue(row, "scope_verified"));
        assertEquals("batch", row.get("row_owner_entity"));
        assertEquals("id", row.get("row_owner_id_param"));
        assertNull(row.get("exclude_reason"));
    }

    private void assertServiceAlignedWithoutAnchor(Map<String, Object> row) {
        assertEquals(1, intValue(row, "reachable"));
        assertEquals(1, intValue(row, "scope_verified"));
        assertNull(row.get("exclude_reason"));
        // The visibility scope is enforced inside core (service filter or door component),
        // so the catalog row deliberately carries no row anchor.
        assertNull(row.get("row_owner_entity"));
        assertNull(row.get("row_owner_id_param"));
    }

    private int intValue(Map<String, Object> row, String column) {
        return ((Number) row.get(column)).intValue();
    }
}
