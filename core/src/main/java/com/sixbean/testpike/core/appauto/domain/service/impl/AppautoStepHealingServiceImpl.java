package com.sixbean.testpike.core.appauto.domain.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sixbean.testpike.common.pipeline.DenialGuidanceFrame;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.util.UiActionContract;
import com.sixbean.testpike.core.appauto.api.dto.AppautoAiSampleInput;
import com.sixbean.testpike.core.appauto.api.dto.AppautoStepSuggestionInput;
import com.sixbean.testpike.core.appauto.api.dto.AppautoStepSuggestionView;
import com.sixbean.testpike.core.appauto.domain.component.AppautoConfigReader;
import com.sixbean.testpike.core.appauto.domain.service.AppautoAiSampleService;
import com.sixbean.testpike.core.appauto.domain.service.AppautoStepHealingService;
import com.sixbean.testpike.core.audit.domain.component.Audit;
import com.sixbean.testpike.core.webelement.api.dto.WebElementAnchorInput;
import com.sixbean.testpike.core.webelement.api.dto.WebElementView;
import com.sixbean.testpike.core.webelement.domain.component.WebElementLifecycle;
import com.sixbean.testpike.core.webelement.domain.service.WebElementService;
import com.sixbean.testpike.core.webelement.domain.service.impl.WebElementServiceImpl;
import com.sixbean.testpike.core.executor.api.dto.ExecTaskInfo;
import com.sixbean.testpike.core.executor.domain.service.ExecTaskService;
import com.sixbean.testpike.core.script.api.dto.ScriptInfo;
import com.sixbean.testpike.core.script.domain.service.ScriptService;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;


@Service
public class AppautoStepHealingServiceImpl implements AppautoStepHealingService {

 
    static final int STATUS_PENDING = 1;
    static final int STATUS_ADOPTED = 2;
    static final int STATUS_REJECTED = 3;

    
    private static final int FAILURE_CLASS_UI_CHANGE = 2;

    // WE S2 object dimension. APP rows patch one step target inside a
    // case script; WEB rows replace a locator anchor on one ledger entry so
    // every referencing case heals together (design 2.3 / A3).
    static final String OBJECT_APP = "APP";
    static final String OBJECT_WEB = "WEB";

    private static final String SELECT_COLUMNS = """
            id, project_id, case_id, source_task_id, step_no, failure_class, anchor,
            source, proposed_action, proposed_target, reason, x, y, status,
            adopted_script_version, created_at, object_type, element_id, adopted_element_revision
            """;

    private final NamedParameterJdbcTemplate jdbc;
    private final ExecTaskService execTaskService;
    private final ScriptService scriptService;
    private final AppautoAiSampleService aiSampleService;
    private final AppautoConfigReader configReader;
    private final ObjectMapper objectMapper;
    private final WebElementService webElementService;

    public AppautoStepHealingServiceImpl(NamedParameterJdbcTemplate jdbc,
                                         ExecTaskService execTaskService,
                                         ScriptService scriptService,
                                         AppautoAiSampleService aiSampleService,
                                         AppautoConfigReader configReader,
                                         ObjectMapper objectMapper,
                                         WebElementService webElementService) {
        this.jdbc = jdbc;
        this.execTaskService = execTaskService;
        this.scriptService = scriptService;
        this.aiSampleService = aiSampleService;
        this.configReader = configReader;
        this.objectMapper = objectMapper;
        this.webElementService = webElementService;
    }

    @Override
    public long record(AppautoStepSuggestionInput input) {
        String objectType = normalizeType(input == null ? null : input.objectType());
        validate(input, objectType);
        ExecTaskInfo task = execTaskService.get(input.taskId());
        // Web rows re-point ONE ledger entry, so the entry must exist inside the
        // same project as the failing task (ownership is never taken on trust).
        if (OBJECT_WEB.equals(objectType)) {
            requireLedgerInProject(input.elementId(), task.projectId());
        }
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("pid", task.projectId())
                .addValue("cid", task.caseId())
                .addValue("srcTask", task.id())
                .addValue("stepNo", input.stepNo())
                .addValue("failureClass", input.failureClass())
                .addValue("anchor", input.anchor().trim())
                .addValue("source", normalize(input.source()))
                .addValue("action", input.proposedAction() == null
                        ? null : input.proposedAction().trim())
                .addValue("target", input.proposedTarget().trim())
                .addValue("reason", input.reason())
                .addValue("x", input.x())
                .addValue("y", input.y())
                .addValue("objType", objectType)
                .addValue("elemId", OBJECT_WEB.equals(objectType) ? input.elementId() : null);
        Long id = jdbc.queryForObject("""
                INSERT INTO tp_appauto_step_suggestion
                    (project_id, case_id, source_task_id, step_no, failure_class, anchor,
                     source, proposed_action, proposed_target, reason, x, y, status,
                     object_type, element_id)
                VALUES (:pid, :cid, :srcTask, :stepNo, :failureClass, :anchor,
                        :source, :action, :target, :reason, :x, :y, 1, :objType, :elemId)
                RETURNING id
                """, params, Long.class);
        return id == null ? 0L : id;
    }

    @Override
    public List<AppautoStepSuggestionView> list(long projectId, long caseId, Integer status,
                                                int limit) {
        int cap = Math.min(Math.max(limit, 1), 500);
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("pid", projectId)
                .addValue("cid", caseId)
                .addValue("cap", cap);
        String statusClause = "";
        if (status != null) {
            statusClause = " AND status = :status ";
            params.addValue("status", status);
        }
        return jdbc.queryForList("SELECT " + SELECT_COLUMNS + """
                FROM tp_appauto_step_suggestion
                WHERE project_id = :pid AND case_id = :cid
                """ + statusClause + """
                ORDER BY created_at DESC, id DESC
                LIMIT :cap
                """, params).stream().map(AppautoStepHealingServiceImpl::toView).toList();
    }

    @Override
    @Audit(objectType = "appauto_step_suggestion", action = "adopt", objectId = "#suggestionId")
    public AppautoStepSuggestionView adopt(Long operatorId, long suggestionId,
                                           Integer expectedScriptVersion) {
        if (!configReader.stepHealingEnabled()) {
            throw new ServiceException(DenialGuidanceFrame.switchClosedFeature("appauto.stepHealing",
                    AppautoConfigReader.KEY_STEP_HEALING), BizErrorCode.FORBIDDEN);
        }
        AppautoStepSuggestionView row = require(suggestionId);
        requirePending(row.status());
        if (OBJECT_WEB.equals(row.objectType())) {
            return adoptWeb(row, expectedScriptVersion);
        }
        ScriptInfo script = scriptService.getByCaseId(row.caseId());
        if (script == null) {
            throw new ServiceException("This case has no script yet, so the suggestion cannot be"
                    + " applied; please check the case in the step healing suggestions page, then"
                    + " generate the script again", BizErrorCode.NOT_FOUND)
                    .withMessageKey("appauto.healing.err.noScript");
        }
        if (expectedScriptVersion == null || expectedScriptVersion != script.version()) {
            throw new ServiceException("The script was changed by someone else; please refresh the"
                    + " step healing suggestions page and retry (current version "
                    + script.version() + ")", BizErrorCode.VERSION_CONFLICT)
                    .withMessageKey("appauto.healing.err.scriptVersionMoved", script.version());
        }
        String merged = mergeStep(script.actionJson(), row);
        ScriptInfo saved = scriptService.saveRepaired(row.caseId(), script.schemaVersion(), merged);

        MapSqlParameterSource casParams = new MapSqlParameterSource()
                .addValue("id", suggestionId)
                .addValue("ver", saved.version());
        int flipped = jdbc.update("""
                UPDATE tp_appauto_step_suggestion
                SET status = 2, adopted_script_version = :ver, updated_at = now()
                WHERE id = :id AND status = 1
                """, casParams);
        if (flipped == 0) {
            throw new ServiceException("This suggestion was already handled, so this adoption did"
                    + " not take effect; please refresh the suggestion list for its latest status",
                    BizErrorCode.RESOURCE_CONFLICT)
                    .withMessageKey("appauto.healing.err.adoptNotApplied");
        }
        backfillSample(row, saved);
        return require(suggestionId);
    }

    @Override
    @Audit(objectType = "appauto_step_suggestion", action = "reject", objectId = "#suggestionId")
    public void reject(Long operatorId, long suggestionId) {
        AppautoStepSuggestionView row = require(suggestionId);
        requirePending(row.status());
        int flipped = jdbc.update("""
                UPDATE tp_appauto_step_suggestion SET status = 3, updated_at = now()
                WHERE id = :id AND status = 1
                """, new MapSqlParameterSource("id", suggestionId));
        if (flipped == 0) {
            throw new ServiceException("This suggestion was already handled, so this rejection did"
                    + " not take effect; please refresh the suggestion list for its latest status",
                    BizErrorCode.RESOURCE_CONFLICT)
                    .withMessageKey("appauto.healing.err.rejectNotApplied");
        }
    }

    @Override
    public AppautoStepSuggestionView find(long suggestionId) {
        return require(suggestionId);
    }

    
    private AppautoStepSuggestionView require(long suggestionId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT " + SELECT_COLUMNS + """
                FROM tp_appauto_step_suggestion WHERE id = :id
                """, new MapSqlParameterSource("id", suggestionId));
        if (rows.isEmpty()) {
            throw new ServiceException("Healing suggestion id=" + suggestionId + " was not found;"
                    + " please refresh the suggestion list and confirm the row",
                    BizErrorCode.NOT_FOUND)
                    .withMessageKey("appauto.healing.err.suggestionNotFound", suggestionId);
        }
        return toView(rows.get(0));
    }

    
    private static AppautoStepSuggestionView toView(Map<String, Object> row) {
        return new AppautoStepSuggestionView(
                ((Number) row.get("id")).longValue(),
                row.get("project_id") == null ? null : ((Number) row.get("project_id")).longValue(),
                row.get("case_id") == null ? null : ((Number) row.get("case_id")).longValue(),
                row.get("source_task_id") == null ? null
                        : ((Number) row.get("source_task_id")).longValue(),
                ((Number) row.get("step_no")).intValue(),
                ((Number) row.get("failure_class")).intValue(),
                (String) row.get("anchor"),
                (String) row.get("source"),
                (String) row.get("proposed_action"),
                (String) row.get("proposed_target"),
                (String) row.get("reason"),
                row.get("x") == null ? null : ((Number) row.get("x")).intValue(),
                row.get("y") == null ? null : ((Number) row.get("y")).intValue(),
                ((Number) row.get("status")).intValue(),
                row.get("adopted_script_version") == null ? null
                        : ((Number) row.get("adopted_script_version")).intValue(),
                row.get("created_at") == null ? null : String.valueOf(row.get("created_at")),
                row.get("object_type") == null ? "APP" : (String) row.get("object_type"),
                row.get("element_id") == null ? null : ((Number) row.get("element_id")).longValue(),
                row.get("adopted_element_revision") == null ? null
                        : ((Number) row.get("adopted_element_revision")).intValue());
    }

    
    private void requirePending(int status) {
        if (status != STATUS_PENDING) {
            throw new ServiceException("This suggestion was already handled; each suggestion lands"
                    + " once, so please refresh the suggestion list for its latest status",
                    BizErrorCode.RESOURCE_CONFLICT)
                    .withMessageKey("appauto.healing.err.alreadyHandled");
        }
    }

    
    private String mergeStep(String actionJson, AppautoStepSuggestionView row) {
        JsonNode root = readJson(actionJson, "the case script action JSON");
        JsonNode steps = root.path("steps");
        if (!steps.isArray() || row.stepNo() < 1 || row.stepNo() > steps.size()) {
            int stepCount = steps.isArray() ? steps.size() : 0;
            throw new ServiceException("Suggestion step " + row.stepNo() + " does not match the"
                    + " script step count (" + stepCount + " steps); the script may have changed, so"
                    + " please refresh the suggestion list, reject this suggestion and create a new"
                    + " one from the latest version", BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.healing.err.stepOutOfRange", row.stepNo(), stepCount);
        }
        if (!(steps.get(row.stepNo() - 1) instanceof ObjectNode step)) {
            throw new ServiceException("The target step of this suggestion has an unexpected"
                    + " structure, so the candidate locator cannot be merged; please reject the"
                    + " suggestion in the suggestion list and run the capture again", BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.healing.err.targetStepMalformed");
        }
        step.set("action", objectMapper.getNodeFactory().textNode(row.proposedAction()));
        step.set("target", readJson(row.proposedTarget(), "the candidate locator strategy"));
        try {
            return objectMapper.writeValueAsString(root);
        } catch (Exception e) {
            throw new ServiceException("Failed to serialize the action JSON after merging the"
                    + " candidate fix: " + e.getMessage() + "; please reject the suggestion and run"
                    + " the capture again in the suggestion list", BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.healing.err.serializeFailed", e.getMessage());
        }
    }

 
    private void backfillSample(AppautoStepSuggestionView row, ScriptInfo saved) {
        if (row.x() == null || row.y() == null) {
            return;
        }
        aiSampleService.recordSample(new AppautoAiSampleInput(row.projectId(), row.caseId(),
                null, row.stepNo(), row.anchor(), row.source(), "confirmed", row.x(), row.y(),
                row.sourceTaskId()));
    }

    private JsonNode readJson(String json, String what) {
        try {
            JsonNode node = objectMapper.readTree(json);
            if (node == null || !node.isObject()) {
                throw new ServiceException(what + " is not a JSON object and cannot be parsed;"
                        + " please submit a JSON object (example: {\"resourceId\":\"...\"})",
                        BizErrorCode.VALIDATION_ERROR)
                        .withMessageKey("appauto.healing.err.notJsonObject", what);
            }
            return node;
        } catch (ServiceException e) {
            throw e;
        } catch (Exception e) {
            throw new ServiceException("Failed to parse " + what + ": " + e.getMessage()
                    + "; please reject the suggestion in the suggestion list and run the capture again",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.healing.err.jsonParseFailed", what, e.getMessage());
        }
    }

    private void validate(AppautoStepSuggestionInput input, String objectType) {
        if (input == null) {
            throw new ServiceException("The suggestion payload is empty, so no record can be"
                    + " created; please start a healing capture from a failed task in the"
                    + " execution center page", BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.healing.err.inputRequired");
        }
        if (!OBJECT_APP.equals(objectType) && !OBJECT_WEB.equals(objectType)) {
            throw new ServiceException("Invalid suggestion object type \"" + objectType
                    + "\"; please submit APP or WEB in the suggestion form", BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.healing.err.objectTypeInvalid", objectType);
        }
        if (input.taskId() == null) {
            throw new ServiceException("The suggestion has no execution task id, so the case"
                    + " ownership cannot be verified and the record was refused; please start the"
                    + " capture from a failed task in the execution center page",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.healing.err.taskIdRequired");
        }
        if (input.stepNo() == null || input.stepNo() < 1) {
            throw new ServiceException("Invalid suggestion step " + input.stepNo()
                    + "; steps start at 1 and follow the action JSON array order, so please submit"
                    + " the failed step number in the suggestion form", BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.healing.err.stepNoInvalid", input.stepNo());
        }
        if (input.failureClass() == null) {
            throw new ServiceException("The failure class is missing; please choose one (1 = product"
                    + " defect, 2 = suspected UI change, 3 = environment) and submit again in the"
                    + " suggestion form",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.healing.err.failureClassRequired");
        }
        if (input.failureClass() != FAILURE_CLASS_UI_CHANGE) {
            throw new ServiceException("Only failures with a suspected UI change (a locator or"
                    + " script problem) can enter a healing suggestion; the current class is \""
                    + failureClassWords(input.failureClass()) + "\", which would hide a real defect,"
                    + " so please log the defect instead", BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.healing.err.failureClassNotHealable",
                            failureClassWords(input.failureClass()));
        }
        if (input.anchor() == null || input.anchor().isBlank()) {
            throw new ServiceException("The failed-step anchor signature is missing (the"
                    + " same-screen anchor feeds both sampling and replay, so a suggestion without"
                    + " it is unusable); please run the capture again in the suggestions page to"
                    + " obtain an anchor, then create the record", BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.healing.err.anchorRequired");
        }
        String source = normalize(input.source());
        if (!AppautoAiSampleServiceImpl.HIT_SOURCES.contains(source)) {
            throw new ServiceException("Invalid candidate source in the suggestion form; please"
                    + " use one of vision / a11y / cache / manual / dom in the source field",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.healing.err.sourceInvalid", input.source());
        }
        if (OBJECT_WEB.equals(objectType)) {
            validateWebAnchor(input);
        } else if (input.proposedAction() == null || input.proposedAction().isBlank()
                || !UiActionContract.isBaselineVerb(input.proposedAction().trim())) {
            throw new ServiceException("Candidate action \"" + input.proposedAction()
                    + "\" is not an app.* IR baseline verb; please pick an app.-prefixed verb from"
                    + " the action vocabulary (for example app.tap)", BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.healing.err.actionNotBaseline",
                            input.proposedAction());
        }
        if (input.proposedTarget() == null || input.proposedTarget().isBlank()) {
            throw new ServiceException("The candidate locator strategy is missing (adoption"
                    + " replaces the step target with it); please open the failed-step details in"
                    + " the suggestions page and run the capture again",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.healing.err.targetRequired");
        }
        readJson(input.proposedTarget(), "the candidate locator strategy");
    }

    private String failureClassWords(Integer failureClass) {
        return switch (failureClass) {
            case 1 -> "product defect";
            case 3 -> "environment issue";
            default -> "unknown (valid values 1/2/3)";
        };
    }

    /** Normalize the optional object dimension; legacy callers keep APP shape. */
    private String normalizeType(String objectType) {
        return objectType == null || objectType.isBlank()
                ? OBJECT_APP : objectType.trim().toUpperCase();
    }

    /** Ledger entry must exist (404 via the ledger door) and live in the task's project. */
    private void requireLedgerInProject(Long elementId, long taskProjectId) {
        WebElementView element = webElementService.findById(elementId);
        if (element.projectId() == null || element.projectId() != taskProjectId) {
            throw new ServiceException("The element-repair ledger entry and the failed task belong"
                    + " to different projects, so the record was refused (re-anchoring across"
                    + " projects is not allowed); please start it from the image element library page"
                    + " after switching the project in the top bar", BizErrorCode.FORBIDDEN)
                    .withMessageKey("appauto.healing.err.crossProjectRefused");
        }
    }

    /** Web-shape record gate: a ledger target, an in-domain anchor, and NO action edit
     * (red line 1 — an element repair may only re-point the locator). */
    private void validateWebAnchor(AppautoStepSuggestionInput input) {
        if (input.elementId() == null) {
            throw new ServiceException("The element-repair suggestion has no ledger entry id"
                    + " (re-anchoring changes only that entry in the image element library, and"
                    + " every referencing case benefits); please select the entry on that page and"
                    + " start the repair", BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.healing.err.elementIdRequired");
        }
        if (input.proposedAction() != null && !input.proposedAction().isBlank()) {
            throw new ServiceException("An element-repair suggestion may only re-point the"
                    + " locator and must not change the step action (received \""
                    + input.proposedAction().trim() + "\"); please keep the action and change only"
                    + " the locator, or edit the step itself to change the action",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.healing.err.actionNotAllowedForElement",
                            input.proposedAction().trim());
        }
        JsonNode target = readJson(input.proposedTarget(), "the candidate locator anchor");
        String type = target.path("type").asText("").trim().toLowerCase();
        if (!WebElementServiceImpl.ANCHOR_TYPES.contains(type)) {
            throw new ServiceException("Candidate anchor type \""
                    + (type.isEmpty() ? "empty" : type) + "\" is not supported by the page element"
                    + " library; please use a supported type (the entry form lists the options)",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.healing.err.anchorTypeInvalid",
                            type.isEmpty() ? "empty" : type);
        }
        if (target.path("value").asText("").isBlank()) {
            throw new ServiceException("The candidate anchor value is empty (type " + type
                    + "); please fill in the locator expression for that entry in the image element"
                    + " library", BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.healing.err.anchorValueRequired", type);
        }
    }

    /**
     * Web adoption (four doors shared with APP, no fork): switch gate + pending gate
     * already passed upstream; the ledger optimistic lock is the revision token, the
     * approved anchor lands FIRST (runtime tries top-down) with equivalent old copies
     * de-duplicated; a candidate/stale entry revives to confirmed; the adopted ledger
     * revision backfills the board row as the audit trail.
     */
    private AppautoStepSuggestionView adoptWeb(AppautoStepSuggestionView row,
                                               Integer expectedRevision) {
        WebElementView element = webElementService.findById(row.elementId());
        WebElementAnchorInput proposed = parseAnchor(row.proposedTarget());
        List<WebElementAnchorInput> merged = new ArrayList<>();
        merged.add(proposed);
        for (WebElementAnchorInput anchor : element.anchors()) {
            boolean sameAnchor = anchor.type() != null
                    && anchor.type().equalsIgnoreCase(proposed.type())
                    && Objects.equals(anchor.value(), proposed.value());
            if (!sameAnchor) {
                merged.add(anchor);
            }
        }
        // Optimistic-lock comparison single point = the ledger revision token (shared
        // 40901 wording). A null expectation is refused as stale: fail-closed, same
        // posture the APP branch keeps for a missing script version.
        WebElementView updated = webElementService.updateAnchors(element.id(), merged,
                expectedRevision == null ? -1 : expectedRevision);
        if (element.state() == WebElementLifecycle.CANDIDATE
                || element.state() == WebElementLifecycle.STALE) {
            updated = webElementService.changeState(element.id(),
                    WebElementLifecycle.CONFIRMED, updated.revision());
        }
        int flipped = jdbc.update("""
                UPDATE tp_appauto_step_suggestion
                SET status = 2, adopted_element_revision = :rev, updated_at = now()
                WHERE id = :id AND status = 1
                """, new MapSqlParameterSource().addValue("id", row.id())
                        .addValue("rev", updated.revision()));
        if (flipped == 0) {
            throw new ServiceException("This suggestion was already handled, so this adoption did"
                    + " not take effect; please refresh the suggestion list for its latest status",
                    BizErrorCode.RESOURCE_CONFLICT)
                    .withMessageKey("appauto.healing.err.adoptNotApplied");
        }
        return require(row.id());
    }

    /** Anchor JSON on the board row → ledger anchor input (ledger validates again). */
    private WebElementAnchorInput parseAnchor(String targetJson) {
        JsonNode target = readJson(targetJson, "the candidate locator anchor");
        return new WebElementAnchorInput(
                target.path("type").asText("").trim().toLowerCase(),
                target.path("value").asText("").trim(),
                target.path("strength").isNumber() ? target.path("strength").asDouble() : null,
                target.path("note").isTextual() ? target.path("note").asText() : null);
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase();
    }
}
