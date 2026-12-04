package com.sixbean.testpike.core.apitest.domain.component;

import com.sixbean.testpike.core.sched.domain.component.JobRunner;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Scheduling shell of the collection-run resume scan: the business part
 * ({@link ApiRunSetStallResumer}) stays unconditional so every test context can
 * inject it; only this shell carries the switch, the cron and the single-runner
 * lock, exactly like the heartbeat shell of the same module.
 */
@Component
@ConditionalOnProperty(name = "testpike.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class ApiRunSetResumeScheduler {

    private static final Logger log = LoggerFactory.getLogger(ApiRunSetResumeScheduler.class);

    private final ApiRunSetStallResumer resumer;
    private final JobRunner jobRunner;

    public ApiRunSetResumeScheduler(ApiRunSetStallResumer resumer, JobRunner jobRunner) {
        this.resumer = resumer;
        this.jobRunner = jobRunner;
    }

    @SchedulerLock(name = "apiRunSetResumeRound", lockAtMostFor = "PT1M")
    @Scheduled(cron = "${testpike.apitest.run-resume-cron:0/30 * * * * *}")
    public void resumeRound() {
        try {
            resumer.resumeClearableStalls();
        } catch (Exception e) {
            log.warn("Collection run resume round failed, retried next round, idempotent: {}", e.getMessage());
            jobRunner.alert("apiRunSetResumeRound", e);
        }
    }
}
