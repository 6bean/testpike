package com.sixbean.testpike.core.executor.domain.component;

import com.sixbean.testpike.core.batch.domain.service.BatchService;
import com.sixbean.testpike.core.executor.domain.service.ExecTaskService;
import com.sixbean.testpike.core.sched.domain.component.JobRunner;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "testpike.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class TimeoutWatchdogScheduler {

    private static final Logger log = LoggerFactory.getLogger(TimeoutWatchdogScheduler.class);

    private final ExecTaskService execTaskService;

    private final JobRunner jobRunner;
    private final BatchService batchService;

    public TimeoutWatchdogScheduler(ExecTaskService execTaskService, BatchService batchService, JobRunner jobRunner) {
        this.execTaskService = execTaskService;
        this.batchService = batchService;
        this.jobRunner = jobRunner;
    }

    @SchedulerLock(name = "execTimeoutWatchdog", lockAtMostFor = "PT2M")
    @Scheduled(fixedDelay = 30_000)
    public void sweep() {
        try {
            int timedOut = execTaskService.sweepTimeoutTasks();
            if (timedOut > 0) {
                log.warn("single-task timeout scan: {} running executions marked timed-out and released", timedOut);
            }
        } catch (Exception e) {
            log.warn("single-task timeout scan failed: {}", e.getMessage());
            jobRunner.alert("execTimeoutWatchdog", e);
        }
        try {
            int cancelled = batchService.sweepWatchdogTimeoutBatches();
            if (cancelled > 0) {
                log.warn("batch watchdog: {} overdue batches cancelled (pending tasks marked and released from the queue)", cancelled);
            }
        } catch (Exception e) {
            log.warn("batch watchdog scan failed: {}", e.getMessage());
            jobRunner.alert("execTimeoutWatchdog", e);
        }
    }
}
