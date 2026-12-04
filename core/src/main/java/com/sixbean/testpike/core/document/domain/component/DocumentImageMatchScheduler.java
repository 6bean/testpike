package com.sixbean.testpike.core.document.domain.component;

import com.sixbean.testpike.core.sched.domain.component.JobRunner;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Cron wrapper for the picture-text anchor sweep. The scheduling switch lives
 * only here (residency-cleanup precedent) so the business body
 * {@link DocumentImageMatchScanner} stays unconditional and injectable by the
 * admin bridge and the tests. Cadence key is hot-visible through the Spring
 * environment; each run re-discovers work from the ledger, so a skipped tick
 * costs nothing but a later link.
 */
@Component
@ConditionalOnProperty(name = "testpike.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class DocumentImageMatchScheduler {

    private static final Logger log = LoggerFactory.getLogger(DocumentImageMatchScheduler.class);

    private final DocumentImageMatchScanner scanner;
    private final JobRunner jobRunner;

    public DocumentImageMatchScheduler(DocumentImageMatchScanner scanner, JobRunner jobRunner) {
        this.scanner = scanner;
        this.jobRunner = jobRunner;
    }

    @SchedulerLock(name = "documentImageMatchScan", lockAtMostFor = "PT10M", lockAtLeastFor = "PT30S")
    @Scheduled(cron = "${testpike.document.image-match-scan-cron:0 */5 * * * *}")
    public void scan() {
        try {
            int covered = scanner.sweepOnce();
            if (covered > 0) {
                log.info("anchor direct-link sweep covered {} document(s)", covered);
            }
        } catch (RuntimeException e) {
            jobRunner.alert("documentImageMatchScan", e);
        }
    }
}
