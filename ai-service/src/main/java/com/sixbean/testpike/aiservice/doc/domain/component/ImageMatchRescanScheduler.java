package com.sixbean.testpike.aiservice.doc.domain.component;

import com.sixbean.testpike.aiservice.doc.domain.service.ImageMatchRescanService;
import com.sixbean.testpike.aiservice.sched.domain.component.JobRunner;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Cron wrapper for the semantic rescan leg. Cadence and per-run cap are
 * environment keys with generous shipped defaults (annotation precedent of
 * the anchor direct-link scheduler), every run re-reads work from the
 * ledger, and a skipped tick costs nothing but a later link. The switch
 * lives only here — the business body stays unconditional and injectable.
 */
@Component
@ConditionalOnProperty(name = "testpike.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class ImageMatchRescanScheduler {

    private static final Logger log = LoggerFactory.getLogger(ImageMatchRescanScheduler.class);

    private final ImageMatchRescanService rescanService;
    private final JobRunner jobRunner;

    @Value("${testpike.doc.image-rescan-batch:50}")
    private int batch;

    public ImageMatchRescanScheduler(ImageMatchRescanService rescanService, JobRunner jobRunner) {
        this.rescanService = rescanService;
        this.jobRunner = jobRunner;
    }

    @SchedulerLock(name = "imageMatchRescanSweep", lockAtMostFor = "PT30M", lockAtLeastFor = "PT30S")
    @Scheduled(cron = "${testpike.doc.image-rescan-cron:0 */5 * * * *}")
    public void sweep() {
        try {
            int covered = rescanService.rescanOnce(batch);
            if (covered > 0) {
                log.info("semantic picture-text rescan swept {} document(s)", covered);
            }
        } catch (RuntimeException e) {
            jobRunner.alert("imageMatchRescanSweep", e);
        }
    }
}
