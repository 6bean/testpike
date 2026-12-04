package com.sixbean.testpike.core.executor.domain.service.impl;

import com.sixbean.testpike.core.executor.api.dto.AssertPerturbSummary;
import com.sixbean.testpike.core.executor.domain.service.AssertionValidityQueryService;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Aggregates the assertion-validity probe face of the shared fidelity
 * ledger (V716 typed columns, task_type = assert-perturb) per case.
 * <p>Single SQL on purpose: counts settle server-side so the case detail
 * and the coverage matrix consume the same numbers from the same seam
 * (no second derivation anywhere downstream). The task_type predicate and
 * the ref_case_id anchor keep the aggregation isolated from the
 * doc-extract/spec-extract/qa-gen planes that share the table.
 */
@Service
public class AssertionValidityQueryServiceImpl implements AssertionValidityQueryService {

    private static final String SUMMARY_SQL = """
            SELECT ref_case_id AS case_id,
                   COUNT(*) FILTER (WHERE probe_applied = 1) AS applied,
                   COUNT(*) FILTER (WHERE probe_killed = 1) AS killed,
                   COUNT(*) FILTER (WHERE probe_killed = 0) AS invalid
            FROM tp_doc_extract_fidelity
            WHERE task_type = 'assert-perturb'
              AND ref_case_id IN (:caseIds)
            GROUP BY ref_case_id
            """;

    private final NamedParameterJdbcTemplate namedJdbcTemplate;

    public AssertionValidityQueryServiceImpl(NamedParameterJdbcTemplate namedJdbcTemplate) {
        this.namedJdbcTemplate = namedJdbcTemplate;
    }

    @Override
    public List<AssertPerturbSummary> summariesByCaseIds(List<Long> caseIds) {
        if (caseIds == null || caseIds.isEmpty()) {
            return List.of();
        }
        return namedJdbcTemplate.query(SUMMARY_SQL,
                new MapSqlParameterSource("caseIds", caseIds),
                (rs, rowNum) -> new AssertPerturbSummary(
                        rs.getLong("case_id"),
                        rs.getInt("applied"),
                        rs.getInt("killed"),
                        rs.getInt("invalid")));
    }
}
