package com.sixbean.testpike.core.report.domain.component;

import com.sixbean.testpike.core.apiaccess.domain.component.RowIdValues;
import com.sixbean.testpike.core.apiaccess.domain.component.RowProjectLookup;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * Report family bridge from a governed read row to the visibility tier its page applies.
 *
 * <p>The report-center detail page guards reads in two tiers (the admin service calls
 * assertCanViewRow): a project-scope row requires the operator to be a member of its project,
 * while global-scope and program-scope rows are administrator-only. This bridge reproduces
 * exactly that split from the two isolation columns — project rows resolve to their owning
 * project, administrator-only rows return the shared {@code ADMIN_ONLY_ROW} sentinel, and a
 * missing or unknown-shape row resolves to nothing so the door fails closed. One SQL by row
 * id, no detail assembly, no second ownership rule.
 */
@Component
public class ReportRowProjectLookup implements RowProjectLookup {

    private static final int SCOPE_PROJECT = 1;
    private static final int SCOPE_GLOBAL = 2;
    private static final int SCOPE_PROGRAM = 3;

    private static final String SELECT_SCOPE_OF_REPORT =
            "SELECT scope_type, scope_id FROM tp_report WHERE id = :id";

    private final NamedParameterJdbcTemplate jdbcTemplate;

    public ReportRowProjectLookup(NamedParameterJdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public String entity() {
        return "report";
    }

    @Override
    public List<Long> ownerProjectIds(Object rowIdValue) {
        Long reportId = RowIdValues.longOrNull(rowIdValue);
        if (reportId == null) {
            return null;
        }
        List<long[]> scopes = jdbcTemplate.query(SELECT_SCOPE_OF_REPORT,
                Map.of("id", reportId),
                (rs, rowNum) -> new long[] {
                        rs.getInt("scope_type"),
                        rs.getObject("scope_id") == null ? 0L : rs.getLong("scope_id")
                });
        if (scopes.isEmpty()) {
            return null;
        }
        long[] scope = scopes.get(0);
        if (scope[0] == SCOPE_GLOBAL || scope[0] == SCOPE_PROGRAM) {
            return ADMIN_ONLY_ROW;
        }
        if (scope[0] == SCOPE_PROJECT && scope[1] > 0L) {
            return List.of(scope[1]);
        }
        return null;
    }
}
