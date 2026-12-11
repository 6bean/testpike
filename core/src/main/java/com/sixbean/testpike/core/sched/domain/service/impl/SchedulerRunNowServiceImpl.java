package com.sixbean.testpike.core.sched.domain.service.impl;

import com.sixbean.testpike.core.appauto.domain.component.AppautoDeviceProbeScheduler;
import com.sixbean.testpike.core.appauto.domain.component.AppautoFlakySentinelScheduler;
import com.sixbean.testpike.core.appauto.domain.component.AppautoLeaseSweepScheduler;
import com.sixbean.testpike.core.audit.api.dto.AuditLogInput;
import com.sixbean.testpike.core.sched.domain.component.SchedulerRunNowRefusals;
import com.sixbean.testpike.core.audit.domain.service.AuditLogService;
import com.sixbean.testpike.core.cases.domain.component.DailyDigestScheduler;
import com.sixbean.testpike.core.cases.domain.component.FlakyDetectionScheduler;
import com.sixbean.testpike.core.cases.domain.component.FlakyProbeScheduler;
import com.sixbean.testpike.core.cases.domain.component.ReviewRemindScheduler;
import com.sixbean.testpike.core.cost.domain.component.CostOverrideExpireScheduler;
import com.sixbean.testpike.core.executor.domain.component.ExecutorOfflineScheduler;
import com.sixbean.testpike.core.executor.domain.component.TimeoutWatchdogScheduler;
import com.sixbean.testpike.core.monitor.domain.component.MonitorScanScheduler;
import com.sixbean.testpike.core.project.domain.component.EnvHealthScanScheduler;
import com.sixbean.testpike.core.reportcenter.domain.component.ReportGenerateScheduler;
import com.sixbean.testpike.core.reportcenter.domain.component.ReportRetentionScheduler;
import com.sixbean.testpike.core.retention.domain.component.RetentionCleanupScheduler;
import com.sixbean.testpike.core.sample.domain.component.PromptAdoptionSummaryScheduler;
import com.sixbean.testpike.core.sched.api.dto.SchedulerRunNowInfo;
import com.sixbean.testpike.core.sched.domain.component.ScheduleTriggerScanner;
import com.sixbean.testpike.core.sched.domain.service.SchedulerRunNowService;
import com.sixbean.testpike.core.sched.domain.service.SchedulerRunOutcome;
import com.sixbean.testpike.core.spec.domain.component.SpecSubscriptionScheduler;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;


@Service
@ConditionalOnProperty(name = "testpike.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class SchedulerRunNowServiceImpl implements SchedulerRunNowService {

    private static final DateTimeFormatter LOCK_TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final Map<String, Runnable> registry;
    /**
     * Jobs whose locked entry reports back what actually happened. The plain
     * map stays the source for job names; a reporter short-circuits it for
     * dispatch so the door can tell EXECUTED / NOT_DUE / skipped apart.
     */
    private final Map<String, Supplier<SchedulerRunOutcome>> reporters = new LinkedHashMap<>();
    private final AuditLogService auditLogService;
    private final NamedParameterJdbcTemplate jdbc;

    public SchedulerRunNowServiceImpl(DailyDigestScheduler dailyDigest,
                                      FlakyDetectionScheduler flakyDetection,
                                      FlakyProbeScheduler flakyProbe,
                                      ReviewRemindScheduler reviewRemind,
                                      CostOverrideExpireScheduler costOverrideExpire,
                                      ExecutorOfflineScheduler executorOffline,
                                      TimeoutWatchdogScheduler timeoutWatchdog,
                                      EnvHealthScanScheduler envHealthScan,
                                      ReportGenerateScheduler reportGenerate,
                                      ReportRetentionScheduler reportRetention,
                                      RetentionCleanupScheduler retentionCleanup,
                                      PromptAdoptionSummaryScheduler promptAdoption,
                                      ScheduleTriggerScanner triggerScanner,
                                      SpecSubscriptionScheduler specSubscription,
                                      MonitorScanScheduler monitorScan,
                                      AppautoLeaseSweepScheduler appautoLeaseSweep,
                                      AppautoDeviceProbeScheduler appautoDeviceProbe,
                                      AppautoFlakySentinelScheduler appautoFlakySentinel,
                                      com.sixbean.testpike.core.cluster.domain.component.ClusterVersionScanScheduler clusterVersionScan,
                                      com.sixbean.testpike.core.cluster.domain.component.UpgradePipelineScheduler upgradePipeline,
                                      com.sixbean.testpike.core.appauto.domain.component.AppautoReservationSweepScheduler appautoReservationSweep,
                                      com.sixbean.testpike.core.mock.domain.component.MockSpaceExpirySweeper mockSpaceExpirySweeper,
                                      com.sixbean.testpike.core.mock.domain.component.MockHitRetentionSweeper mockHitRetentionSweeper,
                                      com.sixbean.testpike.core.document.domain.component.DocumentExtractStallSweeper docExtractStallSweeper,
                                      com.sixbean.testpike.core.mcp.domain.component.McpKnowledgeSyncScheduler mcpKnowledgeSync,
                                      com.sixbean.testpike.core.apiaccess.domain.component.ApiEndpointCatalogRefresher catalogRefresher,
                                      com.sixbean.testpike.core.deadletter.domain.component.DeadLetterAutoReplayScheduler deadLetterAutoReplay,
                                      com.sixbean.testpike.core.linkage.domain.component.ChangeLinkageReconcileJob changeLinkageReconcileJob,
                                      com.sixbean.testpike.core.linkage.domain.component.LinkageUrgeScheduler linkageUrge,
                                      com.sixbean.testpike.core.webelement.domain.service.WebElementRetentionService webElementRetention,
                                      com.sixbean.testpike.core.executor.domain.component.ExecutorDrainSweepScheduler executorDrainSweep,
                                      com.sixbean.testpike.core.events.domain.component.AiTaskEventTrimScheduler aiTaskEventTrim,
                                      com.sixbean.testpike.core.session.domain.component.LoginStateRetentionSweeper loginStateRetention,
                                      com.sixbean.testpike.core.cluster.domain.component.ExecutorPoolWatermarkSampler executorPoolWatermarkSampler,
                                      com.sixbean.testpike.core.session.domain.component.LoginStateKeepAliveScheduler loginStateKeepAlive,
                                      com.sixbean.testpike.core.ai.domain.component.AiTaskRunningStallSweeper aiTaskRunningStallSweeper,
                                      com.sixbean.testpike.core.webelement.domain.component.SiteSurveyAttributionSweepJob siteSurveyAttributionSweep,
                                      com.sixbean.testpike.core.aichat.domain.component.CredentialScreenshotSweepScheduler credentialScreenshotSweep,
                                      com.sixbean.testpike.core.mock.domain.component.SpecImportVerdictRetentionScheduler specImportVerdictTrim,
                                      com.sixbean.testpike.core.executor.domain.component.AssertionPerturbProbeScheduler assertionPerturbProbe,
                                      com.sixbean.testpike.core.document.domain.component.DocumentImageMatchScheduler documentImageMatch,
                                      com.sixbean.testpike.core.behavior.domain.component.GoldenPipelineReplayScheduler goldenPipelineReplay,
                                      com.sixbean.testpike.core.judge.domain.component.HonestRefusalRegressionScheduler honestRefusalRegression,
                                      com.sixbean.testpike.core.apitest.domain.component.ApiRunSetHeartbeatScheduler apiRunSetHeartbeat,
                                      com.sixbean.testpike.core.apitest.domain.component.ApiRunSetResumeScheduler apiRunSetResume,
                                      com.sixbean.testpike.core.aichat.domain.component.ChatTurnStallSweeper chatTurnStallSweeper,
                                      AuditLogService auditLogService,
                                      NamedParameterJdbcTemplate jdbc) {
        this.auditLogService = auditLogService;
        this.jdbc = jdbc;
        registry = new LinkedHashMap<>();
        registry.put("dailyDigestScan", dailyDigest::scanDaily);
        registry.put("flakyDetectionDaily", flakyDetection::detectDaily);
        registry.put("flakyProbeSweep", flakyProbe::sweep);
        registry.put("reviewRemindHourly", reviewRemind::scanHourly);
        registry.put("costOverrideExpire", costOverrideExpire::cleanExpiredOverrides);
        registry.put("executorOfflineSweep", executorOffline::sweepOffline);
        registry.put("execTimeoutWatchdog", timeoutWatchdog::sweep);
        registry.put("envHealthScan", envHealthScan::scan);
        registry.put("certExpiryScan", envHealthScan::scanCertExpiry);
        registry.put("reportWeeklyGenerate", reportGenerate::generateWeekly);
        registry.put("reportMonthlyGenerate", reportGenerate::generateMonthly);
        registry.put("reportRetentionDaily", reportRetention::purgeExpired);
        registry.put("webElementLedgerRetentionDaily", webElementRetention::sweep);
        registry.put("executorDrainSweep", executorDrainSweep::sweepStaleDrains);
        registry.put("aiTaskEventTrim", aiTaskEventTrim::sweep);
        registry.put("loginStateRetentionSweep", loginStateRetention::sweep);
        registry.put("retentionCleanupDaily", retentionCleanup::cleanupDaily);
        registry.put("promptAdoptionSummaryDaily", promptAdoption::summarizeDaily);
        registry.put("scheduleTriggerScan", triggerScanner::scanMinute);
        registry.put("specSubscriptionScan", specSubscription::scanMinute);
        registry.put("mcpKnowledgeSyncScan", mcpKnowledgeSync::scanMinute);
        registry.put("monitorScan", monitorScan::scan);
        registry.put("monitorLostWatchdog", monitorScan::lostWatchdog);
        registry.put("monitorEnvVersionRecheck", monitorScan::recheckEnvVersions);
        registry.put("appautoLeaseSweep", appautoLeaseSweep::sweepExpiredDeviceLeases);
        registry.put("appautoDeviceProbe", appautoDeviceProbe::probeRemoteDevicesOnce);
        registry.put("appautoFlakySentinelDaily", appautoFlakySentinel::detectDaily);
        registry.put("clusterVersionBaselineScan", clusterVersionScan::syncBaselines);
        registry.put("clusterUpstreamProbe", clusterVersionScan::probeUpstreamTargets);
        registry.put("upgradePipelineAdvance", upgradePipeline::advance);
        registry.put("clusterReleaseCheck", clusterVersionScan::releaseCheckCandidates);
        registry.put("appautoReservationSweep", appautoReservationSweep::sweepExpiredReservations);
        registry.put("mockSpaceExpirySweep", mockSpaceExpirySweeper::sweepExpiredSpaces);
        registry.put("mockHitSweep", mockHitRetentionSweeper::purgeExpiredHits);
        registry.put("docExtractStallSweep", docExtractStallSweeper::sweepStalled);
        registry.put("apiAccessCatalogRefresh", catalogRefresher::refreshCatalog);
        registry.put("dlqAutoReplay", deadLetterAutoReplay::sweep);
        registry.put("changeLinkageReconcileDaily", changeLinkageReconcileJob::reconcile);
        registry.put("linkageUrgeHourly", linkageUrge::scanHourly);
        // Fresh-install baseline repair: every @SchedulerLock name in core must
        // be triggerable from the run-now registry (contract test pins this).
        registry.put("clusterPoolWatermarkSample", executorPoolWatermarkSampler::samplePools);
        registry.put("loginStateKeepAlive", loginStateKeepAlive::tick);
        registry.put("aiTaskRunningStallSweep", aiTaskRunningStallSweeper::sweep);
        registry.put("apiRunSetHeartbeatRound", apiRunSetHeartbeat::heartbeatRound);
        registry.put("chatTurnStallSweep", chatTurnStallSweeper::sweep);
        registry.put("apiRunSetResumeRound", apiRunSetResume::resumeRound);
        registry.put("siteSurveyAttributionSweep", siteSurveyAttributionSweep::sweep);
        registry.put("credentialScreenshotSweep", credentialScreenshotSweep::sweep);
        registry.put("mockSpecImportVerdictTrim", specImportVerdictTrim::sweep);
        registry.put("assertionPerturbProbeSweep", assertionPerturbProbe::sweep);
        registry.put("documentImageMatchScan", documentImageMatch::scan);
        registry.put("goldenPipelineReplayDispatch", goldenPipelineReplay::dispatchDueReplays);
        registry.put("honestRefusalRegression", honestRefusalRegression::tick);
        reporters.put(com.sixbean.testpike.core.judge.domain.component
                .HonestRefusalRegressionScheduler.JOB_NAME, () -> {
            honestRefusalRegression.beginManualRound();
            honestRefusalRegression.tick();
            return honestRefusalRegression.finishManualRound();
        });
    }

    @Override
    public SchedulerRunNowInfo run(String jobName, Long operatorId) {
        if (jobName == null || jobName.isBlank()) {
            throw SchedulerRunNowRefusals.jobNameRequired();
        }
        String job = jobName.trim();
        if (!registry.containsKey(job)) {
            throw SchedulerRunNowRefusals.unknownJob(job, String.join(", ", registry.keySet()));
        }
        // A periodic execution holding the ShedLock row makes the locked call
        // a silent no-op: refuse instead of reporting a success that never ran.
        String lockUntil = lockHeldUntil(job);
        if (lockUntil != null) {
            recordAudit(operatorId, job, "RUN_NOW_SKIPPED_LOCK",
                    "the periodic execution still holds the job lock until " + lockUntil);
            throw SchedulerRunNowRefusals.lockHeld(job, lockUntil);
        }
        Supplier<SchedulerRunOutcome> reporter = reporters.get(job);
        SchedulerRunOutcome outcome;
        try {
            if (reporter != null) {
                outcome = reporter.get();
            } else {
                registry.get(job).run();
                outcome = SchedulerRunOutcome.executed();
            }
        } catch (Exception e) {
            String reason = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            recordAudit(operatorId, job, "RUN_NOW_FAILED", reason);
            throw SchedulerRunNowRefusals.runFailed(job, reason);
        }
        if (outcome == null) {
            recordAudit(operatorId, job, "RUN_NOW_SKIPPED_LOCK",
                    "the periodic tick acquired the job lock just before the manual call, so it was skipped");
            throw SchedulerRunNowRefusals.lockHeld(job, "acquired by the periodic tick just now");
        }
        if (SchedulerRunOutcome.FAILED.equals(outcome.state())) {
            recordAudit(operatorId, job, "RUN_NOW_FAILED", outcome.detail());
            throw SchedulerRunNowRefusals.runFailed(job, outcome.detail());
        }
        boolean notDue = SchedulerRunOutcome.NOT_DUE.equals(outcome.state());
        recordAudit(operatorId, job, notDue ? "RUN_NOW_NOT_DUE" : "RUN_NOW",
                notDue ? outcome.detail() : null);
        return new SchedulerRunNowInfo(job, outcome.state(), outcome.detail());
    }

    @Override
    public Set<String> jobNames() {
        return Set.copyOf(registry.keySet());
    }

    /**
     * Lock expiry quoted from the same shedlock table the health card reads:
     * non-null only while a periodic (or other instance's) execution still
     * holds the job lock.
     */
    private String lockHeldUntil(String job) {
        List<String> rows = jdbc.query("""
                SELECT CAST(lock_until AS TIMESTAMP) AS lock_until FROM shedlock
                WHERE name = :name AND lock_until > now()
                """, Map.of("name", job),
                (rs, n) -> {
                    Timestamp until = rs.getTimestamp("lock_until");
                    return until == null ? "" : LOCK_TS.format(until.toLocalDateTime());
                });
        return rows.isEmpty() ? null : rows.get(0);
    }

    private void recordAudit(Long operatorId, String jobName, String action, String reason) {
        Map<String, Object> after = reason == null
                ? Map.of("mode", "manual-run-now")
                : Map.of("mode", "manual-run-now", "reason", reason);
        auditLogService.record(new AuditLogInput(operatorId, null, "scheduler", jobName,
                action, null, after));
    }
}
