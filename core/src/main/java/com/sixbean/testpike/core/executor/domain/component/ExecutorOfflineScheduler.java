package com.sixbean.testpike.core.executor.domain.component;

import com.sixbean.testpike.core.executor.domain.service.ExecTaskService;
import com.sixbean.testpike.core.executor.domain.service.ExecutorService;
import com.sixbean.testpike.core.sched.domain.component.JobRunner;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "testpike.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class ExecutorOfflineScheduler {

    private static final Logger log = LoggerFactory.getLogger(ExecutorOfflineScheduler.class);

    private final ExecutorService executorService;

    private final JobRunner jobRunner;
    private final ExecTaskService execTaskService;

    public ExecutorOfflineScheduler(ExecutorService executorService, ExecTaskService execTaskService, JobRunner jobRunner) {
        this.executorService = executorService;
        this.execTaskService = execTaskService;
        this.jobRunner = jobRunner;
    }

    @SchedulerLock(name = "executorOfflineSweep", lockAtMostFor = "PT1M")
    @Scheduled(fixedDelay = 15_000)
    public void sweepOffline() {
        try {
            int offline = executorService.detectOfflineAndNotify();
            if (offline > 0) {
                log.warn("Executor offline detection: {} executors exceeded heartbeat timeout, marked offline and admins notified", offline);
            }
            int redistributed = execTaskService.redistributeTasksOfOfflineExecutors();
            if (redistributed > 0) {
                log.warn("Orphaned task redistribution: {} running tasks on offline executors returned to the pending queue", redistributed);
            }
        } catch (Exception e) {
            log.warn("Executor offline detection failed: {}", e.getMessage());
            jobRunner.alert("executorOfflineSweep", e);
        }
    }
}
