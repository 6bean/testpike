package com.sixbean.testpike.core.executor.domain.component;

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

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Assertion-validity probe writeback (03 protocol trailing key
 * perturbNotes, assertion-validity mutation channel). The executor relays one audit row
 * per requested response perturbation; this component is the single place
 * that settles those rows on the generalized fidelity ledger
 * tp_doc_extract_fidelity (task_type = assert-perturb, V716) instead of a
 * second ledger table.
 * <p>Contracts nailed here:
 * ① one row per note with the join face (ref_id = case, run_id scoped to
 *   the exec task, probe_seq in relay order) and the verdict settlement:
 *   applied + failed run = killed, applied + passed run = invalid
 *   assertion (killed 0), unapplied = no verdict with the honest reason;
 * ② absent trailing key and non-functional task types write zero rows
 *   (legacy relays keep their exact shape, trailing-key precedent);
 * ③ an un-parseable note plane is logged and swallowed — the result relay
 *   chain must never break because of this hook;
 * ④ oversized family/path/reason values clamp to their column widths so
 *   one long observation cannot drop the whole batch;
 * ⑤ R57 bound: probe rows cascade with the exec task (probe_task_id FK),
 *   while ref_case_id stays FK-free by design (case retirement must not
 *   destroy historical verdicts, element_id precedent).
 * <p>Real chain: the project is created through the live service against
 * the chain-slot DB; the task row is inserted directly (the hook only
 * needs an existing tp_exec_task id) and every fixture is purged by
 * project/task scope in teardown.
 */
@SpringBootTest(classes = CoreApplication.class)
class AssertionValidityProbeLedgerWritebackTest {

    private static final AtomicLong SEQ = new AtomicLong();

    @Autowired
    private AssertionValidityProbeLedgerWriteback writeback;
    @Autowired
    private ProjectService projectService;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private ObjectMapper objectMapper;

    private long projectId;
    private long caseId;
    private long taskId;

    @BeforeEach
    void seedProject() {
        long tag = SEQ.incrementAndGet();
        String code = "AVP" + System.currentTimeMillis() % 100000000L + tag;
        projectId = projectService.create(1L, new ProjectCreateInput(
                "断言有效性探针项目" + code, code, "zh-CN", "P1", null));
        caseId = 910000L + tag;
        taskId = jdbcTemplate.queryForObject(
                "INSERT INTO tp_exec_task (project_id, case_id, status, task_type) "
                        + "VALUES (?, ?, 3, 1) RETURNING id",
                Long.class, projectId, caseId);
    }

    @AfterEach
    void removeFixtures() {
        // Probe rows follow the task via the V716 FK cascade — the shared
        // purge fixture is the single cleanup anchor (R57 terminal deletion).
        ExecProbeFixtures.purgeTaskThenProject(jdbcTemplate, taskId, projectId);
    }

    private ExecTaskInfo task(int taskType) {
        return ExecProbeFixtures.taskInfo(objectMapper, taskId, projectId, caseId, taskType);
    }

    private ExecResultInput input(String result, Object notes) {
        Map<String, Object> shape = new LinkedHashMap<>();
        shape.put("taskId", taskId);
        shape.put("result", result);
        if (notes != null) {
            shape.put("perturbNotes", notes);
        }
        return objectMapper.convertValue(shape, ExecResultInput.class);
    }

    private static Map<String, Object> note(String family, String path,
                                            boolean applied, Integer target, String reason) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("family", family);
        row.put("path", path);
        row.put("applied", applied);
        if (target != null) {
            row.put("target", target);
        }
        if (reason != null) {
            row.put("reason", reason);
        }
        return row;
    }

    private List<Map<String, Object>> storedRows() {
        return jdbcTemplate.queryForList(
                "SELECT * FROM tp_doc_extract_fidelity WHERE run_id = ? ORDER BY probe_seq",
                "exec-task-" + taskId);
    }

    /**
     * Numeric face of one stored column: the JDBC layer returns smallint as
     * Integer through queryForList, so the ledger assertions compare the
     * int value, never the boxed type (assertion-shape correction, same
     * numeric semantics).
     */
    private static Integer intAt(Map<String, Object> row, String column) {
        Object value = row.get(column);
        return value == null ? null : ((Number) value).intValue();
    }

    @Test
    void failedRunSettlesAppliedNotesAsKilledAndKeepsNoOpReasonRow() {
        writeback.onResultSubmitted(task(1), input("fail", List.of(
                note("field_null", "$.data.total", true, 2, null),
                note("status_tamper", "$.status", true, null, null),
                note("array_clear", null, false, null, "no-target"))));
        List<Map<String, Object>> rows = storedRows();
        assertEquals(3, rows.size());
        Map<String, Object> first = rows.get(0);
        assertEquals(caseId, first.get("ref_id"));
        assertEquals(caseId, first.get("ref_case_id"));
        assertEquals(taskId, first.get("probe_task_id"));
        assertEquals("assert-perturb", first.get("task_type"));
        assertEquals("field_null", first.get("probe_family"));
        assertEquals("$.data.total", first.get("probe_path"));
        assertEquals(2, first.get("probe_target"));
        assertEquals(1, intAt(first, "probe_applied"));
        assertEquals(1, intAt(first, "probe_killed"));
        assertNull(first.get("probe_reason"));
        assertEquals(1, intAt(rows.get(1), "probe_killed"));
        assertNull(rows.get(1).get("probe_target"));
        Map<String, Object> third = rows.get(2);
        assertEquals(0, intAt(third, "probe_applied"));
        assertNull(third.get("probe_killed"));
        assertEquals("no-target", third.get("probe_reason"));
    }

    @Test
    void passedRunBooksAppliedNoteAsInvalidAssertion() {
        writeback.onResultSubmitted(task(1), input("pass", List.of(
                note("boundary_flip", "$.enabled", true, 1, null))));
        List<Map<String, Object>> rows = storedRows();
        assertEquals(1, rows.size());
        assertEquals(1, intAt(rows.get(0), "probe_applied"));
        assertEquals(0, intAt(rows.get(0), "probe_killed"));
    }

    @Test
    void absentKeyWritesZeroRowsAndPerfRelaySkipsThePlane() {
        writeback.onResultSubmitted(task(1), input("pass", null));
        writeback.onResultSubmitted(task(5), input("fail",
                List.of(note("precision_trunc", "$.price", true, null, null))));
        assertEquals(0, storedRows().size());
        // The probe replay is dispatched as an api-test task (task_type 4):
        // its relayed notes must settle, not be dropped by a functional-only
        // guard (the real dispatch shape after the worker-routing fix).
        writeback.onResultSubmitted(task(4), input("fail",
                List.of(note("precision_trunc", "$.price", true, null, null))));
        List<Map<String, Object>> rows = storedRows();
        assertEquals(1, rows.size());
        assertEquals(1, intAt(rows.get(0), "probe_applied"));
        assertEquals(1, intAt(rows.get(0), "probe_killed"));
    }

    @Test
    void malformedNotePlaneIsSwallowedAndKeepsRelayAlive() {
        // A list of plain strings cannot map onto note rows: the writeback
        // drops the note plane but never rethrows into submitResult.
        assertDoesNotThrow(() -> writeback.onResultSubmitted(
                task(1), input("fail", List.of("not-a-note-row"))));
        assertEquals(0, storedRows().size());
    }

    @Test
    void oversizedNoteFieldsClampToColumnWidthsAndStillLand() {
        writeback.onResultSubmitted(task(1), input("fail", List.of(
                note("x".repeat(40), "p".repeat(300), false, null, "r".repeat(40)))));
        List<Map<String, Object>> rows = storedRows();
        assertEquals(1, rows.size());
        assertEquals(32, ((String) rows.get(0).get("probe_family")).length());
        assertEquals(256, ((String) rows.get(0).get("probe_path")).length());
        assertEquals(32, ((String) rows.get(0).get("probe_reason")).length());
    }

    @Test
    void taskDeletionCascadesProbeRows() {
        writeback.onResultSubmitted(task(1), input("pass", List.of(
                note("field_null", "$.a", true, null, null),
                note("array_clear", "$.b", true, null, null))));
        assertEquals(2, storedRows().size());
        jdbcTemplate.update("DELETE FROM tp_exec_task WHERE id = ?", taskId);
        List<Map<String, Object>> after = jdbcTemplate.queryForList(
                "SELECT 1 FROM tp_doc_extract_fidelity WHERE probe_task_id = ?", taskId);
        assertTrue(after.isEmpty());
        // teardown deletes the task row again — harmless (idempotent anchor)
        taskId = -1L;
    }
}
