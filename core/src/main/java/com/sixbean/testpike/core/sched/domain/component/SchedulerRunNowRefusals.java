package com.sixbean.testpike.core.sched.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for the run-now door of the scheduling health
 * card: an empty job name, an unknown job name and a job that failed while
 * running on demand.
 *
 * <p>Every sentence quotes the on-screen entry that repairs it and states the
 * next step. Each refusal carries its stable dictionary key plus positional
 * values; the English sentence stays as the fallback for clients that cannot
 * render the key.
 */
public final class SchedulerRunNowRefusals {

    private SchedulerRunNowRefusals() {
    }

    public static ServiceException jobNameRequired() {
        String message = "Job name is required - click \"Run now\" on the \"Scheduling health\" card and"
                + " select the job in the \"Run scheduled job now\" dialog";
        return new ServiceException(message)
                .withMessageKey("scheduler.run_now.name_required");
    }

    public static ServiceException unknownJob(String jobName, Object availableJobs) {
        String message = "Unknown scheduled job: " + jobName + " - select one of the available jobs ("
                + availableJobs + ") in the \"Run scheduled job now\" dialog on the \"Scheduling health\" card";
        return new ServiceException(message)
                .withMessageKey("scheduler.run_now.unknown_job", jobName, String.valueOf(availableJobs));
    }

    /**
     * The periodic execution still holds the job's ShedLock row, so a manual
     * call would be skipped without ever entering the job body. Naming the
     * expiry turns the silent no-op into an honest refusal with a retry point.
     */
    public static ServiceException lockHeld(String jobName, Object lockUntil) {
        String message = "Scheduled job " + jobName + " was not run: the periodic execution still holds"
                + " its lock until " + lockUntil + " - click \"Run now\" on the \"Scheduling health\""
                + " card again after the lock expires; the current lock window is visible in the"
                + " \"Locked until\" column of that card";
        return new ServiceException(message)
                .withMessageKey("scheduler.run_now.lock_held", jobName, String.valueOf(lockUntil));
    }

    public static ServiceException runFailed(String jobName, String reason) {
        String message = "Scheduled job " + jobName + " failed to run manually: " + reason + " - click"
                + " \"Run now\" on the \"Scheduling health\" card to retry later; the failure reason is"
                + " recorded in the \"Audit log\"";
        return new ServiceException(message)
                .withMessageKey("scheduler.run_now.failed", jobName, reason);
    }
}
