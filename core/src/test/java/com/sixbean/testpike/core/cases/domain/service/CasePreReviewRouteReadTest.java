package com.sixbean.testpike.core.cases.domain.service;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.cases.api.dto.CaseInfo;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Intake pre-review route read contract (read side of the judge pre-review loop).
 * <p>Why this gate exists: the review queue highlights priority-human-review
 * rows from the single row-class rule the case list already ships, and that
 * rule consumes the route column the intake hook writes (V706). If the list
 * projection drops the column the frontend can never join the red bar, so a
 * second derivation would be invented somewhere else — exactly what the
 * no-second-source rule forbids. This test plants fixture rows with every
 * route value and asserts the service read side carries each one verbatim.
 * <p>Bidirectional fixture: an unrouted legacy-shaped row (column default 0)
 * and routed rows (1 normal queue, 2 priority manual) all project correctly;
 * the fixture is rolled back, so factory baseline rows stay untouched (R37).
 */
@SpringBootTest(classes = CoreApplication.class)
class CasePreReviewRouteReadTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private CaseService caseService;

    @Test
    @Transactional
    void listProjectionCarriesTheIntakePreReviewRoute() {
        Long projectId = jdbcTemplate.queryForObject(
                "select min(project_id) from tp_test_case", Long.class);
        assertNotNull(projectId, "factory baseline must carry at least one case row");
        long baseId = 960_000_010L;
        Integer[] routes = {0, 1, 2};
        for (int i = 0; i < routes.length; i++) {
            jdbcTemplate.update(
                    "INSERT INTO tp_test_case (id, case_no, project_id, title, priority, status, "
                            + "deleted, source, source_ref, evidence_grade, pre_review_route, "
                            + "created_at, updated_at) "
                            + "OVERRIDING SYSTEM VALUE VALUES (?, ?, ?, ?, 1, 1, 0, 1, ?, 0, ?, now(), now())",
                    baseId + i, "PRR-" + (baseId + i), projectId,
                    "pre-review route fixture " + i, "prr-fixture-" + i, routes[i]);
        }

        List<CaseInfo> rows = caseService.listByIds(List.of(baseId, baseId + 1, baseId + 2));
        assertEquals(3, rows.size(), "all three fixture rows must project");
        for (CaseInfo row : rows) {
            int index = (int) (row.id() - baseId);
            assertEquals(routes[index], row.preReviewRoute(),
                    "list read side must carry route " + routes[index]
                            + " for fixture row " + index + " (no second derivation)");
        }
    }
}
