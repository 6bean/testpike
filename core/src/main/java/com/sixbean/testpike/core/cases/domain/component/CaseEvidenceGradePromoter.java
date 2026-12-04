package com.sixbean.testpike.core.cases.domain.component;

import com.sixbean.testpike.core.executor.api.dto.ExecResultInput;
import com.sixbean.testpike.core.executor.api.dto.ExecTaskInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Single write point that raises an on-site case to evidence grade 3 once
 * the platform itself has re-verified its assertions.
 * <p>Grading scale (tp_test_case.evidence_grade, V552): 0 generated without
 * a run, 1/2 landed by the off-site write-back channel, 3 platform
 * re-proof passed. This component owns the on-site path of the top grade:
 * a functional case run that relayed {@code pass} while the
 * assertion-perturbation probe account (the shared fidelity ledger rows the
 * probe writeback settles, task tag assert-perturb, V716) shows every
 * applied probe of the newest applied run actually killed its assertion.
 * A surviving (applied, not-killed) probe means the assertion does not pin
 * its data, so no promotion; no probe rows at all means the platform never
 * re-verified, so the grade honestly stays where it is.
 * <p>Shape decisions:
 * ① origin does not cap evidence — grade 1/2 rows raise too when genuinely
 *   re-proved, while the existing script write-back reproof path
 *   (registered trial task, own settlement) stays untouched;
 * ② monotone and idempotent — the update guard rejects anything already at
 *   3, so a replayed relay writes zero rows and leaves updated_at frozen;
 * ③ recency boundary — the newest applied probe run decides. Script edits
 *   after a probe run should settle a fresh probe run to re-earn the grade;
 *   tracking per-script probe freshness would mean a second state machine,
 *   deliberately not built;
 * ④ functional case runs only (task type 1); perf/app relays never carry
 *   this plane.
 * <p>Hook contract: call from the executor result-relay tail after the
 * terminal UPDATE and after the probe-writeback hook, in the same
 * transaction, so same-run notes are settled before they are read. Any
 * failure is logged and swallowed — a grading problem must never break the
 * result relay chain. No resources are created here (read plus one
 * conditional UPDATE), so there is nothing to recycle.
 */
@Component
public class CaseEvidenceGradePromoter {

    private static final Logger log = LoggerFactory.getLogger(CaseEvidenceGradePromoter.class);

    /** Fidelity-ledger plane tag of the assertion-validity probes (V716). */
    private static final String PROBE_TASK_TYPE = "assert-perturb";

    /** Functional case runs; mirrors the sibling relay-hook guards. */
    private static final int TASK_TYPE_FUNCTIONAL = 1;

    /** Terminal grade: platform re-proof passed (V552 column contract). */
    private static final int GRADE_PLATFORM_REPROOF = 3;

    private static final String LATEST_APPLIED_RUN_SQL = """
            SELECT run_id FROM tp_doc_extract_fidelity
            WHERE task_type = :taskType AND ref_case_id = :caseId AND probe_applied = 1
            ORDER BY id DESC LIMIT 1
            """;

    private static final String WEAK_PROBE_COUNT_SQL = """
            SELECT count(*) FROM tp_doc_extract_fidelity
            WHERE task_type = :taskType AND ref_case_id = :caseId AND run_id = :runId
              AND probe_applied = 1 AND probe_killed IS DISTINCT FROM 1
            """;

    private static final String PROMOTE_SQL = """
            UPDATE tp_test_case SET evidence_grade = :grade, updated_at = now()
            WHERE id = :caseId AND evidence_grade < :grade AND deleted = 0
            """;

    private final NamedParameterJdbcTemplate namedJdbcTemplate;

    public CaseEvidenceGradePromoter(NamedParameterJdbcTemplate namedJdbcTemplate) {
        this.namedJdbcTemplate = namedJdbcTemplate;
    }

    /** Result-relay tail hook: see class contract. Never throws. */
    public void onResultSubmitted(ExecTaskInfo task, ExecResultInput input) {
        if (task.taskType() != TASK_TYPE_FUNCTIONAL || !"pass".equals(input.result())) {
            return;
        }
        try {
            if (reproofSettled(task.caseId())) {
                int raised = namedJdbcTemplate.update(PROMOTE_SQL,
                        new MapSqlParameterSource()
                                .addValue("grade", GRADE_PLATFORM_REPROOF)
                                .addValue("caseId", task.caseId()));
                if (raised > 0) {
                    log.info("case {} raised to evidence grade {} by platform assertion re-proof",
                            task.caseId(), GRADE_PLATFORM_REPROOF);
                }
            }
        } catch (RuntimeException hookFailure) {
            log.warn("evidence-grade promotion skipped for task {} (case {}): {}",
                    task.id(), task.caseId(), hookFailure.toString());
        }
    }

    /**
     * True when the platform mutation channel has re-verified the case:
     * an applied probe run exists and its newest one killed every applied
     * assertion probe.
     */
    private boolean reproofSettled(long caseId) {
        MapSqlParameterSource probeParams = new MapSqlParameterSource()
                .addValue("taskType", PROBE_TASK_TYPE)
                .addValue("caseId", caseId);
        List<String> latestRuns = namedJdbcTemplate.queryForList(
                LATEST_APPLIED_RUN_SQL, probeParams, String.class);
        if (latestRuns.isEmpty()) {
            return false;
        }
        Long weak = namedJdbcTemplate.queryForObject(WEAK_PROBE_COUNT_SQL,
                probeParams.addValue("runId", latestRuns.get(0)), Long.class);
        return weak != null && weak == 0L;
    }
}
