package com.sixbean.testpike.core.executor.domain.service.impl;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.executor.api.dto.AssertPerturbSummary;
import com.sixbean.testpike.core.executor.domain.service.AssertionValidityQueryService;
import com.sixbean.testpike.core.project.api.dto.ProjectCreateInput;
import com.sixbean.testpike.core.project.domain.service.ProjectService;
import com.sixbean.testpike.core.support.ExecProbeFixtures;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Kill-rate aggregation read on the assertion-validity mutation channel.
 * The per-case detail and coverage faces read this single aggregation
 * instead of re-deriving counters — kill-rate = killed / applied over the
 * probe face of the shared fidelity ledger (task_type = assert-perturb).
 * <p>Contracts nailed here:
 * ① one aggregated row per probed case: applied / killed / invalid counts
 *   and the derived rate (killed over applied, NOT over all rows);
 * ② a case without probe rows returns no row at all — the read face must
 *   let the UI show the honest empty state instead of a misleading 0%;
 * ③ rows that exist but were never applied (honest no-ops) keep the rate
 *   null for the same reason: zero denominator;
 * ④ other ledger planes sharing ref_case_id (doc-extract) never leak into
 *   the probe aggregation;
 * ⑤ an empty id list yields an empty result without touching SQL.
 * <p>Real chain: the project goes through the live service against the
 * chain-slot DB; probe rows are inserted on the exact ledger shape the
 * writeback books, purged via the shared exec-task cascade fixture.
 */
@SpringBootTest(classes = CoreApplication.class)
class AssertionValidityQueryServiceTest {

    @Autowired
    private AssertionValidityQueryService queryService;
    @Autowired
    private ProjectService projectService;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    private long projectId;
    private long probedCaseId;
    private long noOpCaseId;
    private long silentCaseId;
    private long probedTaskId;
    private long noOpTaskId;

    @BeforeEach
    void seedLedger() {
        long tag = System.nanoTime() % 1_000_000L;
        String code = "AVQ" + System.currentTimeMillis() % 100000L + tag;
        projectId = projectService.create(1L, new ProjectCreateInput(
                "assert-perturb-query-" + code, code, "zh-CN", "P1", null));
        probedCaseId = 920000L + tag * 3;
        noOpCaseId = probedCaseId + 1;
        silentCaseId = probedCaseId + 2;
        probedTaskId = seedTask(probedCaseId);
        noOpTaskId = seedTask(noOpCaseId);
        // Probed case: two killed + one invalid applied rows, one no-op row.
        insertProbeRow(probedCaseId, probedTaskId, "task-" + probedTaskId, 0, 1, 1);
        insertProbeRow(probedCaseId, probedTaskId, "task-" + probedTaskId, 1, 1, 1);
        insertProbeRow(probedCaseId, probedTaskId, "task-" + probedTaskId, 2, 1, 0);
        insertProbeRow(probedCaseId, probedTaskId, "task-" + probedTaskId, 3, 0, null);
        // No-op case: rows exist but nothing was ever applied.
        insertProbeRow(noOpCaseId, noOpTaskId, "task-" + noOpTaskId, 0, 0, null);
        // Other plane sharing the case anchor: must never be aggregated.
        jdbcTemplate.update("INSERT INTO tp_doc_extract_fidelity (ref_id, run_id, task_type) "
                + "VALUES (?, 'doc-extract-noise', 'doc-extract')", probedCaseId);
    }

    @AfterEach
    void removeFixtures() {
        // Ledger rows follow their exec task via the FK cascade; the
        // doc-extract noise row is not on that cascade, deleted explicitly.
        jdbcTemplate.update("DELETE FROM tp_doc_extract_fidelity WHERE run_id = 'doc-extract-noise'");
        ExecProbeFixtures.purgeTaskThenProject(jdbcTemplate, probedTaskId, projectId);
        ExecProbeFixtures.purgeTaskThenProject(jdbcTemplate, noOpTaskId, projectId);
    }

    @Test
    void aggregatesAppliedKilledAndInvalidPerCase() {
        List<AssertPerturbSummary> rows =
                queryService.summariesByCaseIds(List.of(probedCaseId, noOpCaseId, silentCaseId));
        assertEquals(2, rows.size(), "the silent case must not fabricate a row");
        AssertPerturbSummary probed = rows.stream()
                .filter(r -> r.caseId() == probedCaseId).findFirst().orElseThrow();
        assertEquals(3, probed.applied());
        assertEquals(2, probed.killed());
        assertEquals(1, probed.invalid());
        assertEquals(2.0 / 3.0, probed.killRate(), 1e-9);
    }

    @Test
    void zeroDenominatorKeepsTheRateNull() {
        AssertPerturbSummary noOp = queryService.summariesByCaseIds(List.of(noOpCaseId)).stream()
                .findFirst().orElseThrow();
        assertEquals(0, noOp.applied());
        assertNull(noOp.killRate(), "rows without an applied probe must not report 0%");
    }

    @Test
    void otherLedgerPlanesNeverLeakAndEmptyInputIsQuiet() {
        List<AssertPerturbSummary> rows = queryService.summariesByCaseIds(List.of(probedCaseId));
        assertEquals(1, rows.size(), "the doc-extract plane sharing the anchor stays out");
        assertEquals(3, rows.get(0).applied());
        assertTrue(queryService.summariesByCaseIds(List.of()).isEmpty());
        assertTrue(queryService.summariesByCaseIds(null).isEmpty());
    }

    private long seedTask(long caseId) {
        return jdbcTemplate.queryForObject(
                "INSERT INTO tp_exec_task (project_id, case_id, status, task_type) "
                        + "VALUES (?, ?, 3, 1) RETURNING id",
                Long.class, projectId, caseId);
    }

    /** Inserts one probe row on the exact writeback column shape. */
    private void insertProbeRow(long caseId, long taskId, String runId,
                                int seq, int applied, Integer killed) {
        jdbcTemplate.update("INSERT INTO tp_doc_extract_fidelity "
                        + "(ref_id, run_id, task_type, ref_case_id, probe_task_id, "
                        + " probe_family, probe_path, probe_seq, probe_applied, probe_killed, probe_reason) "
                        + "VALUES (?, ?, 'assert-perturb', ?, ?, 'field_null', '$.data.total', ?, ?, ?, ?)",
                caseId, runId, caseId, taskId, seq, applied, killed,
                applied == 1 ? null : "path-not-found");
    }
}
