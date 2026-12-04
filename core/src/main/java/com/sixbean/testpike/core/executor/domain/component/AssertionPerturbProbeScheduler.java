package com.sixbean.testpike.core.executor.domain.component;

import com.sixbean.testpike.core.executor.api.dto.AssertionPerturbProbePlan;
import com.sixbean.testpike.core.sched.domain.component.JobRunner;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Assertion-validity mutation sweep scheduler — the trigger face of the
 * mutation channel. Mounting style follows the flaky-probe sweeper
 * precedent: the business planner stays an unconditional component, this
 * shell carries the scheduling master switch, a configurable cron and a
 * {@code @SchedulerLock} against overlapping instances (no new framework).
 * The exec.perturb.* hot keys are evaluated inside the planner every round,
 * so turning the channel off stops dispatch without a restart or cron edit.
 */
@Component
@ConditionalOnProperty(name = "testpike.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class AssertionPerturbProbeScheduler {

    private static final Logger log = LoggerFactory.getLogger(AssertionPerturbProbeScheduler.class);

    private final AssertionPerturbProbePlanner planner;
    private final JobRunner jobRunner;

    public AssertionPerturbProbeScheduler(AssertionPerturbProbePlanner planner, JobRunner jobRunner) {
        this.planner = planner;
        this.jobRunner = jobRunner;
    }

    /** Every 6 hours by default (second minute hour day month weekday). */
    @SchedulerLock(name = "assertionPerturbProbeSweep", lockAtMostFor = "PT30M")
    @Scheduled(cron = "${testpike.assert-perturb.probe-cron:0 30 */6 * * *}")
    public void sweep() {
        try {
            AssertionPerturbProbePlan plan = planner.sweepAllProjects();
            if (plan.planned() + plan.skipped() > 0) {
                log.info("Assertion-perturb sweep dispatched {} probe replay tasks, "
                        + "skipped {} rows (closed families, ceiling or dispatch refusals)",
                        plan.planned(), plan.skipped());
            }
        } catch (Exception e) {
            log.warn("Assertion-perturb sweep failed: {}", e.getMessage());
            jobRunner.alert("assertionPerturbProbeSweep", e);
        }
    }
}
