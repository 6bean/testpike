package com.sixbean.testpike.core.apitest.domain.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.core.apitest.domain.component.ApiRunEventTrail;
import com.sixbean.testpike.core.apitest.domain.component.ApiRunRefusals;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.apitest.api.dto.ApiRunExchangeView;
import com.sixbean.testpike.core.apitest.api.dto.ApiRunInfo;
import com.sixbean.testpike.core.apitest.api.dto.DraftRunCreateInput;
import com.sixbean.testpike.core.apitest.api.dto.ResponseCompareView;
import com.sixbean.testpike.core.apitest.api.dto.RunCreateInput;
import com.sixbean.testpike.core.apitest.domain.component.ApiTestEnvelopeAssembler;
import com.sixbean.testpike.core.apitest.domain.component.ApiTestEnvGuard;
import com.sixbean.testpike.core.apitest.domain.component.ApiTemplateVariableGate;
import com.sixbean.testpike.core.apitest.domain.component.ApiVarPoolSupport;
import com.sixbean.testpike.core.apitest.domain.component.ResponseCompareMode;
import com.sixbean.testpike.core.apitest.domain.component.ResponseCompareSupport;
import com.sixbean.testpike.core.apitest.domain.component.ResponseDiffEntry;
import com.sixbean.testpike.core.apitest.domain.component.ResponseDiffKernel;
import com.sixbean.testpike.core.apitest.domain.component.ResponseSnapshotBody;
import com.sixbean.testpike.core.apitest.domain.service.ApiRunService;
import com.sixbean.testpike.core.apitest.infrastructure.dataobject.ApiRunRow;
import com.sixbean.testpike.core.audit.domain.component.Audit;
import com.sixbean.testpike.core.common.domain.component.DigestHex;
import com.sixbean.testpike.core.executor.api.dto.ExecStepSnapshotView;
import com.sixbean.testpike.core.executor.domain.component.ExecStepSnapshotSupport;
import com.sixbean.testpike.core.executor.domain.service.ExecTaskService;
import org.springframework.context.annotation.Lazy;
import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Set;


@Service
public class ApiRunServiceImpl implements ApiRunService {

    private static final Set<Integer> RUN_STATUSES = Set.of(0, 1, 2, 3, 4);
    private static final int MAX_ARTIFACT_REF = 500;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final NamedParameterJdbcTemplate namedJdbc;
    private final ApiTestEnvelopeAssembler envelopeAssembler;
    private final ApiVarPoolSupport apiVarPoolSupport;
    private final ApiTestEnvGuard envGuard;
    private final ExecTaskService execTaskService;
    private final ExecStepSnapshotSupport execStepSnapshotSupport;
    private final ApiRunEventTrail eventTrail;
    private final ApiTemplateVariableGate templateVariableGate;

    public ApiRunServiceImpl(NamedParameterJdbcTemplate namedJdbc,
                             ApiTestEnvelopeAssembler envelopeAssembler,
                             ApiVarPoolSupport apiVarPoolSupport,
                             ApiTestEnvGuard envGuard,
                             @Lazy ExecTaskService execTaskService,
                             ExecStepSnapshotSupport execStepSnapshotSupport,
                             ApiRunEventTrail eventTrail,
                             ApiTemplateVariableGate templateVariableGate) {
        this.namedJdbc = namedJdbc;
        this.envelopeAssembler = envelopeAssembler;
        this.apiVarPoolSupport = apiVarPoolSupport;
        this.envGuard = envGuard;
        this.execTaskService = execTaskService;
        this.execStepSnapshotSupport = execStepSnapshotSupport;
        this.eventTrail = eventTrail;
        this.templateVariableGate = templateVariableGate;
    }

    @Override
    @Transactional
    @Audit(objectType = "apitestRun", action = "create", after = "#result")
    public ApiRunInfo create(Long operatorId, RunCreateInput input) {
        if (input == null || input.requestId() == null || input.requestId() <= 0) {
            throw new ServiceException(ApiRunRefusals.runRequestMissing(
                    input == null ? null : input.requestId()), BizErrorCode.VALIDATION_ERROR);
        }
        Long projectScoped = requestProject(input.requestId());
        Long envId = input.envId();
        // Host-whitelist precondition guard (SSRF red line) now shared with
        // collection runs via ApiTestEnvGuard — single source, same message.
        envGuard.requireSameProject(envId, projectScoped);
        Long id = namedJdbc.queryForObject("""
                INSERT INTO tp_apitest_run (request_id, env_id, status, created_by)
                VALUES (:requestId, :envId, 0, :operatorId) RETURNING id
                """, new MapSqlParameterSource()
                .addValue("requestId", input.requestId())
                .addValue("envId", envId)
                .addValue("operatorId", operatorId), Long.class);
        return dispatchRow(id, input.requestId(), envId, "saved");
    }

    @Override
    @Transactional
    @Audit(objectType = "apitestRun", action = "createDraft", after = "#result")
    public ApiRunInfo createDraft(Long operatorId, DraftRunCreateInput input) {
        if (input == null || input.requestId() == null || input.requestId() <= 0) {
            throw new ServiceException(ApiRunRefusals.runRequestMissing(
                    input == null ? null : input.requestId()), BizErrorCode.VALIDATION_ERROR);
        }
        // Storage shape only: the semantic checks (method/path present, JSON object)
        // live at the single assembly point so preview and dispatch cannot diverge.
        JsonNode draft = parseDraftObject(input.draftJson(), input.requestId());
        Long projectScoped = requestProject(input.requestId());
        Long envId = input.envId();
        envGuard.requireSameProject(envId, projectScoped);
        // The definition row is never touched: the frozen payload rides this run row
        // only, so a draft run leaves zero trace on the saved request (zero-write on
        // an unchanged save stays exactly as it was).
        Long id = namedJdbc.queryForObject("""
                INSERT INTO tp_apitest_run (request_id, env_id, status, source, draft_snapshot, created_by)
                VALUES (:requestId, :envId, 0, 'draft', CAST(:draft AS jsonb), :operatorId) RETURNING id
                """, new MapSqlParameterSource()
                .addValue("requestId", input.requestId())
                .addValue("envId", envId)
                .addValue("draft", draft.toString())
                .addValue("operatorId", operatorId), Long.class);
        return dispatchRow(id, input.requestId(), envId, "draft");
    }

    @Override
    public com.sixbean.testpike.core.apitest.api.dto.ApiRunPreviewView previewDraft(DraftRunCreateInput input) {
        if (input == null || input.requestId() == null || input.requestId() <= 0) {
            throw new ServiceException(ApiRunRefusals.runRequestMissing(
                    input == null ? null : input.requestId()), BizErrorCode.VALIDATION_ERROR);
        }
        JsonNode draft = parseDraftObject(input.draftJson(), input.requestId());
        String method = draft.path("method").asText("").trim();
        String urlPath = draft.path("urlPath").asText("").trim();
        if (method.isEmpty() || urlPath.isEmpty()) {
            throw new ServiceException(ApiRunRefusals.previewIncomplete(method, urlPath),
                    BizErrorCode.VALIDATION_ERROR);
        }
        // Same ownership guard as a real run: a preview of another project's
        // environment must not resolve that environment's base URL or variables.
        envGuard.requireSameProject(input.envId(), requestProject(input.requestId()));
        return envelopeAssembler.previewDraft(input.requestId(), input.envId(), draft.toString());
    }

    private JsonNode parseDraftObject(String draftJson, long requestId) {
        if (draftJson == null || draftJson.isBlank()) {
            throw new ServiceException(ApiRunRefusals.draftPayloadMissingForRequest(requestId),
                    BizErrorCode.VALIDATION_ERROR);
        }
        try {
            JsonNode node = MAPPER.readTree(draftJson);
            if (node != null && node.isObject()) {
                return node;
            }
        } catch (Exception e) {
            // fall through to the named refusal below
        }
        throw new ServiceException(ApiRunRefusals.draftPayloadMissingForRequest(requestId),
                BizErrorCode.VALIDATION_ERROR);
    }

    /**
     * Shared tail for saved and draft runs: assemble once through the single
     * envelope builder, hand the envelope to the executor queue, and record the
     * honest no-environment reason on the row when nothing was dispatched.
     */
    private ApiRunInfo dispatchRow(long runId, long requestId, Long envId, String source) {
        if (envId != null) {
            // Template variables are matched against the selected environment's
            // parameter map and its data pool before the envelope is built: an
            // unresolvable {{ENV:}}/{{DATA:}} reference would otherwise leave as a
            // literal placeholder and fail inside the executor with no visible cause.
            templateVariableGate.requireDispatchable(runId);
            ApiTestEnvelopeAssembler.DispatchPayload payload = envelopeAssembler.assemble(runId);
            execTaskService.createApiTestRun(payload.projectId(), payload.envelopeJson());
            eventTrail.runDispatched(runId, requestId);
            return new ApiRunInfo(runId, requestId, envId, 0, null, "[]", "", "", source);
        }
        // No environment = nothing to dispatch against. Record the honest reason on
        // the row so the run never masquerades as "still queued" (R63 three-part
        // guidance: the missing input, where to fix it, what to click next).
        String reason = ApiRunRefusals.envMissing();
        namedJdbc.update("UPDATE tp_apitest_run SET error_msg = :msg WHERE id = :id",
                new MapSqlParameterSource().addValue("msg", reason).addValue("id", runId));
        return new ApiRunInfo(runId, requestId, envId, 0, null, "[]", "", reason, source);
    }

    @Override
    public ApiRunInfo get(long runId) {
        List<ApiRunInfo> rows = queryRows(" WHERE r.id = :id", new MapSqlParameterSource("id", runId));
        return rows.stream().findFirst()
                .orElseThrow(() -> new ServiceException(ApiRunRefusals.runRecordMissing(runId), BizErrorCode.NOT_FOUND));
    }

    @Override
    public List<ApiRunInfo> listByRequest(long requestId) {
        return queryRows(" WHERE r.request_id = :requestId ORDER BY r.created_at DESC, r.id DESC",
                new MapSqlParameterSource("requestId", requestId))
                .stream().toList();
    }

    @Override
    @Audit(objectType = "apitestRun", action = "result", objectId = "#runId")
    public ApiRunInfo recordResult(long runId, int status, Long durationMs, String assertDetailJson,
                                   String artifactRef, String errorMsg) {
        return doRecordResult(runId, status, durationMs, assertDetailJson, artifactRef, errorMsg, null);
    }

    @Override
    @Audit(objectType = "apitestRun", action = "result", objectId = "#runId")
    public ApiRunInfo recordResult(long runId, int status, Long durationMs, String assertDetailJson,
                                   String artifactRef, String errorMsg, String storedVarsJson) {
        return doRecordResult(runId, status, durationMs, assertDetailJson, artifactRef,
                errorMsg, storedVarsJson);
    }

    private ApiRunInfo doRecordResult(long runId, int status, Long durationMs,
                                      String assertDetailJson, String artifactRef,
                                      String errorMsg, String storedVarsJson) {
        if (!RUN_STATUSES.contains(status)) {
            throw new ServiceException(ApiRunRefusals.statusUnsupported(status),
                    BizErrorCode.VALIDATION_ERROR);
        }
        get(runId);
        String detail = normalizeDetail(assertDetailJson);
        String ref = artifactRef == null ? "" : artifactRef.trim();
        if (ref.length() > MAX_ARTIFACT_REF) {
            throw new ServiceException(ApiRunRefusals.artifactRefTooLong(MAX_ARTIFACT_REF,
                    ref.length()), BizErrorCode.VALIDATION_ERROR);
        }
        namedJdbc.update("""
                UPDATE tp_apitest_run
                   SET status = :status, duration_ms = :durationMs,
                       assert_detail = :detail::jsonb, artifact_ref = :ref,
                       error_msg = :errorMsg
                 WHERE id = :id
                """, new MapSqlParameterSource()
                .addValue("status", status)
                .addValue("durationMs", durationMs)
                .addValue("detail", detail)
                .addValue("ref", ref)
                .addValue("errorMsg", errorMsg == null ? "" : errorMsg)
                .addValue("id", runId));
        if (storedVarsJson != null && !storedVarsJson.isBlank() && !"{}".equals(storedVarsJson)) {
            Map<String, Object> anchor = namedJdbc.queryForMap("""
                    SELECT c.id AS collectionId, c.project_id AS projectId
                      FROM tp_apitest_run r
                      JOIN tp_apitest_request q ON q.id = r.request_id
                      JOIN tp_apitest_collection c ON c.id = q.collection_id
                     WHERE r.id = :runId
                    """, new MapSqlParameterSource("runId", runId));
            String collectionPart = apiVarPoolSupport.collectionPart(storedVarsJson);
            if (!"{}".equals(collectionPart)) {
                namedJdbc.update("""
                        UPDATE tp_apitest_collection
                           SET vars_json = vars_json || :vars::jsonb, updated_at = now()
                         WHERE id = :collectionId
                        """, new MapSqlParameterSource()
                        .addValue("vars", collectionPart)
                        .addValue("collectionId", anchor.get("collectionId")));
            }
            apiVarPoolSupport.globalPart(storedVarsJson).forEach((key, storedValue) ->
                    namedJdbc.update("""
                            INSERT INTO tp_apitest_global_var (project_id, var_key, var_value)
                            VALUES (:projectId, :key, :value)
                            ON CONFLICT (project_id, var_key)
                            DO UPDATE SET var_value = EXCLUDED.var_value, updated_at = now()
                            """, new MapSqlParameterSource()
                            .addValue("projectId", anchor.get("projectId"))
                            .addValue("key", key)
                            .addValue("value", storedValue)));
        }
        if (status == 2 || status == 3 || status == 4) {
            // Terminal frame of the tail drawer: state, elapsed time, assertion
            // summary and the names of contributed variables (values never leave
            // the variable pool — this read face stays credential-free).
            String requestLabel = "";
            try {
                requestLabel = namedJdbc.queryForObject(
                        "SELECT q.name FROM tp_apitest_run r"
                                + " JOIN tp_apitest_request q ON q.id = r.request_id"
                                + " WHERE r.id = :id",
                        new MapSqlParameterSource("id", runId), String.class);
            } catch (RuntimeException noLabel) {
                requestLabel = "";
            }
            eventTrail.runFinished(runId, requestLabel, status, durationMs, detail, storedVarsJson);
            if (status != 2 && errorMsg != null && !errorMsg.isBlank()) {
                eventTrail.runFailed(runId, requestLabel, errorMsg);
            }
        }
        return get(runId);
    }

    @Override
    @Audit(objectType = "apitestRun", action = "delete", objectId = "#runId")
    public void delete(Long operatorId, long runId) {
        get(runId);
        namedJdbc.update("DELETE FROM tp_apitest_run WHERE id = :id",
                new MapSqlParameterSource("id", runId));
    }

    @Override
    public void clearUnpromoted(long requestId) {
        namedJdbc.update("""
                DELETE FROM tp_apitest_run
                 WHERE request_id = :requestId
                   AND NOT EXISTS (SELECT 1 FROM tp_apitest_request q
                                    WHERE q.id = tp_apitest_run.request_id
                                      AND q.promoted_case_id IS NOT NULL)
                """, new MapSqlParameterSource("requestId", requestId));
    }

    @Override
    public ResponseCompareView compare(long leftRunId, long rightRunId) {
        // Existence first (404 reuses get()'s single verdict vocabulary), then
        // honest snapshot availability — a run that never dispatched or that
        // recorded no step-1 response is "nothing to compare" (400), never a
        // fabricated empty diff.
        get(leftRunId);
        get(rightRunId);
        ResponseSnapshotBody left = readResponseBody(leftRunId);
        ResponseSnapshotBody right = readResponseBody(rightRunId);

        ResponseCompareMode mode = ResponseCompareSupport.detectMode(left.body(), right.body());
        String leftSha = DigestHex.sha256(left.body() == null ? "" : left.body());
        String rightSha = DigestHex.sha256(right.body() == null ? "" : right.body());
        List<ResponseDiffEntry> entries = switch (mode) {
            case JSON -> ResponseDiffKernel.diff(left.body(), right.body());
            case TEXT -> ResponseCompareSupport.textLineDiff(left.body(), right.body());
            case BINARY -> List.of();
        };
        return new ResponseCompareView(mode, left.truncated(), right.truncated(),
                leftSha, rightSha, entries);
    }

    /**
     * Exchange read path: run → newest task_type=4 dispatch row (reverse lookup
     * on action_json.runId, the same key the result finalizer writes) → step-1
     * snapshot. Payloads come back as the stored sanitized JSON text, so masked
     * header values are never unmasked here.
     */
    @Override
    public ApiRunExchangeView exchange(long runId) {
        get(runId);
        Long taskId = findDispatchTaskId(runId);
        if (taskId == null) {
            throw new ServiceException(ApiRunRefusals.exchangeNoDispatch(runId),
                    BizErrorCode.VALIDATION_ERROR);
        }
        ExecStepSnapshotView step = execStepSnapshotSupport.listSnapshots(taskId)
                .stream()
                .filter(snapshot -> snapshot.stepNo() == 1)
                .findFirst()
                .orElseThrow(() -> new ServiceException(
                        ApiRunRefusals.exchangeSnapshotMissing(runId),
                        BizErrorCode.VALIDATION_ERROR));
        return new ApiRunExchangeView(taskId, step.request(), step.response(),
                step.assertions(), step.truncated(), step.rawBytes());
    }

    /**
     * Offline re-judge: the assertion rows are judged against the response an
     * earlier run recorded, without touching the target again. This service
     * never decides rows itself — it freezes the snapshot (status / url /
     * headers / body / duration) next to the submitted rows into a judge-only
     * envelope and queues it as an ordinary API run task, so the executor's row
     * judge stays the single verdict source and the outcome rides the shared
     * finalizer like any online hop.
     */
    @Override
    @Transactional
    @Audit(objectType = "apitestRun", action = "rejudge", after = "#result")
    public ApiRunInfo rejudge(Long operatorId, long sourceRunId, String assertionsJson) {
        ApiRunInfo source = get(sourceRunId);
        ExecStepSnapshotView step = rejudgeSnapshot(sourceRunId);
        JsonNode recorded = readSnapshotJson(step.response(), sourceRunId);
        JsonNode assertions = parseAssertions(assertionsJson, step.assertions());
        long requestId = source.requestId();
        Long envId = source.envId();
        Long id = namedJdbc.queryForObject("""
                INSERT INTO tp_apitest_run (request_id, env_id, status, source, created_by)
                VALUES (:requestId, :envId, 0, 'rejudge', :operatorId) RETURNING id
                """, new MapSqlParameterSource()
                .addValue("requestId", requestId)
                .addValue("envId", envId)
                .addValue("operatorId", operatorId), Long.class);
        ObjectNode envelope = MAPPER.createObjectNode();
        envelope.put("runId", id);
        ObjectNode spec = envelope.putObject("judgeOnly");
        spec.put("status", recorded.path("status").asInt(0));
        spec.put("url", recorded.path("url").asText(""));
        spec.put("durationMs", source.durationMs() == null ? 0 : source.durationMs());
        JsonNode headers = recorded.path("headers");
        spec.set("headers", headers.isObject() ? headers : MAPPER.createObjectNode());
        spec.put("body", bodyText(recorded.path("body")));
        spec.set("assertions", assertions);
        execTaskService.createApiTestRun(requestProject(requestId), envelope.toString());
        eventTrail.runDispatched(id, requestId);
        return new ApiRunInfo(id, requestId, envId, 0, null, "[]", "", "", "rejudge");
    }

    /** Step-1 snapshot of a run, or the honest "nothing to re-judge" refusal. */
    private ExecStepSnapshotView rejudgeSnapshot(long runId) {
        Long taskId = findDispatchTaskId(runId);
        if (taskId == null) {
            throw new ServiceException(ApiRunRefusals.rejudgeSnapshotMissing(runId),
                    BizErrorCode.VALIDATION_ERROR);
        }
        return execStepSnapshotSupport.listSnapshots(taskId).stream()
                .filter(snapshot -> snapshot.stepNo() == 1)
                .findFirst()
                .orElseThrow(() -> new ServiceException(ApiRunRefusals.rejudgeSnapshotMissing(runId),
                        BizErrorCode.VALIDATION_ERROR));
    }

    private JsonNode readSnapshotJson(String raw, long runId) {
        if (raw == null || raw.isBlank()) {
            throw new ServiceException(ApiRunRefusals.rejudgeSnapshotMissing(runId),
                    BizErrorCode.VALIDATION_ERROR);
        }
        try {
            JsonNode node = MAPPER.readTree(raw);
            if (node != null && node.isObject()) {
                return node;
            }
        } catch (Exception e) {
            // fall through to the named refusal below
        }
        throw new ServiceException(ApiRunRefusals.rejudgeSnapshotMissing(runId),
                BizErrorCode.VALIDATION_ERROR);
    }

    /**
     * Submitted rows win; an empty submission falls back to the rows recorded on
     * the snapshot so a bare "re-judge" click still works. Either way the result
     * must be an assertion array — anything else is refused with the submitted
     * prefix echoed (R63).
     */
    private JsonNode parseAssertions(String submitted, String recorded) {
        String raw = submitted == null || submitted.isBlank() ? recorded : submitted;
        if (raw == null || raw.isBlank()) {
            return MAPPER.createArrayNode();
        }
        try {
            JsonNode node = MAPPER.readTree(raw);
            if (node != null && node.isArray()) {
                return node;
            }
        } catch (Exception e) {
            // fall through to the named refusal below
        }
        throw new ServiceException(ApiRunRefusals.rejudgeAssertionsInvalid(raw),
                BizErrorCode.VALIDATION_ERROR);
    }

    /** Structured JSON bodies keep their JSON text; scalar bodies keep raw text. */
    private String bodyText(JsonNode body) {
        if (body == null || body.isMissingNode() || body.isNull()) {
            return "";
        }
        return body.isContainerNode() ? body.toString() : body.asText();
    }

    /**
     * Read path: run → the newest task_type=4 dispatch row (reverse lookup on
     * action_json.runId, the same key ApiRunResultFinalizer writes) → step-1
     * response snapshot through ExecStepSnapshotSupport.listSnapshots (shared
     * gunzip path, no second decompression implementation).
     */
    private ResponseSnapshotBody readResponseBody(long runId) {
        Long taskId = findDispatchTaskId(runId);
        if (taskId == null) {
            throw new ServiceException(ApiRunRefusals.noDispatchSnapshot(runId),
                    BizErrorCode.VALIDATION_ERROR);
        }
        ExecStepSnapshotView step = execStepSnapshotSupport.listSnapshots(taskId)
                .stream()
                .filter(snapshot -> snapshot.stepNo() == 1)
                .findFirst()
                .orElseThrow(() -> new ServiceException(
                        ApiRunRefusals.missingResponseRecord(runId),
                        BizErrorCode.VALIDATION_ERROR));
        return new ResponseSnapshotBody(extractBody(runId, step), step.truncated());
    }

    /**
     * Newest dispatch task of a run, or null when the run never dispatched
     * (no environment) or its dispatch row was recycled. Single reverse-lookup
     * used by both the compare path and the exchange path.
     */
    private Long findDispatchTaskId(long runId) {
        List<Long> taskIds = namedJdbc.query("""
                SELECT id FROM tp_exec_task
                 WHERE task_type = 4
                   AND action_json::jsonb ->> 'runId' = :runId
                 ORDER BY id DESC LIMIT 1
                """, new MapSqlParameterSource("runId", String.valueOf(runId)),
                (rs, rowNum) -> rs.getLong(1));
        return taskIds.isEmpty() ? null : taskIds.get(0);
    }

    /**
     * response column shape = {status,url,headers,body} (collected by the
     * executor's api_runner); the body field is the compare input.
     * <p>The write path runs bodies through SnapshotJsonSanitizer, which parses
     * a JSON string body into structured storage (searchable, TC-V1-01). On
     * read-back a container node's asText() is empty, so the node must be
     * re-serialized to JSON text before the tri-state decision — otherwise
     * structured JSON is misclassified into the TEXT lane (false negative).
     * Scalar string bodies keep their original text.
     */
    private String extractBody(long runId, ExecStepSnapshotView snapshot) {
        String response = snapshot.response();
        if (response == null || response.isBlank()) {
            throw new ServiceException(ApiRunRefusals.missingResponseRecord(runId),
                    BizErrorCode.VALIDATION_ERROR);
        }
        try {
            JsonNode body = MAPPER.readTree(response).path("body");
            if (body.isMissingNode() || body.isNull()) {
                return "";
            }
            if (body.isObject() || body.isArray()) {
                return MAPPER.writeValueAsString(body);
            }
            return body.asText();
        } catch (Exception e) {
            throw new ServiceException(ApiRunRefusals.invalidSnapshotBody(e.getMessage()),
                    BizErrorCode.VALIDATION_ERROR);
        }
    }

    
    private Long requestProject(long requestId) {
        List<Long> projects = namedJdbc.query("""
                SELECT c.project_id FROM tp_apitest_request r
                  JOIN tp_apitest_collection c ON c.id = r.collection_id
                 WHERE r.id = :id
                """, new MapSqlParameterSource("id", requestId),
                (rs, rowNum) -> rs.getLong(1));
        if (projects.isEmpty()) {
            throw new ServiceException(ApiRunRefusals.requestMissing(requestId), BizErrorCode.NOT_FOUND);
        }
        return projects.get(0);
    }

    
    private String normalizeDetail(String raw) {
        if (raw == null || raw.isBlank()) {
            return "[]";
        }
        JsonNode node;
        try {
            node = MAPPER.readTree(raw);
        } catch (Exception e) {
            throw new ServiceException(ApiRunRefusals.assertDetailNotJson(raw),
                    BizErrorCode.VALIDATION_ERROR);
        }
        if (!node.isArray()) {
            throw new ServiceException(ApiRunRefusals.assertDetailNotArray(raw),
                    BizErrorCode.VALIDATION_ERROR);
        }
        return node.toString();
    }

    private List<ApiRunInfo> queryRows(String whereClause, MapSqlParameterSource params) {
        return namedJdbc.query("""
                SELECT r.id, r.request_id AS requestId, r.env_id AS envId, r.status,
                       r.duration_ms AS durationMs, r.assert_detail::text AS assertDetail,
                       r.artifact_ref AS artifactRef, r.error_msg AS errorMsg,
                       r.source AS source
                  FROM tp_apitest_run r
                """ + whereClause, params, (rs, n) -> new ApiRunInfo(
                rs.getLong("id"), rs.getLong("requestId"),
                rs.getObject("envId") == null ? null : rs.getLong("envId"),
                rs.getInt("status"),
                rs.getObject("durationMs") == null ? null : rs.getLong("durationMs"),
                rs.getString("assertDetail"), rs.getString("artifactRef"), rs.getString("errorMsg"),
                rs.getString("source") == null ? "saved" : rs.getString("source")));
    }
}
