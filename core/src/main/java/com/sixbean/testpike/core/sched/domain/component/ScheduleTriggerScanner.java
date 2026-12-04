package com.sixbean.testpike.core.sched.domain.component;

import com.sixbean.testpike.core.sched.domain.service.ScheduleFireService;
import com.sixbean.testpike.core.sched.domain.component.JobRunner;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;


@Component
@ConditionalOnProperty(name = "testpike.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class ScheduleTriggerScanner {

    private static final Logger log = LoggerFactory.getLogger(ScheduleTriggerScanner.class);

    private final ScheduleFireService scheduleFireService;

    private final JobRunner jobRunner;

    public ScheduleTriggerScanner(ScheduleFireService scheduleFireService, JobRunner jobRunner) {
        this.scheduleFireService = scheduleFireService;
        this.jobRunner = jobRunner;
    }

    
    @SchedulerLock(name = "scheduleTriggerScan", lockAtMostFor = "PT55S")
    @Scheduled(cron = "${testpike.schedule.scan-cron:0 * * * * *}")
    public void scanMinute() {
        try {
            int fired = scheduleFireService.scanAndFire(Instant.now());
            if (fired > 0) {
                log.info("Scheduled dispatch fired {} batch sources this round (regression plans / template reuse, see trigger record list)", fired);
            }
        } catch (Exception e) {
            log.warn("Scheduled dispatch scan failed, auto retry next round, trigger records are idempotent: {}", e.getMessage());
            jobRunner.alert("scheduleTriggerScan", e);
        }
    }
}
