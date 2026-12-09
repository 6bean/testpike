package com.sixbean.testpike.core.sched.domain.component;

import org.junit.jupiter.api.Test;

import static com.sixbean.testpike.core.common.domain.component.RefusalAssertions.assertKey;

/**
 * Key-anchor contract for the scheduling run-now refusals: an empty job name, an
 * unknown job name and a job that failed on demand each carry a stable
 * dictionary key plus the offending values, while the English fallback sentence
 * still names them.
 */
class SchedulerRunNowRefusalsTest {

    @Test
    void jobNameRequiredCarriesTheKey() {
        assertKey(SchedulerRunNowRefusals.jobNameRequired(), "scheduler.run_now.name_required");
    }

    @Test
    void unknownJobCarriesTheNameAndTheChoices() {
        assertKey(SchedulerRunNowRefusals.unknownJob("dailyDigestScan", "usageCalibrationRefresh, health"),
                "scheduler.run_now.unknown_job", "dailyDigestScan",
                "usageCalibrationRefresh, health");
    }

    @Test
    void lockHeldCarriesTheNameAndTheLockExpiry() {
        assertKey(SchedulerRunNowRefusals.lockHeld("honestRefusalRegression", "2026-12-08 14:10:00"),
                "scheduler.run_now.lock_held", "honestRefusalRegression", "2026-12-08 14:10:00");
    }

    @Test
    void runFailedCarriesTheNameAndTheReason() {
        assertKey(SchedulerRunNowRefusals.runFailed("dailyDigestScan", "database unavailable"),
                "scheduler.run_now.failed", "dailyDigestScan", "database unavailable");
    }
}
