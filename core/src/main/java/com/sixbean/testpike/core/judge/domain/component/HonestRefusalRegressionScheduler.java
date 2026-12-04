package com.sixbean.testpike.core.judge.domain.component;

import com.sixbean.testpike.core.judge.domain.component.HonestRefusalRegressionRunner.RoundOutcome;
import com.sixbean.testpike.core.sched.domain.component.JobRunner;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Scheduling shell for the honest-refusal regression round.
 *
 * <p>Same shape as the LoginStateKeepAliveScheduler precedent: the cron gate
 * lives HERE (never on the injected business bean), errors are caught at the
 * shell edge and routed through JobRunner.alert, and @SchedulerLock keeps
 * multi-instance deployments single-runner. The fixed-delay tick is only a
 * pacing resolution knob - the runner's own due check against the hot-update
 * cadence key (ai.chat.honest-regression.interval-minutes) decides when a
 * round actually fires, so lowering the tick rate never makes rounds run more
 * often than the cadence allows.
 *
 * <p>lockAtMostFor must stay above the default whole-round budget key
 * (ai.chat.honest-regression.run-budget-seconds) plus one sample's wait tail,
 * so a live long round never loses its lock mid-flight on a slow node.
 */
@Component
@ConditionalOnProperty(name = "testpike.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class HonestRefusalRegressionScheduler {

    private static final Logger log = LoggerFactory.getLogger(HonestRefusalRegressionScheduler.class);

    /** Scheduler lock name; identical to the run-now registry and catalog key. */
    public static final String JOB_NAME = "honestRefusalRegression";

    private final HonestRefusalRegressionRunner runner;
    private final JobRunner jobRunner;

    public HonestRefusalRegressionScheduler(HonestRefusalRegressionRunner runner, JobRunner jobRunner) {
        this.runner = runner;
        this.jobRunner = jobRunner;
    }

    /** Minute-resolution due scan; the runner's cadence anchor decides the actual firings. */
    @SchedulerLock(name = "honestRefusalRegression", lockAtMostFor = "PT35M", lockAtLeastFor = "PT30S")
    @Scheduled(fixedDelayString = "${testpike.judge.honest-refusal-tick-ms:60000}")
    public void tick() {
        try {
            RoundOutcome outcome = runner.runRound();
            if (outcome.started()) {
                log.info("honest-refusal regression round: judged={} violations={} skipped={} "
                                + "channelFailures={} ({})",
                        outcome.judged(), outcome.violations(), outcome.skipped(),
                        outcome.channelFailures(), outcome.stopReason());
            }
        } catch (Exception e) {
            log.warn("honest-refusal regression round failed (retried automatically next due tick): {}",
                    e.getMessage());
            jobRunner.alert(JOB_NAME, e);
        }
    }
}
