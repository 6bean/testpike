package com.sixbean.testpike.core.reportcenter.domain.component;

import com.sixbean.testpike.core.reportcenter.domain.service.ReportGenerateService;
import com.sixbean.testpike.core.sched.domain.component.JobRunner;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;


@Component
@ConditionalOnProperty(name = "testpike.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class ReportGenerateScheduler {

    private static final Logger log = LoggerFactory.getLogger(ReportGenerateScheduler.class);

    private final ReportGenerateService reportGenerateService;

    private final JobRunner jobRunner;

    public ReportGenerateScheduler(ReportGenerateService reportGenerateService, JobRunner jobRunner) {
        this.reportGenerateService = reportGenerateService;
        this.jobRunner = jobRunner;
    }

    
    @SchedulerLock(name = "reportWeeklyGenerate", lockAtMostFor = "PT2H")
    @Scheduled(cron = "${testpike.report.weekly-cron:0 30 6 * * MON}")
    public void generateWeekly() {
        try {
            int generated = reportGenerateService.runWeekly();
            if (generated > 0) {
                log.info("report center weekly generation complete: {} periods (global dimension included)", generated);
            }
        } catch (Exception e) {
            log.warn("weekly report generation failed (auto retry next week, idempotent overwrite): {}", e.getMessage());
            jobRunner.alert("reportWeeklyGenerate", e);
        }
    }

    
    @SchedulerLock(name = "reportMonthlyGenerate", lockAtMostFor = "PT2H")
    @Scheduled(cron = "${testpike.report.monthly-cron:0 30 6 1 * *}")
    public void generateMonthly() {
        try {
            int generated = reportGenerateService.runMonthly();
            if (generated > 0) {
                log.info("report center monthly generation complete: {} periods (global dimension included)", generated);
            }
        } catch (Exception e) {
            log.warn("monthly report generation failed (auto retry next month, idempotent overwrite): {}", e.getMessage());
            jobRunner.alert("reportMonthlyGenerate", e);
        }
    }
}
