package com.sixbean.testpike.core.reportcenter.domain.service;

import com.sixbean.testpike.core.CoreApplication;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Live-scale timing gate for the batched report sweep.
 *
 * <p>Before the batching work one weekly sweep over the observed production shape
 * (about 3300 active projects) cost roughly 92 seconds, because every project
 * drove its own caliber statements, its own upsert and its own digest lookups.
 * This gate seeds the slot database up to that project count, runs one real
 * weekly sweep through the scheduled entry point and asserts the wall time stays
 * inside the budget key {@code TP_REPORT_SWEEP_TARGET_MS} (30000 ms by default),
 * then removes every fixture row it created.
 *
 * <p>The seeded projects carry a creator on purpose: the digest fan-out is part of
 * the sweep cost, so an empty recipient set would report a misleadingly fast sweep.
 */
@SpringBootTest(classes = CoreApplication.class)
class ReportSweepScaleTimingTest {

    /** Active-project count of the production-shaped sweep measured before batching. */
    private static final int OBSERVED_SWEEP_SCALE = 3288;

    private static final String TARGET_ENV_KEY = "TP_REPORT_SWEEP_TARGET_MS";
    private static final long DEFAULT_TARGET_MS = 30_000L;

    /** Id range reserved for this fixture; live ids are far below it and are never touched. */
    private static final long FIXTURE_ID_BASE = 910_000_000L;
    /** tp_project.code is varchar(20): the prefix plus a 9-digit id must fit inside it. */
    private static final String FIXTURE_CODE_PREFIX = "st-";
    private static final long FIXTURE_CREATOR_ID = 1L;

    @Autowired
    private ReportGenerateService reportGenerateService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void weeklySweepAtProductionProjectScaleStaysInsideTheBudget() {
        int seeded = seedActiveProjectsUpTo(OBSERVED_SWEEP_SCALE);
        int activeCount = activeProjectCount();
        long targetMs = targetMs();

        long startedAt = System.nanoTime();
        int rows = reportGenerateService.runWeekly();
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt);

        System.out.println("SWEEP_SCALE_TIMING activeProjects=" + activeCount
                + " seededFixtureProjects=" + seeded
                + " sweepRows=" + rows
                + " elapsedMs=" + elapsedMs
                + " targetMs=" + targetMs
                + " msPerProject=" + (activeCount == 0 ? 0 : elapsedMs / activeCount));

        assertTrue(activeCount >= OBSERVED_SWEEP_SCALE,
                "the sweep must be measured at the recorded production scale, active projects=" + activeCount);
        // A disabled weekly switch returns zero rows without doing any work, which would
        // make the timing assertion trivially green; the row count pins the real sweep.
        assertEquals(activeCount + 1, rows,
                "one snapshot row per active project plus the global row");
        assertTrue(elapsedMs < targetMs,
                "weekly sweep over " + activeCount + " projects took " + elapsedMs
                        + " ms, budget is " + targetMs + " ms");
    }

    @AfterEach
    void removeFixtureRows() {
        long highestFixtureId = highestUsedFixtureId();
        if (highestFixtureId < FIXTURE_ID_BASE) {
            return;
        }
        jdbcTemplate.update("DELETE FROM tp_notification WHERE project_id > ? AND project_id <= ?",
                FIXTURE_ID_BASE, highestFixtureId);
        jdbcTemplate.update("DELETE FROM tp_report WHERE scope_type = 1 AND scope_id > ? AND scope_id <= ?",
                FIXTURE_ID_BASE, highestFixtureId);
        int removed = jdbcTemplate.update("DELETE FROM tp_project WHERE id > ? AND id <= ?",
                FIXTURE_ID_BASE, highestFixtureId);
        System.out.println("SWEEP_SCALE_CLEANUP fixtureProjectsRemoved=" + removed);
    }

    /** Inserts the missing projects so the active set reaches the required scale. */
    private int seedActiveProjectsUpTo(int requiredActive) {
        int existing = activeProjectCount();
        int missing = requiredActive - existing;
        if (missing <= 0) {
            return 0;
        }
        // One set-based statement: inserting row by row would add thousands of round
        // trips to the wall time that is supposed to measure the sweep itself.
        // tp_project.id is GENERATED ALWAYS, so the reserved ids need OVERRIDING SYSTEM
        // VALUE; that form does not advance the identity sequence either.
        jdbcTemplate.update("INSERT INTO tp_project (id, name, code, status, created_by, created_at, updated_at)"
                        + " OVERRIDING SYSTEM VALUE"
                        + " SELECT g, 'scale timing project ' || g, ? || g, 1, ?, now(), now()"
                        + " FROM generate_series(?, ?) AS g(id)",
                FIXTURE_CODE_PREFIX, FIXTURE_CREATOR_ID, FIXTURE_ID_BASE + 1, FIXTURE_ID_BASE + missing);
        return missing;
    }

    private int activeProjectCount() {
        Integer count = jdbcTemplate.queryForObject("SELECT count(*) FROM tp_project WHERE status = 1",
                Integer.class);
        return count == null ? 0 : count;
    }

    private long highestUsedFixtureId() {
        Long max = jdbcTemplate.queryForObject(
                "SELECT coalesce(max(id), 0) FROM tp_project WHERE id > " + FIXTURE_ID_BASE, Long.class);
        return max == null ? 0L : max;
    }

    /** Budget override for slower hardware; read from the environment, never hard-coded in callers. */
    private long targetMs() {
        String raw = System.getenv(TARGET_ENV_KEY);
        if (raw == null || raw.isBlank()) {
            return DEFAULT_TARGET_MS;
        }
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException e) {
            throw new IllegalStateException(TARGET_ENV_KEY + " must be a number of milliseconds, got " + raw, e);
        }
    }
}
