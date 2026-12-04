package com.sixbean.testpike.core.appauto.domain.component;

import com.sixbean.testpike.core.appauto.api.dto.AppautoStabilityScanResult;
import com.sixbean.testpike.core.appauto.domain.service.AppautoStabilityService;
import com.sixbean.testpike.core.sched.domain.component.JobRunner;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;


@Component
@ConditionalOnProperty(name = "testpike.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class AppautoFlakySentinelScheduler {

    private static final Logger log = LoggerFactory.getLogger(AppautoFlakySentinelScheduler.class);

    private final AppautoStabilityService stabilityService;

    private final JobRunner jobRunner;

    public AppautoFlakySentinelScheduler(AppautoStabilityService stabilityService,
                                         JobRunner jobRunner) {
        this.stabilityService = stabilityService;
        this.jobRunner = jobRunner;
    }

    
    @SchedulerLock(name = "appautoFlakySentinelDaily", lockAtMostFor = "PT2H")
    @Scheduled(cron = "${testpike.appauto.flaky-sentinel.cron:0 10 3 * * *}")
    public void detectDaily() {
        try {
            AppautoStabilityScanResult result = stabilityService.scan();
            if (result.flakyGroups() > 0) {
                log.info("APP flaky sentinel daily sweep: {} case-by-device windows scanned, {} groups flagged for a flip (suggestions are read-only, no automatic re-judgement; ai suggestion translation={})",
                        result.groupsScanned(), result.flakyGroups(),
                        result.aiSuggestionEnabled() ? "on" : "off");
            }
        } catch (Exception e) {
            log.warn("APP flaky sentinel daily sweep failed: {}", e.getMessage());
            jobRunner.alert("appautoFlakySentinelDaily", e);
        }
    }
}
