package com.sixbean.testpike.core.explore.domain.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.aichat.domain.component.DraftObjectType;
import com.sixbean.testpike.core.aichat.domain.service.SystemDraftService;
import com.sixbean.testpike.core.cases.api.dto.CaseCreateInput;
import com.sixbean.testpike.core.cases.api.dto.CaseStepInput;
import com.sixbean.testpike.core.cases.domain.service.CaseService;
import com.sixbean.testpike.core.explore.domain.component.RoamAnomalyLedger;
import com.sixbean.testpike.core.explore.domain.service.RoamCloseLoopService;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

/**
 * Roam close loop, core side: consumes the anomaly pool of one roam run.
 * <p>Defect drafts ride {@link SystemDraftService#postStructuredDraft} with the
 * already registered {@code DEFECT_WRITE} kind, so the human confirmation door
 * and the defect chain stay the only writer (the card states the decision, the
 * chain owns it). The regression case rides {@code CaseService.create} with the
 * same posture as the explore step conversion — no second generator, no model
 * call in either half.
 * <p>Both halves are replay-safe: an anomaly leaves the open pool once drafted
 * (a second click over a drained pool adds nothing), and a conversion is keyed
 * by the stable source anchor {@code roam:<run>:<anomaly>} looked up before any
 * insert, so the same anomaly can never mint a twin case.
 */
@Service
public class RoamCloseLoopServiceImpl implements RoamCloseLoopService {

    /** Draft-card headline ceiling (the ledger stores summaries verbatim). */
    private static final int SUMMARY_MAX = 120;
    /** Excerpt ceiling of one anomaly's evidence on the close list (details stay on the ledger). */
    private static final int EVIDENCE_DIGEST_MAX = 240;
    /** Title ceiling of the created case, aligned with the conversion path. */
    private static final int TITLE_MAX = 300;
    private static final int TEXT_MAX = 2000;
    /** Close-list window cap key (hot-updatable; see anomalyListCap). */
    static final String KEY_ANOMALY_LIST_CAP = "explore.roam.anomaly-list-cap";
    /** Fallback window cap for missing/dirty/out-of-range key values. */
    static final int ANOMALY_LIST_CAP_DEFAULT = 200;

    /** Field values the anomaly payloads carry per detection channel. */
    private static final Map<String, String> KIND_LABELS = Map.of(
            "console", "浏览器控制台报错",
            "network", "接口请求失败",
            "layout", "页面布局异常",
            "dead-link", "页面死链",
            "not-in-ledger", "页面行为不在页面元素库");

    private final RoamAnomalyLedger anomalyLedger;
    private final SystemDraftService systemDraftService;
    private final CaseService caseService;
    private final NamedParameterJdbcTemplate named;
    private final ObjectMapper objectMapper;
    private final com.sixbean.testpike.core.config.domain.component.SystemConfigReader configReader;

    public RoamCloseLoopServiceImpl(RoamAnomalyLedger anomalyLedger,
                                    SystemDraftService systemDraftService,
                                    CaseService caseService,
                                    NamedParameterJdbcTemplate named,
                                    ObjectMapper objectMapper,
                                    com.sixbean.testpike.core.config.domain.component.SystemConfigReader configReader) {
        this.anomalyLedger = anomalyLedger;
        this.systemDraftService = systemDraftService;
        this.caseService = caseService;
        this.named = named;
        this.objectMapper = objectMapper;
        this.configReader = configReader;
    }

    @Override
    @Transactional
    public int raiseDefectDrafts(long operatorId, long roamRunId) {
        Map<String, Object> run = requireRun(roamRunId);
        long projectId = number(run, "project_id");
        List<Map<String, Object>> open = anomalyLedger.listOpen(roamRunId);
        int raised = 0;
        for (Map<String, Object> anomaly : open) {
            long anomalyId = number(anomaly, "id");
            String kind = text(anomaly, "anomaly_kind");
            String pageUrl = text(anomaly, "page_url");
            String evidence = readableEvidence(anomaly.get("evidence"));
            systemDraftService.postStructuredDraft(projectId,
                    DraftObjectType.DEFECT_WRITE.wireName,
                    clamp("漫游发现" + label(kind) + "：" + pageUrl, SUMMARY_MAX),
                    defectPayload(kind, pageUrl, roamRunId, evidence), null);
            anomalyLedger.markConsumed(anomalyId, "drafted");
            raised++;
        }
        return raised;
    }

    @Override
    @Transactional
    public long convertAnomalyToCase(long operatorId, long roamRunId, long anomalyId) {
        requireRun(roamRunId);
        Map<String, Object> anomaly = anomalyLedger.findForRun(roamRunId, anomalyId);
        String sourceRef = "roam:" + roamRunId + ":" + anomalyId;
        List<Long> existing = named.queryForList(
                "SELECT id FROM tp_test_case WHERE source_ref = :ref ORDER BY id",
                new MapSqlParameterSource("ref", sourceRef), Long.class);
        if (!existing.isEmpty()) {
            return existing.get(0);
        }
        long projectId = number(anomaly, "project_id");
        String kind = text(anomaly, "anomaly_kind");
        String pageUrl = text(anomaly, "page_url");
        String evidence = readableEvidence(anomaly.get("evidence"));
        String label = label(kind);
        CaseCreateInput input = new CaseCreateInput(
                projectId,
                clamp("漫游回归：" + label + "（页面 " + pageUrl + "）", TITLE_MAX),
                "打开页面 " + pageUrl + "，按漫游运行 #" + roamRunId + " 的异常记录复现该操作",
                "同一操作不再出现「" + label + "」：" + evidence,
                null, null, null,
                1, null, 5, sourceRef,
                List.of(new CaseStepInput(1,
                        clamp("复现漫游记录的异常路径（异常 #" + anomalyId + "）：" + evidence, 480), 1)));
        return caseService.create(operatorId, input).id();
    }

    @Override
    public com.sixbean.testpike.core.explore.api.dto.RoamRunInfoView runOfSession(long exploreSessionId) {
        List<Map<String, Object>> rows = named.queryForList(
                "SELECT id, project_id, target_text, start_url, status FROM tp_roam_run"
                        + " WHERE explore_session_id = :sid ORDER BY id",
                new MapSqlParameterSource("sid", exploreSessionId));
        if (rows.isEmpty()) {
            return null;
        }
        Map<String, Object> run = rows.get(0);
        return new com.sixbean.testpike.core.explore.api.dto.RoamRunInfoView(
                number(run, "id"), number(run, "project_id"),
                text(run, "target_text"), text(run, "start_url"), text(run, "status"));
    }

    @Override
    public com.sixbean.testpike.core.explore.api.dto.RoamAnomalyListView listAnomalies(long roamRunId) {
        int cap = anomalyListCap();
        return new com.sixbean.testpike.core.explore.api.dto.RoamAnomalyListView(
                listAnomaliesForWindow(roamRunId, cap),
                anomalyLedger.countForRun(roamRunId),
                cap);
    }

    /**
     * Close-list window cap (K8 key explore.roam.anomaly-list-cap, hot-
     * updatable): below 20 or above 5000 falls back to 200 so a mistyped
     * value can neither flood the screen nor collapse it under one screen.
     */
    private int anomalyListCap() {
        int cap = configReader.getInt(KEY_ANOMALY_LIST_CAP, ANOMALY_LIST_CAP_DEFAULT);
        return cap < 20 || cap > 5000 ? ANOMALY_LIST_CAP_DEFAULT : cap;
    }

    private List<com.sixbean.testpike.core.explore.api.dto.RoamAnomalyRowView> listAnomaliesForWindow(long roamRunId, int cap) {
        return anomalyLedger.listTailForRun(roamRunId, cap).stream()
                .map(row -> new com.sixbean.testpike.core.explore.api.dto.RoamAnomalyRowView(
                        number(row, "id"),
                        text(row, "anomaly_kind"),
                        text(row, "page_url"),
                        text(row, "status"),
                        clamp(readableEvidence(row.get("evidence")), EVIDENCE_DIGEST_MAX),
                        String.valueOf(row.get("created_at"))))
                .toList();
    }

    /** Proposal body in the landing strategy's own dialect (no second shape). */
    private String defectPayload(String kind, String pageUrl, long roamRunId, String evidence) {
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("title", clamp("漫游发现的" + label(kind) + "：" + pageUrl, TITLE_MAX));
        payload.put("description", clamp("漫游运行 #" + roamRunId + " 在页面 " + pageUrl
                + " 检测到" + label(kind) + "。异常明细：" + evidence, TEXT_MAX));
        payload.put("severity", severityOf(kind));
        payload.put("sourceRef", "roam:" + roamRunId);
        return payload.toString();
    }

    /** Blocking findings rank above cosmetic ones; the chain re-validates 1..4. */
    private static int severityOf(String kind) {
        return switch (kind) {
            case "network", "dead-link", "console" -> 2;
            default -> 3;
        };
    }

    private Map<String, Object> requireRun(long roamRunId) {
        List<Map<String, Object>> rows = named.queryForList(
                "SELECT id, project_id, explore_session_id, target_text, start_url, status"
                        + " FROM tp_roam_run WHERE id = :id",
                new MapSqlParameterSource("id", roamRunId));
        if (rows.isEmpty()) {
            ServiceException missingRun = new ServiceException("漫游运行 #" + roamRunId // no-cjk-keep: legacy refusal wording left verbatim; bound to a local only to attach the message key
                    + " 不存在或已按保留策略清理，无法建立缺陷草案或转回归用例——请在「自主探索」列表重新选择仍在的运行，"
                    + "或重新发起一次漫游后再处理", BizErrorCode.NOT_FOUND);
            throw missingRun.withMessageKey("explore.closeLoop.run_missing", roamRunId);
        }
        return rows.get(0);
    }

    private String readableEvidence(Object raw) {
        String json = raw == null ? "" : String.valueOf(raw);
        if (json.isBlank()) {
            return "（检测通道未记录额外明细）";
        }
        try {
            JsonNode node = objectMapper.readTree(json);
            if (!node.isObject() || node.isEmpty()) {
                return json;
            }
            StringBuilder flat = new StringBuilder();
            node.fields().forEachRemaining(entry -> {
                if (!flat.isEmpty()) {
                    flat.append("；");
                }
                flat.append(entry.getKey()).append('=')
                        .append(entry.getValue().isValueNode()
                                ? entry.getValue().asText() : entry.getValue().toString());
            });
            return flat.toString();
        } catch (Exception malformed) {
            return json;
        }
    }

    private static String label(String kind) {
        return KIND_LABELS.getOrDefault(kind, kind == null ? "未知异常" : kind);
    }

    private static long number(Map<String, Object> row, String column) {
        Object value = row.get(column);
        if (value == null) {
            throw new ServiceException("漫游记录缺少字段「" + column + "」，闭环被中止——"
                    + "请在「自主探索」页重新打开该运行；持续出现请联系运维核对漫游台账",
                    BizErrorCode.INTERNAL_ERROR)
                    .withMessageKey("explore.closeLoop.column_missing", column);
        }
        return ((Number) value).longValue();
    }

    private static String text(Map<String, Object> row, String column) {
        Object value = row.get(column);
        return value == null ? "" : String.valueOf(value);
    }

    private static String clamp(String value, int ceiling) {
        return value.length() <= ceiling ? value : value.substring(0, ceiling);
    }
}
