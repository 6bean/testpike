package com.sixbean.testpike.core.monitor.domain.component;

import com.sixbean.testpike.core.monitor.domain.service.MonitorEpisodeService;
import com.sixbean.testpike.core.monitor.domain.service.MonitorTargetService;
import com.sixbean.testpike.core.monitor.domain.component.MonitorConfigReader;
import com.sixbean.testpike.core.sched.domain.component.JobRunner;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;


@Component
@ConditionalOnProperty(name = "testpike.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class MonitorScanScheduler {

    private static final Logger log = LoggerFactory.getLogger(MonitorScanScheduler.class);

    private final MonitorTargetService monitorTargetService;
    private final MonitorEpisodeService monitorEpisodeService;
    private final MonitorConfigReader configReader;
    private final JobRunner jobRunner;

    public MonitorScanScheduler(MonitorTargetService monitorTargetService,
                                MonitorEpisodeService monitorEpisodeService,
                                MonitorConfigReader configReader, JobRunner jobRunner) {
        this.monitorTargetService = monitorTargetService;
        this.monitorEpisodeService = monitorEpisodeService;
        this.configReader = configReader;
        this.jobRunner = jobRunner;
    }

    
    @SchedulerLock(name = "monitorScan", lockAtMostFor = "PT2M", lockAtLeastFor = "PT10S")
    @Scheduled(cron = "${testpike.monitor.scan-cron:*/15 * * * * *}")
    public void scan() {
        monitorEpisodeService.markScanHeartbeat();
        try {
            int scanned = monitorTargetService.scanDueTargets();
            if (scanned > 0) {
                log.info("monitor probe: scanned {} due targets this round", scanned);
            }
        } catch (Exception e) {
            log.warn("monitor probe scan failed (auto retry next round): {}", e.getMessage());
            jobRunner.alert("monitorScan", e);
        }
    }

    
    @SchedulerLock(name = "monitorLostWatchdog", lockAtMostFor = "PT2M")
    @Scheduled(cron = "${testpike.monitor.lost-cron:0 * * * * *}")
    public void lostWatchdog() {
        try {
            int grace = configReader.intValue(MonitorConfigReader.KEY_SCAN_HEARTBEAT_SECONDS)
                    * configReader.intValue(MonitorConfigReader.KEY_STALL_MULTIPLIER);
            int sent = monitorEpisodeService.alertIfStalled(grace);
            if (sent > 0) {
                log.warn("monitor center unreachable: alerted {} system admins", sent);
            }
        } catch (Exception e) {
            log.warn("monitor unreachable sweep failed (auto retry next round): {}", e.getMessage());
            jobRunner.alert("monitorLostWatchdog", e);
        }
    }

    
    @SchedulerLock(name = "monitorEnvVersionRecheck", lockAtMostFor = "PT5M")
    @Scheduled(cron = "${testpike.monitor.env-recheck-cron:0 */5 * * * *}")
    public void recheckEnvVersions() {
        try {
            int reset = monitorTargetService.resetStaleSnapshots();
            if (reset > 0) {
                log.info("monitor schedule reset: {} targets reverted to baseline frequency due to environment profile changes", reset);
            }
        } catch (Exception e) {
            log.warn("monitor environment profile drift check failed (auto retry next round): {}", e.getMessage());
            jobRunner.alert("monitorEnvVersionRecheck", e);
        }
    }
}
