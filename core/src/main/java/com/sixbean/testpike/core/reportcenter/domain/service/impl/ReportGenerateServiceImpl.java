package com.sixbean.testpike.core.reportcenter.domain.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.core.common.domain.component.ProjectOwners;
import com.sixbean.testpike.core.config.domain.component.SystemConfigReader;
import com.sixbean.testpike.core.notification.api.dto.NotificationCreateInput;
import com.sixbean.testpike.core.notification.domain.component.AdminAlertRecipients;
import com.sixbean.testpike.core.notification.domain.service.NotificationService;
import com.sixbean.testpike.core.project.domain.service.ProjectService;
import com.sixbean.testpike.core.reportcenter.api.dto.ReportGenerateInput;
import com.sixbean.testpike.core.reportcenter.api.dto.ReportView;
import com.sixbean.testpike.core.reportcenter.domain.component.ReportSweepBatchSupport;
import com.sixbean.testpike.core.reportcenter.domain.service.ReportCenterService;
import com.sixbean.testpike.core.reportcenter.domain.service.ReportGenerateService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;


@Service
public class ReportGenerateServiceImpl implements ReportGenerateService {

    private static final Logger log = LoggerFactory.getLogger(ReportGenerateServiceImpl.class);

    
    static final String KEY_WEEKLY_ENABLED = "report.weekly-enabled";
    static final String KEY_MONTHLY_ENABLED = "report.monthly-enabled";

    private static final String EVENT_DIGEST = "REPORT_DIGEST";

    private final ReportCenterService reportCenterService;
    private final ProjectService projectService;
    private final ProjectOwners projectOwners;
    private final AdminAlertRecipients adminAlertRecipients;
    private final NotificationService notificationService;
    private final SystemConfigReader systemConfigReader;
    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final ReportSweepBatchSupport reportSweepBatchSupport;

    public ReportGenerateServiceImpl(ReportCenterService reportCenterService,
                                     ProjectService projectService,
                                     ProjectOwners projectOwners,
                                     AdminAlertRecipients adminAlertRecipients,
                                     NotificationService notificationService,
                                     SystemConfigReader systemConfigReader,
                                     JdbcTemplate jdbcTemplate,
                                     ObjectMapper objectMapper,
                                     ReportSweepBatchSupport reportSweepBatchSupport) {
        this.reportCenterService = reportCenterService;
        this.projectService = projectService;
        this.projectOwners = projectOwners;
        this.adminAlertRecipients = adminAlertRecipients;
        this.notificationService = notificationService;
        this.systemConfigReader = systemConfigReader;
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
        this.reportSweepBatchSupport = reportSweepBatchSupport;
    }

    @Override
    public int runWeekly() {
        if (!systemConfigReader.getBoolean(KEY_WEEKLY_ENABLED, true)) {
            log.info("report.weekly-enabled=false, this weekly cycle is skipped (K8 hot-updated)");
            return 0;
        }
        Timestamp[] week = dbWindow("date_trunc('week', now() - interval '7 days')",
                "date_trunc('week', now())");
        return generateSweep(1, week[0].toLocalDateTime(), week[1].toLocalDateTime());
    }

    @Override
    public int runMonthly() {
        if (!systemConfigReader.getBoolean(KEY_MONTHLY_ENABLED, true)) {
            log.info("report.monthly-enabled=false, this monthly cycle is skipped (K8 hot-updated)");
            return 0;
        }
        Timestamp[] month = dbWindow("date_trunc('month', now() - interval '1 month')",
                "date_trunc('month', now())");
        return generateSweep(2, month[0].toLocalDateTime(), month[1].toLocalDateTime());
    }

    
    private int generateSweep(int reportType, LocalDateTime start, LocalDateTime end) {
        return generateSweepFor(reportType, start, end, projectService.activeProjectIds());
    }

    /**
     * Batched sweep over an explicit project set: one grouped statement per caliber
     * per chunk, one upsert statement per chunk, batched name/recipient lookups.
     * Snapshot rows, payload values and digest content stay field-identical to the
     * old per-project loop (ReportSweepBatchEquivalenceTest pins the contract).
     */
    int generateSweepFor(int reportType, LocalDateTime start, LocalDateTime end, List<Long> projectIds) {
        Map<Long, ReportView> rows = new LinkedHashMap<>();
        if (!projectIds.isEmpty()) {
            Map<Long, String> payloads = new LinkedHashMap<>();
            reportSweepBatchSupport.buildProjectBlocks(start, end, projectIds)
                    .forEach((pid, blocks) -> payloads.put(pid,
                            reportSweepBatchSupport.envelopePayload(reportType, "project", pid, start, end, blocks)));
            rows = reportSweepBatchSupport.batchUpsertProjectReports(reportType, start, end, payloads,
                    ReportCenterServiceImpl.SYSTEM_OPERATOR_ID);
            List<Long> storedIds = new ArrayList<>(rows.keySet());
            Map<Long, String> names = reportSweepBatchSupport.projectNames(storedIds);
            Map<Long, LinkedHashSet<Long>> recipients = reportSweepBatchSupport.recipientsWithCreator(storedIds);
            for (Long pid : projectIds) {
                ReportView view = rows.get(pid);
                if (view != null) {
                    sendDigestQuietly(view, reportType, names.get(pid), recipients.get(pid));
                }
            }
        }
        ReportView globalView = reportCenterService.generate(ReportCenterServiceImpl.SYSTEM_OPERATOR_ID,
                new ReportGenerateInput(reportType, 2, 0L, start.toString(), end.toString()));
        sendDigestQuietly(globalView, reportType, null, null);
        return rows.size() + 1;
    }

    private Timestamp[] dbWindow(String startExpr, String endExpr) {
        Timestamp start = jdbcTemplate.queryForObject("SELECT " + startExpr, Timestamp.class);
        Timestamp end = jdbcTemplate.queryForObject("SELECT " + endExpr, Timestamp.class);
        return new Timestamp[] {start, end};
    }


    private void sendDigestQuietly(ReportView view, int reportType) {
        sendDigestQuietly(view, reportType, null, null);
    }

    /**
     * Digest send for one snapshot row. Name and recipients may be prefetched from
     * the batched sweep lookups; the single-row fallbacks keep behavior identical
     * when a project disappears between the active list and the lookup.
     */
    private void sendDigestQuietly(ReportView view, int reportType,
                                   String prefetchedName, LinkedHashSet<Long> prefetchedRecipients) {
        try {
            String typeName = reportType == 1 ? "周报" : "月报";
            String summary = digestSummary(view.payloadJson());
            String period = view.periodStart().toLocalDate() + " ~ " + view.periodEnd().toLocalDate();
            if (view.scopeType() != null && view.scopeType() == 1) {
                String name = prefetchedName != null ? prefetchedName : projectName(view.scopeId());
                String title = typeName + "摘要：" + name + "（" + period + "）";
                for (Long userId : prefetchedRecipients != null
                        ? prefetchedRecipients : projectOwners.resolveWithCreator(view.scopeId())) {
                    notify(userId, view.scopeId(), view.id(), title, summary);
                }
            } else {
                String title = typeName + "摘要：全局（" + period + "）";
                for (Long userId : adminAlertRecipients.adminUserIds()) {
                    notify(userId, null, view.id(), title, summary);
                }
            }
        } catch (RuntimeException e) {
            log.warn("REPORT_DIGEST send failed (reportId={}; the generated snapshot is unaffected): {}",
                    view.id(), e.getMessage());
        }
    }

    private void notify(Long userId, Long projectId, long reportId, String title, String content) {
        notificationService.create(new NotificationCreateInput(userId, projectId, EVENT_DIGEST,
                title, content, EVENT_DIGEST + ":" + reportId + ":" + userId));
    }

    
    private String digestSummary(String payloadJson) throws RuntimeException {
        try {
            JsonNode calibers = objectMapper.readTree(payloadJson).path("calibers");
            StringBuilder sb = new StringBuilder("关键指标：");
            List<String> parts = new ArrayList<>();
            calibers.fields().forEachRemaining(e -> {
                JsonNode block = e.getValue();
                if (block.has("value")) {
                    String v = block.get("value").isNull() ? "—" : block.get("value").asText();
                    parts.add(block.path("display_name").asText(e.getKey()) + "=" + v);
                }
            });
            return sb.append(String.join("；", parts)).append("。详情见报表中心。").toString();
        } catch (Exception e) {
            throw new IllegalStateException("报表 payload 解析失败（摘要跳过，快照不受影响）", e);
        }
    }

    private String projectName(long projectId) {
        return jdbcTemplate.query("SELECT name FROM tp_project WHERE id = ?",
                rs -> rs.next() ? rs.getString(1) : ("项目" + projectId), projectId);
    }
}
