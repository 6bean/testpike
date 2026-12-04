package com.sixbean.testpike.core.linkage.domain.component;

import com.sixbean.testpike.core.sched.domain.component.JobRunner;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Daily backstop sweep of orphaned pending impact rows (upstream object
 * deleted through any path — service, project cascade, direct SQL). The
 * synchronous delete-path hooks cover the main services; this job covers
 * every future deletion entry point so a stale ledger row can never live
 * longer than one day. The sweeper body is idempotent, so overlapping with
 * the hooks or a manual run is safe (RetentionCleanupScheduler shape:
 * business body lives unconditionally in LinkageImpactOrphanSweeper, this
 * class only carries the schedule wiring).
 */
@Component
@ConditionalOnProperty(name = "testpike.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class LinkageImpactSweepJob {

    private static final Logger log = LoggerFactory.getLogger(LinkageImpactSweepJob.class);

    /** Scheduler lock name; must stay identical to the catalog/registry key. */
    public static final String JOB_NAME = "linkageImpactOrphanSweepDaily";

    private final LinkageImpactOrphanSweeper sweeper;
    private final JobRunner jobRunner;

    public LinkageImpactSweepJob(LinkageImpactOrphanSweeper sweeper, JobRunner jobRunner) {
        this.sweeper = sweeper;
        this.jobRunner = jobRunner;
    }

    /** Nightly orphan sweep; clear of reconcile 03:45 / retention 03:30 slots. */
    @SchedulerLock(name = JOB_NAME, lockAtMostFor = "PT15M", lockAtLeastFor = "PT5S")
    @Scheduled(cron = "${testpike.linkage.impact-sweep-cron:0 55 3 * * *}")
    public void sweepDaily() {
        try {
            int swept = sweeper.sweepAll();
            if (swept == 0) {
                log.info("linkage impact daily sweep: no orphan pending rows found");
            }
        } catch (Exception e) {
            log.warn("linkage impact daily sweep failed (idempotent body, next round retries): {}",
                    e.getMessage());
            jobRunner.alert(JOB_NAME, e);
        }
    }
}
