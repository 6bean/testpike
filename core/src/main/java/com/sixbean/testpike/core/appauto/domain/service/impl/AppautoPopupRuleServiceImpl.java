package com.sixbean.testpike.core.appauto.domain.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.pipeline.DenialGuidanceFrame;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.util.UiActionContract;
import com.sixbean.testpike.core.appauto.api.dto.AppautoPopupLearnRequest;
import com.sixbean.testpike.core.appauto.api.dto.AppautoPopupRuleView;
import com.sixbean.testpike.core.appauto.domain.component.AppautoConfigReader;
import com.sixbean.testpike.core.appauto.domain.component.MonitorFrameBuffer;
import com.sixbean.testpike.core.appauto.domain.service.AppautoPopupRuleService;
import com.sixbean.testpike.core.appauto.infrastructure.remote.client.AiServicePopupLearnClient;
import com.sixbean.testpike.core.audit.domain.component.Audit;
import com.sixbean.testpike.core.executor.api.dto.ExecTaskInfo;
import com.sixbean.testpike.core.executor.domain.service.ExecTaskService;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;


@Service
public class AppautoPopupRuleServiceImpl implements AppautoPopupRuleService {

 
    private static final int TITLE_MAX_LEN = 200;

    private static final String SELECT_COLUMNS = """
            id, project_id, source_task_id, title, rule::text AS rule,
            status, source, created_at
            """;

    private final NamedParameterJdbcTemplate jdbc;
    private final ExecTaskService execTaskService;
    private final MonitorFrameBuffer frameBuffer;
    private final AppautoConfigReader configReader;
    private final AiServicePopupLearnClient aiClient;
    private final ObjectMapper objectMapper;

    public AppautoPopupRuleServiceImpl(NamedParameterJdbcTemplate jdbc,
                                       ExecTaskService execTaskService,
                                       MonitorFrameBuffer frameBuffer,
                                       AppautoConfigReader configReader,
                                       AiServicePopupLearnClient aiClient,
                                       ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.execTaskService = execTaskService;
        this.frameBuffer = frameBuffer;
        this.configReader = configReader;
        this.aiClient = aiClient;
        this.objectMapper = objectMapper;
    }

    @Override
    public long learn(long taskId) {
        requireGateOpen();
        List<String> images = collectNonSensitiveImages(taskId);
        ExecTaskInfo task = execTaskService.get(taskId);
        Map<String, Object> response = aiClient.recognize(
                new AppautoPopupLearnRequest(taskId, task.projectId(), images));
        String ruleJson = validateExchangeShape(response);
        String title = normalizeTitle(response.get("title"));
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("pid", task.projectId())
                .addValue("srcTask", taskId)
                .addValue("title", title)
                .addValue("rule", ruleJson);
        Long id = jdbc.queryForObject("""
                INSERT INTO tp_appauto_popup_rule
                    (project_id, source_task_id, title, rule, status, source)
                VALUES (:pid, :srcTask, :title, :rule::jsonb, 1, 'AI')
                RETURNING id
                """, params, Long.class);
        return id == null ? 0L : id;
    }

    @Override
    public List<AppautoPopupRuleView> list(long projectId, Integer status, int limit) {
        int cap = Math.min(Math.max(limit, 1), 500);
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("pid", projectId)
                .addValue("cap", cap);
        String statusClause = "";
        if (status != null) {
            statusClause = " AND status = :status ";
            params.addValue("status", status);
        }
        return jdbc.queryForList("SELECT " + SELECT_COLUMNS + """
                FROM tp_appauto_popup_rule
                WHERE project_id = :pid
                """ + statusClause + """
                ORDER BY created_at DESC, id DESC
                LIMIT :cap
                """, params).stream().map(AppautoPopupRuleServiceImpl::toView).toList();
    }

    @Override
    public AppautoPopupRuleView find(long ruleId) {
        return require(ruleId);
    }

    @Override
    @Audit(objectType = "appauto_popup_rule", action = "confirm", objectId = "#ruleId")
    public AppautoPopupRuleView confirm(Long operatorId, long ruleId) {
        requirePending(require(ruleId).status(), true);
        int flipped = jdbc.update("""
                UPDATE tp_appauto_popup_rule SET status = 2, updated_at = now()
                WHERE id = :id AND status = 1
                """, new MapSqlParameterSource("id", ruleId));
        if (flipped == 0) {
            throw new ServiceException("This rule draft was already handled, so this approval did not"
                    + " take effect - check the latest state on the popup rule approval desk page and"
                    + " retry", BizErrorCode.RESOURCE_CONFLICT)
                    .withMessageKey("appauto.popup.err.confirmAlreadyHandled");
        }
        return require(ruleId);
    }

    @Override
    @Audit(objectType = "appauto_popup_rule", action = "reject", objectId = "#ruleId")
    public void reject(Long operatorId, long ruleId) {
        requirePending(require(ruleId).status(), false);
        int flipped = jdbc.update("""
                UPDATE tp_appauto_popup_rule SET status = 3, updated_at = now()
                WHERE id = :id AND status = 1
                """, new MapSqlParameterSource("id", ruleId));
        if (flipped == 0) {
            throw new ServiceException("This rule draft was already handled, so this rejection did not"
                    + " take effect - check the latest state on the popup rule approval desk page and"
                    + " retry", BizErrorCode.RESOURCE_CONFLICT)
                    .withMessageKey("appauto.popup.err.rejectAlreadyHandled");
        }
    }


 
    private void requireGateOpen() {
        if (!configReader.popupRuleLearnEnabled()) {
            throw new ServiceException(DenialGuidanceFrame.switchClosedFeature("appauto.popupRuleLearn",
                    AppautoConfigReader.KEY_POPUP_RULE_LEARN), BizErrorCode.FORBIDDEN);
        }
    }

    
    private List<String> collectNonSensitiveImages(long taskId) {
        Object raw = frameBuffer.readFrames(taskId).get("frames");
        List<String> images = new ArrayList<>();
        if (raw instanceof List<?> frames) {
            for (Object f : frames) {
                if (f instanceof Map<?, ?> frame && !isSensitive(frame)) {
                    Object image = frame.get("image");
                    if (image instanceof String s && !s.isBlank()) {
                        images.add(s);
                    }
                }
            }
        }
        if (images.isEmpty()) {
            throw new ServiceException("This task has no learnable monitor frames (the frame ring is"
                    + " empty or expired, or every frame hit a sensitive step and is never sent to the"
                    + " model) - check the frame retention window under \"System settings -> APP"
                    + " automation -> Monitor frames\", or retry \"Learn from a failed task\" later",
                    BizErrorCode.NOT_FOUND)
                    .withMessageKey("appauto.popup.err.noLearnableFrames");
        }
        return images;
    }

    
    private static boolean isSensitive(Map<?, ?> frame) {
        Object v = frame.get("sensitive");
        return Boolean.TRUE.equals(v) || "1".equals(String.valueOf(v));
    }

    
    private String validateExchangeShape(Map<String, Object> response) {
        Object rule = response == null ? null : response.get("rule");
        if (!(rule instanceof Map<?, ?> ruleMap)) {
            throw new ServiceException("The popup recognition reply is missing the rule section"
                    + " (rule), so this learn run stored no draft - open the \"Popup rule approval"
                    + " desk\" page, click \"Learn from a failed task\" and retry the same task",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.popup.err.ruleMissing");
        }
        Object detect = ruleMap.get("detect");
        if (!(detect instanceof Map<?, ?> detectMap) || detectMap.isEmpty()) {
            throw new ServiceException("The popup recognition reply has an empty or non-object match"
                    + " features section (detect) - a rule without locators cannot be stored, so this"
                    + " learn run stored no draft - retry \"Learn from a failed task\" later",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.popup.err.detectMissing");
        }
        Object dismiss = ruleMap.get("dismiss");
        if (!(dismiss instanceof Map<?, ?> dismissMap)) {
            throw new ServiceException("The popup recognition reply is missing the dismissal section"
                    + " (dismiss) - a rule that knows the popup but not how to close it cannot be"
                    + " stored, so this learn run stored no draft - retry \"Learn from a failed task\""
                    + " later", BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.popup.err.dismissMissing");
        }
        String violation = UiActionContract.appActionViolation(String.valueOf(dismissMap.get("action")));
        if (violation != null) {
            throw new ServiceException("The popup dismissal action breaks the baseline: " + violation
                    + " - open the \"Popup rule approval desk\" page and retry \"Learn from a failed"
                    + " task\"", BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.popup.err.dismissActionRejected", violation);
        }
        if (!(dismissMap.get("target") instanceof Map<?, ?>) || ((Map<?, ?>) dismissMap.get("target")).isEmpty()) {
            throw new ServiceException("The popup dismissal action is missing its locator object"
                    + " (dismiss.target must be an object) - this learn run stored no draft - retry"
                    + " \"Learn from a failed task\" later", BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.popup.err.dismissTargetMissing");
        }
        try {
            return objectMapper.writeValueAsString(ruleMap);
        } catch (Exception e) {
            throw new ServiceException("Serializing the popup rule failed: " + e.getMessage()
                    + " - retry on the popup rule approval desk page later; if it keeps happening,"
                    + " contact the administrator", BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.popup.err.serializeFailed", e.getMessage());
        }
    }

    private String normalizeTitle(Object raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = String.valueOf(raw).trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.length() > TITLE_MAX_LEN ? trimmed.substring(0, TITLE_MAX_LEN) : trimmed;
    }

    private AppautoPopupRuleView require(long ruleId) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT " + SELECT_COLUMNS + """
                FROM tp_appauto_popup_rule WHERE id = :id
                """, new MapSqlParameterSource("id", ruleId));
        if (rows.isEmpty()) {
            throw new ServiceException("Popup rule draft " + ruleId + " does not exist (it may have"
                    + " been cleaned up) - check the drafts listed on the popup rule approval desk"
                    + " page and retry", BizErrorCode.NOT_FOUND)
                    .withMessageKey("appauto.popup.err.ruleNotFound", ruleId);
        }
        return toView(rows.get(0));
    }

    private static AppautoPopupRuleView toView(Map<String, Object> row) {
        return new AppautoPopupRuleView(
                ((Number) row.get("id")).longValue(),
                row.get("project_id") == null ? null : ((Number) row.get("project_id")).longValue(),
                row.get("source_task_id") == null ? null
                        : ((Number) row.get("source_task_id")).longValue(),
                (String) row.get("title"),
                (String) row.get("rule"),
                ((Number) row.get("status")).intValue(),
                (String) row.get("source"),
                row.get("created_at") == null ? null : String.valueOf(row.get("created_at")));
    }

    
    /**
     * Refuses a second decision on a draft that already left the pending state; the four
     * state x action branches keep their own locale keys so the shown sentence names the
     * exact current state and the action that did not take effect.
     */
    private void requirePending(int status, boolean approve) {
        if (status == STATUS_PENDING) {
            return;
        }
        String key = status == STATUS_CONFIRMED
                ? (approve ? "appauto.popup.err.confirmAlreadyStored"
                        : "appauto.popup.err.rejectAlreadyStored")
                : (approve ? "appauto.popup.err.confirmAlreadyRejected"
                        : "appauto.popup.err.rejectAlreadyRejected");
        String state = status == STATUS_CONFIRMED ? "already stored" : "already rejected";
        String action = approve ? "approval" : "rejection";
        throw new ServiceException("This rule draft is " + state + ", so this " + action + " cannot be"
                + " repeated - check the latest state on the popup rule approval desk page",
                BizErrorCode.RESOURCE_CONFLICT)
                .withMessageKey(key);
    }
}
