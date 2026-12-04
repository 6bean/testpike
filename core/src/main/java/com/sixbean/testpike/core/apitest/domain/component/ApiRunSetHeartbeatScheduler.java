package com.sixbean.testpike.core.apitest.domain.component;

import com.sixbean.testpike.core.sched.domain.component.JobRunner;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Scheduling shell of the collection-run heartbeat: the business part
 * ({@link ApiRunSetHeartbeatPublisher}) stays unconditional so every test
 * context can inject it; only this shell carries the switch, the cron and the
 * single-runner lock, exactly like the other schedulers of the module.
 */
@Component
@ConditionalOnProperty(name = "testpike.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class ApiRunSetHeartbeatScheduler {

    private static final Logger log = LoggerFactory.getLogger(ApiRunSetHeartbeatScheduler.class);

    private final ApiRunSetHeartbeatPublisher publisher;
    private final JobRunner jobRunner;

    public ApiRunSetHeartbeatScheduler(ApiRunSetHeartbeatPublisher publisher, JobRunner jobRunner) {
        this.publisher = publisher;
        this.jobRunner = jobRunner;
    }

    @SchedulerLock(name = "apiRunSetHeartbeatRound", lockAtMostFor = "PT1M")
    @Scheduled(cron = "${testpike.apitest.run-heartbeat-cron:0/5 * * * * *}")
    public void heartbeatRound() {
        try {
            publisher.publishDueHeartbeats(Instant.now());
        } catch (Exception e) {
            log.warn("Collection run heartbeat round failed, retried next round, idempotent: {}", e.getMessage());
            jobRunner.alert("apiRunSetHeartbeatRound", e);
        }
    }
}
