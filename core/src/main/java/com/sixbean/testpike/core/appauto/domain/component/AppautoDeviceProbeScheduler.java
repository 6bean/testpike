package com.sixbean.testpike.core.appauto.domain.component;

import com.sixbean.testpike.core.appauto.domain.service.AppautoDeviceService;
import com.sixbean.testpike.core.sched.domain.component.JobRunner;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;


@Component
@ConditionalOnProperty(name = "testpike.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class AppautoDeviceProbeScheduler {

    private static final Logger log = LoggerFactory.getLogger(AppautoDeviceProbeScheduler.class);

    private final AppautoDeviceService deviceService;
    private final JobRunner jobRunner;

    public AppautoDeviceProbeScheduler(AppautoDeviceService deviceService, JobRunner jobRunner) {
        this.deviceService = deviceService;
        this.jobRunner = jobRunner;
    }

    
    @SchedulerLock(name = "appautoDeviceProbe", lockAtMostFor = "PT2M", lockAtLeastFor = "PT10S")
    @Scheduled(cron = "${testpike.appauto.device-probe-cron:0 * * * * *}")
    public void probe() {
        try {
            probeRemoteDevicesOnce();
        } catch (Exception e) {
            log.warn("Periodic remote ADB device probe failed, auto retry next round: {}", e.getMessage());
            jobRunner.alert("appautoDeviceProbe", e);
        }
        try {
            decayStaleMountedOnce();
        } catch (Exception e) {
            log.warn("Mounted device decay pass failed, auto retry next round: {}", e.getMessage());
            jobRunner.alert("appautoDeviceDecay", e);
        }
    }

    /**
     * Heartbeat reconciliation decay pass: demotes executor-mounted rows the
     * heartbeat stopped observing back inside the unseen window, so an
     * unplugged device cannot keep a GREEN profile forever between heartbeats.
     */
    public int decayStaleMountedOnce() {
        return deviceService.decayStaleMountedDevices();
    }

    
    public int probeRemoteDevicesOnce() {
        int probed = deviceService.probeRemoteDevices();
        if (probed > 0) {
            log.debug("Remote ADB device probe: handshaked with {} device lab endpoints this round", probed);
        }
        return probed;
    }
}
