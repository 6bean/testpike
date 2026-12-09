package com.sixbean.testpike.core.sched.domain.service;

/**
 * What one run-now dispatch actually achieved, as reported by the job behind
 * the door. States: EXECUTED (the body ran), NOT_DUE (the body ran but the
 * job's own cadence anchor declined to fire a round - detail carries the stop
 * reason) and FAILED (the body ran and threw). A null result at the door means
 * the locked call was skipped because ShedLock would not hand out the lock.
 */
public record SchedulerRunOutcome(String state, String detail) {

    public static final String EXECUTED = "EXECUTED";
    public static final String NOT_DUE = "NOT_DUE";
    public static final String FAILED = "FAILED";

    public static SchedulerRunOutcome executed(String detail) {
        return new SchedulerRunOutcome(EXECUTED, detail);
    }

    public static SchedulerRunOutcome executed() {
        return new SchedulerRunOutcome(EXECUTED, null);
    }

    public static SchedulerRunOutcome notDue(String stopReason) {
        return new SchedulerRunOutcome(NOT_DUE, stopReason);
    }

    public static SchedulerRunOutcome failed(String reason) {
        return new SchedulerRunOutcome(FAILED, reason);
    }
}
