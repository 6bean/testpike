package com.sixbean.testpike.core.sched.domain.component;

import org.slf4j.Logger;

import java.util.function.IntSupplier;

/**
 * Guard shape shared by the periodic stall sweeps.
 * <p>Every sweep cron does the same three things around its business entry:
 * run one reclaim round, log only when rows actually moved, and on failure
 * fold the exception into a WARN plus {@link JobRunner#alert} so the schedule
 * health card shows the reason while the next round retries idempotently.
 * The shape lives here once so a new sweeper never rewrites (or drifts from)
 * the failure posture.
 */
public final class SweepGuard {

    private SweepGuard() {
    }

    /**
     * Run one reclaim round under the shared catch posture.
     *
     * @param log       caller's logger (the sweep class owns the log name)
     * @param jobLabel  human-readable sweep name used in both log lines
     * @param lockName  scheduler lock name reported to the failure alert
     * @param runner    failure alert door of the schedule health card
     * @param body      the business entry (returns rows settled this round)
     * @return settled count, or 0 when the round failed
     */
    public static int guarded(Logger log, String jobLabel, String lockName,
                              JobRunner runner, IntSupplier body) {
        try {
            int settled = body.getAsInt();
            if (settled > 0) {
                log.info("{}: {} row(s) reclaimed this round", jobLabel, settled);
            }
            return settled;
        } catch (Exception e) {
            log.warn("{} failed (auto-retried next round, idempotent): {}",
                    jobLabel, e.getMessage());
            runner.alert(lockName, e);
            return 0;
        }
    }
}
