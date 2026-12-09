package com.sixbean.testpike.core.reportcenter.domain.service;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.support.SharedDbFixtureSweep;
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

        reportFloor = SharedDbFixtureSweep.maxId(jdbcTemplate, "tp_report");
        notificationFloor = SharedDbFixtureSweep.maxId(jdbcTemplate, "tp_notification");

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

    /** Highest id this test actually inserted; cleanup never reaches past it. */
    private long seededThroughId = FIXTURE_ID_BASE;
    /** Watermarks taken before the sweep: every row above them belongs to this run. */
    private long reportFloor = -1;
    private long notificationFloor = -1;

    @AfterEach
    void removeFixtureRows() {
        // The sweep writes one report row per active project and the digest fan-out
        // writes notifications, both for shipped projects as well; a watermark taken
        // before the sweep removes exactly this run's rows and leaves the corpus rows.
        if (reportFloor >= 0) {
            SharedDbFixtureSweep.deleteSince(jdbcTemplate, "tp_report", reportFloor);
        }
        if (notificationFloor >= 0) {
            SharedDbFixtureSweep.deleteSince(jdbcTemplate, "tp_notification", notificationFloor);
        }
        if (seededThroughId <= FIXTURE_ID_BASE) {
            return;
        }
        // Exact range only: the fixture rows are FIXTURE_ID_BASE+1 .. seededThroughId.
        // A "delete everything above the base" sweep also matched shipped corpus rows
        // and rows other suites created in the high id band, which aborted on their
        // membership rows and would have destroyed baseline data (R37/R93).
        long from = FIXTURE_ID_BASE + 1;
        jdbcTemplate.update("DELETE FROM tp_user_project WHERE project_id >= ? AND project_id <= ?",
                from, seededThroughId);
        int removed = jdbcTemplate.update("DELETE FROM tp_project WHERE id >= ? AND id <= ?",
                from, seededThroughId);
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
        seededThroughId = FIXTURE_ID_BASE + missing;
        return missing;
    }

    private int activeProjectCount() {
        Integer count = jdbcTemplate.queryForObject("SELECT count(*) FROM tp_project WHERE status = 1",
                Integer.class);
        return count == null ? 0 : count;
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
