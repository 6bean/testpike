package com.sixbean.testpike.core.executor.domain.component;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.core.executor.api.dto.ExecResultInput;
import com.sixbean.testpike.core.executor.api.dto.ExecTaskInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * Assertion-validity probe writeback for the response-perturbation mutation channel
 * (03 protocol trailing key perturbNotes). The executor relays one audit
 * note per requested response perturbation
 * ({family, path, applied[, target][, reason]}); this component is the
 * single place that settles those notes as rows on the generalized
 * fidelity ledger tp_doc_extract_fidelity under task_type
 * 'assert-perturb' (V716) — the invalid-assertion account that feeds the
 * per-case kill rate. No second ledger table (ruling: generalize the
 * existing fidelity ledger, V473/V543 plane precedent).
 * <p>Verdict settlement: a probe task targets one assertion row, so the
 * task verdict joins straight onto every applied note — applied + failed
 * run = killed (the assertion pins its data), applied + passed run =
 * invalid assertion (killed 0, counted against the kill rate), unapplied =
 * no verdict, the machine-readable no-op reason stays on the row.
 * <p>Row shape contract: family/path/reason clamp to their declared column
 * widths so one oversized observation can never fail the whole batch and
 * take the relay chain with it (same discipline as the heal-evidence
 * writeback).
 * <p>Hook contract: called at the tail of ExecTaskServiceImpl.submitResult
 * after the terminal UPDATE, in the same transaction; the idempotent early
 * return on non-RUNNING tasks protects the hook from duplicate rewrites,
 * and any failure here is logged and swallowed — a ledger problem must
 * never break the result relay chain. R57: probe rows cascade with the
 * exec task (probe_task_id FK); ref_case_id stays FK-free on purpose — a
 * case retired after the run must not destroy historical verdicts.
 */
@Component
public class AssertionValidityProbeLedgerWriteback {

    private static final Logger log = LoggerFactory.getLogger(AssertionValidityProbeLedgerWriteback.class);

    /** Ledger plane tag of the assertion-validity face (V716). */
    static final String TASK_TYPE = "assert-perturb";

    /** Run-scope token face: one probe run per exec task (V473 identity pair). */
    static final String RUN_ID_PREFIX = "exec-task-";

    private static final int FAMILY_WIDTH = 32;
    private static final int PATH_WIDTH = 256;
    private static final int REASON_WIDTH = 32;

    private static final String INSERT_SQL = """
            INSERT INTO tp_doc_extract_fidelity
                    (ref_id, run_id, task_type, ref_case_id, probe_task_id,
                     probe_family, probe_path, probe_target, probe_seq,
                     probe_applied, probe_killed, probe_reason)
            VALUES (:refId, :runId, :taskType, :refCaseId, :probeTaskId,
                    :probeFamily, :probePath, :probeTarget, :probeSeq,
                    :probeApplied, :probeKilled, :probeReason)
            """;

    private final ObjectMapper objectMapper;
    private final NamedParameterJdbcTemplate namedJdbcTemplate;

    public AssertionValidityProbeLedgerWriteback(ObjectMapper objectMapper,
                                                 NamedParameterJdbcTemplate namedJdbcTemplate) {
        this.objectMapper = objectMapper;
        this.namedJdbcTemplate = namedJdbcTemplate;
    }

    /** Result-relay tail hook: see class contract. Never throws. */
    public void onResultSubmitted(ExecTaskInfo task, ExecResultInput input) {
        // Functional runs (1) and api-test replays (4) carry this plane;
        // perf/app/tool relays never do.
        if (task.taskType() != 1 && task.taskType() != 4) {
            return;
        }
        // Trailing-key precedent: absent key = legacy relay, zero drift.
        if (input.perturbNotes() == null) {
            return;
        }
        try {
            write(task, input);
        } catch (RuntimeException hookFailure) {
            log.warn("assertion-validity probe writeback skipped for task {}: {}",
                    task.id(), hookFailure.toString());
        }
    }

    private void write(ExecTaskInfo task, ExecResultInput input) {
        List<Map<String, Object>> notes = objectMapper.convertValue(
                input.perturbNotes(), new TypeReference<List<Map<String, Object>>>() { });
        if (notes == null || notes.isEmpty()) {
            return;
        }
        boolean flipped = "fail".equals(input.result());
        String runId = RUN_ID_PREFIX + task.id();
        for (int seq = 0; seq < notes.size(); seq++) {
            Map<String, Object> note = notes.get(seq);
            if (note == null) {
                continue;
            }
            boolean applied = Boolean.TRUE.equals(note.get("applied"));
            namedJdbcTemplate.update(INSERT_SQL, new MapSqlParameterSource()
                    .addValue("refId", task.caseId())
                    .addValue("runId", runId)
                    .addValue("taskType", TASK_TYPE)
                    .addValue("refCaseId", task.caseId())
                    .addValue("probeTaskId", task.id())
                    .addValue("probeFamily", clamp(asText(note.get("family")), FAMILY_WIDTH))
                    .addValue("probePath", clamp(asText(note.get("path")), PATH_WIDTH))
                    .addValue("probeTarget", note.get("target") instanceof Number n ? n.intValue() : null)
                    .addValue("probeSeq", seq)
                    .addValue("probeApplied", applied ? 1 : 0)
                    .addValue("probeKilled", applied ? (flipped ? 1 : 0) : null)
                    .addValue("probeReason", applied ? null
                            : clamp(asText(note.get("reason")), REASON_WIDTH)));
        }
    }

    private static String asText(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static String clamp(String value, int width) {
        if (value == null || value.length() <= width) {
            return value;
        }
        return value.substring(0, width);
    }
}
