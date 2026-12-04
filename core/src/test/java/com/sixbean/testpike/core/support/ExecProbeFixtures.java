package com.sixbean.testpike.core.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.core.config.api.dto.ConfigInput;
import com.sixbean.testpike.core.config.domain.service.ConfigService;
import com.sixbean.testpike.core.executor.api.dto.ExecTaskInfo;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Shared fixture rig for the exec-task probe family (assertion-perturb
 * planner, probe-ledger writeback, step-heal evidence writeback): the task
 * info builder and the teardown purge exist once for all three consumers.
 * <p>Task rows must be deleted first: the V716 probe ledger and the V554
 * evidence rows cascade from tp_exec_task (R57 terminal deletion through the
 * task FK), so one task delete settles every child row it carried. The
 * project tail (membership, then the project itself) follows in FK order.
 * <p>Extracted from the writeback/self-heal teardowns that had grown
 * byte-identical copies (dup gate account, r345; convergence r347) — a
 * fourth consumer references this single source instead of a copy.
 */
public final class ExecProbeFixtures {

    private ExecProbeFixtures() {
    }

    /**
     * Map-shaped builder for the {@code ExecTaskInfo} hook argument. A null
     * caseId omits the key entirely, keeping every unrelated field at the
     * record default — the exact byte shape each test used before the rig
     * extraction.
     */
    public static ExecTaskInfo taskInfo(ObjectMapper mapper, long taskId, long projectId,
                                        Long caseId, int taskType) {
        Map<String, Object> shape = new LinkedHashMap<>();
        shape.put("id", taskId);
        shape.put("projectId", projectId);
        shape.put("taskType", taskType);
        if (caseId != null) {
            shape.put("caseId", caseId);
        }
        return mapper.convertValue(shape, ExecTaskInfo.class);
    }

    /** Delete one fixture task (its cascading ledger rows go with it), then the project. */
    public static void purgeTaskThenProject(JdbcTemplate jdbcTemplate, long taskId, long projectId) {
        jdbcTemplate.update("DELETE FROM tp_exec_task WHERE id = ?", taskId);
        purgeProject(jdbcTemplate, projectId);
    }

    /**
     * Flip a shipped tp_sys_config row through the service write path so the
     * config cache converges (raw SQL would leave it stale); the shipped
     * group/type/description ride the existing row unchanged. Shared by the
     * assertion-perturb planner and sweep tests — one flip implementation.
     */
    public static void setConfigValue(JdbcTemplate jdbcTemplate, ConfigService configService,
                                      String key, String value) {
        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT id, group_name, value_type, encrypt_flag, description "
                        + "FROM tp_sys_config WHERE config_key = ?", key);
        configService.update(1L, ((Number) row.get("id")).longValue(), new ConfigInput(
                key, value, (String) row.get("group_name"), (String) row.get("value_type"),
                ((Number) row.get("encrypt_flag")).intValue(), (String) row.get("description")));
    }

    /**
     * Settles one assertion-perturb probe run on the shared fidelity ledger
     * exactly as the writeback component would: one applied note per given
     * killed flag (null = unapplied, carrying only its honest no-op reason).
     * Returns the probe task id the run rides on; deleting that task cascades
     * the ledger rows away (V716 FK), so callers track the task only.
     * Extracted from the grade-promoter contract test when the result-relay
     * wiring test became the second consumer (R40 single source).
     */
    public static long settleProbeRun(JdbcTemplate jdbcTemplate, long projectId, long caseId,
                                      Integer... killedPerNote) {
        long probeTaskId = jdbcTemplate.queryForObject(
                "INSERT INTO tp_exec_task (project_id, case_id, status, task_type) "
                        + "VALUES (?, ?, 3, 1) RETURNING id", Long.class, projectId, caseId);
        for (int seq = 0; seq < killedPerNote.length; seq++) {
            Integer killed = killedPerNote[seq];
            jdbcTemplate.update("""
                    INSERT INTO tp_doc_extract_fidelity
                            (ref_id, run_id, task_type, ref_case_id, probe_task_id,
                             probe_family, probe_path, probe_seq, probe_applied, probe_killed, probe_reason)
                    VALUES (?, ?, 'assert-perturb', ?, ?, 'field-missing', '$.data.total', ?, ?, ?, ?)
                    """,
                    caseId, "exec-task-" + probeTaskId, caseId, probeTaskId, seq,
                    killed == null ? 0 : 1, killed,
                    killed == null ? "target-absent" : null);
        }
        return probeTaskId;
    }

    /** Project-level tail: membership then the project row. */
    public static void purgeProject(JdbcTemplate jdbcTemplate, long projectId) {
        jdbcTemplate.update("DELETE FROM tp_user_project WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM tp_project WHERE id = ?", projectId);
    }
}
