package com.sixbean.testpike.core.cases.domain.service;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.cases.api.dto.CaseInfo;
import com.sixbean.testpike.core.cases.api.dto.CaseQuery;
import com.sixbean.testpike.core.cases.domain.component.CaseOverdueFilter;
import com.sixbean.testpike.core.common.clientobject.PageResult;
import com.sixbean.testpike.core.config.domain.service.ConfigService;
import com.sixbean.testpike.core.project.api.dto.ProjectCreateInput;
import com.sixbean.testpike.core.project.domain.service.ProjectService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Row-level behaviour of the overdue list door: with overdueOnly enabled the
 * list must return exactly the assigned review-state rows whose assignment is
 * older than the configured review.timeout-hours cutoff - the same population
 * the dashboard badge counts. Runs on the real database, zero mocks.
 */
@SpringBootTest(classes = CoreApplication.class)
class CaseServiceOverdueListTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private CaseService caseService;

    @Autowired
    private ConfigService configService;

    @Autowired
    private ProjectService projectService;

    private final String suffix = UUID.randomUUID().toString().substring(0, 8);
    private long projectId;
    private final long owner = 1L;

    private void seedCase(String title, int status, int assignedHoursAgo) {
        Timestamp assignedAt = Timestamp.from(Instant.now().minus(Duration.ofHours(assignedHoursAgo)));
        jdbcTemplate.update(
                "INSERT INTO tp_test_case (case_no, project_id, title, priority, confidence, end_type,"
                        + " status, source, steps_text, deleted, created_by, assignee_id, assigned_at)"
                        + " VALUES (?, ?, ?, 1, 2, 'web', ?, 1, 'step', 0, ?, ?, ?)",
                "ODD-" + suffix + "-" + title, projectId, title, status, owner, owner, assignedAt);
    }

    private CaseQuery query(boolean overdueOnly) {
        return new CaseQuery(projectId, null, null, null, null, owner, null, null,
                null, null, 1, 100, null, 0L, null, null, null, overdueOnly);
    }

    private List<String> doorTitles(boolean overdueOnly) {
        PageResult<CaseInfo> page = caseService.list(query(overdueOnly), owner);
        return page.list().stream()
                .map(CaseInfo::title)
                .filter(t -> t.endsWith(suffix))
                .toList();
    }

    @Test
    void overdueOnlyReturnsStaleAssignedReviewRowsOnly() {
        projectId = projectService.create(owner,
                new ProjectCreateInput("oddoor-" + suffix, "odd" + suffix, "zh-CN", "P1", null));
        try {
            int hours = CaseOverdueFilter.resolveHours(configService);
            seedCase("stale-pending-" + suffix, 1, hours + 24);
            seedCase("fresh-pending-" + suffix, 2, Math.max(1, hours / 2));
            seedCase("stale-closed-" + suffix, 3, hours + 24);

            List<String> overdue = doorTitles(true);
            assertTrue(overdue.contains("stale-pending-" + suffix),
                    "stale review row missing from the door: " + overdue);
            assertFalse(overdue.contains("stale-closed-" + suffix),
                    "closed-status rows must stay out of the review-overdue door: " + overdue);

            long badge = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM tp_test_case tc WHERE tc.deleted = 0 AND tc.project_id = ?"
                            + " AND tc.status IN (1, 2) AND tc.assignee_id = ? AND tc.assigned_at IS NOT NULL"
                            + " AND tc.assigned_at <= now() - (? || ' hours')::interval",
                    Long.class, projectId, owner, String.valueOf(hours));
            long doorReviewRows = overdue.stream()
                    .filter(t -> t.startsWith("stale-pending-") || t.startsWith("fresh-pending-"))
                    .count();
            assertEquals(badge, doorReviewRows,
                    "door population for review statuses must equal the badge count: " + overdue);
        } finally {
            cleanup();
        }
    }

    @Test
    void withoutTheFlagTheDoorKeepsAllAssigneeRows() {
        projectId = projectService.create(owner,
                new ProjectCreateInput("odall-" + suffix, "oda" + suffix, "zh-CN", "P1", null));
        try {
            int hours = CaseOverdueFilter.resolveHours(configService);
            seedCase("stale-open-" + suffix, 1, hours + 24);
            seedCase("fresh-open-" + suffix, 1, Math.max(1, hours / 2));
            List<String> all = doorTitles(false);
            assertTrue(all.contains("stale-open-" + suffix) && all.contains("fresh-open-" + suffix),
                    "plain list must be untouched by the door: " + all);
        } finally {
            cleanup();
        }
    }

    private void cleanup() {
        jdbcTemplate.update("DELETE FROM tp_test_case WHERE case_no LIKE ?", "ODD-" + suffix + "-%");
        // projectService.create seeds the owner membership row; the project row
        // is protected by tp_user_project_project_id_fkey, so clear it first.
        jdbcTemplate.update("DELETE FROM tp_user_project WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM tp_project WHERE id = ?", projectId);
    }
}
