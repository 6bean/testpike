package com.sixbean.testpike.core.cost.domain.component;

import com.sixbean.testpike.core.cost.domain.service.CostService;
import com.sixbean.testpike.core.sched.domain.component.JobRunner;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "testpike.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class CostOverrideExpireScheduler {

    private static final Logger log = LoggerFactory.getLogger(CostOverrideExpireScheduler.class);

    private final CostService costService;

    private final JobRunner jobRunner;

    public CostOverrideExpireScheduler(CostService costService, JobRunner jobRunner) {
        this.costService = costService;
        this.jobRunner = jobRunner;
    }

    
    @SchedulerLock(name = "costOverrideExpire", lockAtMostFor = "PT50M")
    @Scheduled(cron = "${testpike.cost.override-expire-cron:0 50 * * * *}")
    public void cleanExpiredOverrides() {
        try {
            int cleared = costService.clearExpiredOverrides();
            if (cleared > 0) {
                log.info("expired circuit-breaker overrides cleaned: {} rows re-armed and recorded", cleared);
            }
        } catch (Exception e) {
            log.warn("override expiry cleanup failed (retried automatically next round, idempotent): {}", e.getMessage());
            jobRunner.alert("costOverrideExpire", e);
        }
    }
}
