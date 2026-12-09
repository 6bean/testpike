package com.sixbean.testpike.admin.sched.api.dto;


/**
 * Run-now outcome surfaced to the scheduling console: state is EXECUTED or
 * NOT_DUE (a lock-skipped or failed dispatch arrives as a refusal with the
 * matching scheduler.run_now.* dictionary key); detail quotes the job's own
 * round accounting or cadence stop reason.
 */
public record SchedulerRunNowView(String jobName, String state, String detail) {

    public static final String STATE_EXECUTED = "EXECUTED";
}
