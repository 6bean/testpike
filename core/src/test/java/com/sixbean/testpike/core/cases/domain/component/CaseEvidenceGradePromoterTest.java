package com.sixbean.testpike.core.cases.domain.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.executor.api.dto.ExecResultInput;
import com.sixbean.testpike.core.executor.api.dto.ExecTaskInfo;
import com.sixbean.testpike.core.project.api.dto.ProjectCreateInput;
import com.sixbean.testpike.core.project.domain.service.ProjectService;
import com.sixbean.testpike.core.support.ExecProbeFixtures;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/**
 * On-site evidence-grade settlement (owner of the on-site path to the top
 * grade): a functional
 * case run that passed while the assertion-perturbation probe account shows
 * the platform re-verified its assertions must raise
 * {@code tp_test_case.evidence_grade} to 3 through this single write point.
 * <p>Contracts nailed here:
 * ① pass + latest applied-probe run fully killed + grade below 3 → grade 3
 *   with a refreshed updated_at (the platform genuinely re-proved evidence);
 * ② a surviving (applied, not-killed) probe in the latest run keeps the
 *   grade unchanged — an assertion the mutation could not break is weak
 *   evidence, never grade 3;
 * ③ no probe rows at all, a failed run, a non-functional task type or an
 *   already-3 row on replay all settle zero writes (monotone, idempotent —
 *   no timestamp churn when the guard rejects);
 * ④ the newest applied run decides: an older invalid-assertion run does not
 *   block promotion once a later full-kill run landed;
 * ⑤ off-site rows (grade 1/2) follow the same evidence rule — origin does
 *   not cap a genuinely re-proved case, and the existing script write-back
 *   reproof path stays untouched (its registered-trial semantics are its own);
 * ⑥ a relay pointing at a retired case id is logged and swallowed — the
 *   result relay chain must never break because of this hook.
 * <p>Real chain: project through the live service against the chain-slot
 * DB, case/task/ledger rows inserted directly (the hook reads settled
 * shapes), every fixture purged in teardown with ledger rows cascading
 * through the probe-task FK (R57 terminal deletion through the task FK).
 */
@SpringBootTest(classes = CoreApplication.class)
class CaseEvidenceGradePromoterTest {

    @Autowired
    private CaseEvidenceGradePromoter promoter;
    @Autowired
    private ProjectService projectService;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private ObjectMapper objectMapper;

    private long projectId;
    private long caseId;
    private final List<Long> probeTaskIds = new ArrayList<>();

    @BeforeEach
    void seedProject() {
        String code = "EGP" + System.currentTimeMillis() % 100000000L;
        projectId = projectService.create(1L, new ProjectCreateInput(
                "证据分级站内升型项目" + code, code, "zh-CN", "P1", null));
    }

    @AfterEach
    void removeFixtures() {
        for (Long probeTaskId : probeTaskIds) {
            jdbcTemplate.update("DELETE FROM tp_exec_task WHERE id = ?", probeTaskId);
        }
        jdbcTemplate.update("DELETE FROM tp_exec_task WHERE case_id = ?", caseId);
        jdbcTemplate.update("DELETE FROM tp_test_case WHERE id = ?", caseId);
        ExecProbeFixtures.purgeProject(jdbcTemplate, projectId);
    }

    /** Case row at a declared starting grade; returns nothing, keeps caseId. */
    private void seedCase(int startGrade) {
        caseId = jdbcTemplate.queryForObject(
                "INSERT INTO tp_test_case (case_no, project_id, title, evidence_grade) "
                        + "VALUES (?, ?, ?, ?) RETURNING id",
                Long.class, "EG-" + projectId, projectId, "站内升型用例", startGrade);
    }

    /**
     * Settles one probe run on the shared fidelity ledger exactly as the
     * writeback component would: one applied note per given killed flag
     * (null = unapplied, carrying only its honest no-op reason).
     */
    private void seedProbeRun(Integer... killedPerNote) {
        probeTaskIds.add(ExecProbeFixtures.settleProbeRun(jdbcTemplate, projectId, caseId,
                killedPerNote));
    }

    private void promote(String result, int taskType) {
        // The settling pass run is its own task; the hook only needs its shape.
        long runTaskId = jdbcTemplate.queryForObject(
                "INSERT INTO tp_exec_task (project_id, case_id, status, task_type) "
                        + "VALUES (?, ?, 3, ?) RETURNING id", Long.class, projectId, caseId, taskType);
        probeTaskIds.add(runTaskId);
        ExecTaskInfo task = ExecProbeFixtures.taskInfo(objectMapper, runTaskId, projectId, caseId, taskType);
        ExecResultInput input = objectMapper.convertValue(
                Map.of("taskId", runTaskId, "result", result), ExecResultInput.class);
        promoter.onResultSubmitted(task, input);
    }

    private int grade() {
        Integer value = jdbcTemplate.queryForObject(
                "SELECT evidence_grade FROM tp_test_case WHERE id = ?", Integer.class, caseId);
        return value == null ? -1 : value;
    }

    private String updatedAt() {
        return jdbcTemplate.queryForObject(
                "SELECT updated_at::text FROM tp_test_case WHERE id = ?", String.class, caseId);
    }

    @Test
    void passWithAllAppliedProbesKilledRaisesGradeTo3() {
        seedCase(0);
        seedProbeRun(1, 1);
        String before = updatedAt();
        promote("pass", 1);
        assertEquals(3, grade());
        assertNotEquals(before, updatedAt(), "a genuine evidence change refreshes updated_at");
    }

    @Test
    void appliedProbeSurvivingRunNeverRaises() {
        seedCase(0);
        seedProbeRun(1, 0);
        promote("pass", 1);
        assertEquals(0, grade());
    }

    @Test
    void passingRunWithoutAnyProbeNeverRaises() {
        seedCase(0);
        promote("pass", 1);
        assertEquals(0, grade());
    }

    @Test
    void failedRunNeverRaisesEvenWithValidProbes() {
        seedCase(0);
        seedProbeRun(1);
        promote("fail", 1);
        assertEquals(0, grade());
    }

    @Test
    void replayAfterSettlementKeepsRowFrozen() {
        seedCase(0);
        seedProbeRun(1);
        promote("pass", 1);
        assertEquals(3, grade());
        String settledAt = updatedAt();
        promote("pass", 1);
        assertEquals(3, grade());
        assertEquals(settledAt, updatedAt(), "replay through the grade guard writes zero rows");
    }

    @Test
    void offSiteGradeTwoRowIsRaisedMonotonically() {
        seedCase(2);
        seedProbeRun(1);
        promote("pass", 1);
        assertEquals(3, grade());
    }

    @Test
    void latestAppliedRunDecidesAcrossRuns() {
        seedCase(0);
        seedProbeRun(0);   // older run: assertion survived the mutation
        seedProbeRun(1);   // later run: fully killed, the current verdict
        promote("pass", 1);
        assertEquals(3, grade());
    }

    @Test
    void nonFunctionalTaskTypeIsIgnored() {
        seedCase(0);
        seedProbeRun(1);
        promote("pass", 2);
        assertEquals(0, grade());
    }

    @Test
    void settledRelayWithoutCaseRowIsLoggedNotThrown() {
        seedCase(0);
        seedProbeRun(1);
        long runTaskId = jdbcTemplate.queryForObject(
                "INSERT INTO tp_exec_task (project_id, case_id, status, task_type) "
                        + "VALUES (?, ?, 3, 1) RETURNING id", Long.class, projectId, caseId);
        probeTaskIds.add(runTaskId);
        jdbcTemplate.update("DELETE FROM tp_test_case WHERE id = ?", caseId);
        long missingCaseAnchor = caseId;
        caseId = 0L; // teardown must not re-delete; the row is already gone
        ExecTaskInfo task = ExecProbeFixtures.taskInfo(objectMapper, runTaskId, projectId, missingCaseAnchor, 1);
        ExecResultInput input = objectMapper.convertValue(
                Map.of("taskId", runTaskId, "result", "pass"), ExecResultInput.class);
        assertDoesNotThrow(() -> promoter.onResultSubmitted(task, input));
        assertEquals(0, countCaseRow(missingCaseAnchor));
    }

    private int countCaseRow(long id) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_test_case WHERE id = ?", Integer.class, id);
        return count == null ? 0 : count;
    }
}
