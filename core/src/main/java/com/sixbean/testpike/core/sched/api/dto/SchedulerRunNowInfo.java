package com.sixbean.testpike.core.sched.api.dto;

/**
 * Structured outcome of a manual run-now call. state is EXECUTED or NOT_DUE
 * (a lock-skipped or failed dispatch is refused with the matching
 * scheduler.run_now.* message key instead of a success body); detail carries
 * the job-reported evidence (round counts on success, the cadence stop reason
 * when the job declined to fire).
 */
public record SchedulerRunNowInfo(String jobName, String state, String detail) {
}
