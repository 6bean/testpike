package com.sixbean.testpike.core.mock.domain.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.storage.StorageGrant;
import com.sixbean.testpike.core.audit.api.dto.AuditLogInput;
import com.sixbean.testpike.core.audit.domain.service.AuditLogService;
import com.sixbean.testpike.core.config.domain.component.SystemConfigReader;
import com.sixbean.testpike.core.executor.domain.component.ArtifactStorage;
import com.sixbean.testpike.core.mock.api.dto.MockAiJobCreateInput;
import com.sixbean.testpike.core.mock.api.dto.MockAiJobConfirmFailure;
import com.sixbean.testpike.core.mock.api.dto.MockAiJobConfirmResult;
import com.sixbean.testpike.core.mock.api.dto.MockAiJobDraftItemView;
import com.sixbean.testpike.core.mock.api.dto.MockAiJobEstimateView;
import com.sixbean.testpike.core.mock.api.dto.MockAiJobInfo;
import com.sixbean.testpike.core.mock.api.dto.MockDraftArtifactGrantView;
import com.sixbean.testpike.core.mock.api.dto.MockSpaceInfo;
import com.sixbean.testpike.core.mock.api.dto.MockStubInput;
import com.sixbean.testpike.core.mock.api.dto.MockStubInfo;
import com.sixbean.testpike.core.mock.domain.component.MockAiJobRefusals;
import com.sixbean.testpike.core.mock.domain.service.MockAiJobService;
import com.sixbean.testpike.core.spec.domain.service.ApiSpecService;
import com.sixbean.testpike.core.mock.domain.service.MockSpaceService;
import com.sixbean.testpike.core.mock.domain.service.MockStubService;
import com.sixbean.testpike.core.mock.infrastructure.dataobject.MockAiJobDO;
import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * AI mock-drafting job control plane .
 * <p>Gate order is the abuse-resistance contract under test: prompt shape and
 * job-type domain first (plain-word validation), then space existence (the
 * space service's own wording), then the master switch ANDed with the point's
 * sub-switch. A closed gate refuses FORBIDDEN naming the exact key the
 * operator must open, persists NO job row, and leaves one audit line — silent
 * no-ops are the failure mode this class exists to prevent. The M10 types
 * (llm-fallback / record-summarize, unlocked by V241) ride the same
 * switch-gated path: closed gates refuse in plain words, accepted jobs queue
 * with a pinned budget exactly like the M9 points.
 * <p>Accepted jobs pin the cost account at creation (budget_snapshot JSONB —
 * explore V57 precedent: readers never recompute from live keys) and land
 * 'queued'. MQ publication is the controller publish point's job ,
 * LLM execution is ai-service's — this plane only gates, pins, and ledger.
 * <p>confirm is the single ingress of AI drafts into the rule source: preview
 * status only, every ticked stub re-validated through MockStubService's save
 * chain with provenance forced to source=nl-ai + sourceRef=job:{id} (caller
 * input cannot forge provenance), then the job seals 'consumed' once.
 */
@Service
public class MockAiJobServiceImpl implements MockAiJobService {

    /** K8 hot key: master gate for every mock AI application point. */
    static final String MASTER_KEY = "ai.mock.enabled";

    static final String TYPE_NL_STUB = "nl-stub";
    static final String TYPE_EDGE_SCENARIOS = "edge-scenarios";
    static final String TYPE_SPEC_SYNC = "spec-sync";
    static final String TYPE_LLM_FALLBACK = "llm-fallback";
    static final String TYPE_RECORD_SUMMARIZE = "record-summarize";
    static final String TYPE_SPEC_ENRICH = "spec-enrich";

    private static final Set<String> SUPPORTED_TYPES =
            Set.of(TYPE_NL_STUB, TYPE_EDGE_SCENARIOS, TYPE_SPEC_SYNC,
                    TYPE_LLM_FALLBACK, TYPE_RECORD_SUMMARIZE, TYPE_SPEC_ENRICH);

    private static final Map<String, String> SUB_SWITCH_KEYS = Map.of(
            TYPE_NL_STUB, "ai.mock.nl-stub",
            TYPE_EDGE_SCENARIOS, "ai.mock.edge-scenarios",
            TYPE_SPEC_SYNC, "ai.mock.spec-sync",
            TYPE_LLM_FALLBACK, "ai.mock.llm-fallback",
            TYPE_RECORD_SUMMARIZE, "ai.mock.record-summarize",
            TYPE_SPEC_ENRICH, "ai.mock.spec-enrich");

    /**
     * Per-point output ceilings (constants by design: they describe what the
     * point generates — a few stub rules vs a full fault-scenario pack — not
     * what the prompt costs). Estimate math reads these, never a live key.
     */
    private static final Map<String, Integer> OUTPUT_QUOTA_TOKENS = Map.of(
            TYPE_NL_STUB, 2_000,
            TYPE_EDGE_SCENARIOS, 6_000,
            TYPE_SPEC_SYNC, 3_000,
            TYPE_LLM_FALLBACK, 2_000,
            TYPE_RECORD_SUMMARIZE, 4_000,
            TYPE_SPEC_ENRICH, 6_000);

    private static final String STATUS_QUEUED = "queued";
    private static final String STATUS_RUNNING = "running";
    private static final String STATUS_PREVIEW = "preview";
    private static final String STATUS_CONSUMED = "consumed";
    private static final String STATUS_FAILED = "failed";
    private static final String STATUS_CANCELLED = "cancelled";

    /** Column caps (V229): over-length preview refs are refused with guidance,
     *  over-length failure reasons are clipped (losing the signal is worse). */
    private static final int RESULT_PREVIEW_REF_MAX = 300;
    private static final int ERROR_MESSAGE_MAX = 500;
    private static final Set<String> CANCELLABLE = Set.of("queued", "running", STATUS_PREVIEW);

    /** Audit action for gate refusals (page/replay read the same spectrum). */
    static final String AUDIT_GATE_REFUSED = "mock_ai_job_gate_refused";

    private static final BeanPropertyRowMapper<MockAiJobDO> JOB_MAPPER =
            new BeanPropertyRowMapper<>(MockAiJobDO.class);

    private static final String JOB_COLUMNS = """
            id, space_id, job_type, status, input_json::text AS inputJson,
            budget_snapshot::text AS budgetSnapshotJson, result_preview_ref,
            error_message, created_at, updated_at
            """;

    private final NamedParameterJdbcTemplate jdbc;
    private final MockSpaceService spaceService;
    private final MockStubService stubService;
    private final SystemConfigReader configReader;
    private final AuditLogService auditLogService;
    private final ArtifactStorage artifactStorage;
    private final ObjectMapper objectMapper;
    private final ApiSpecService apiSpecService;
    /**
     * Per-row confirm transaction (REQUIRES_NEW, ApiRunSetAdvancer precedent):
     * a bulk confirm writes many rules at once, so one refused row must lose
     * only its own row — never the rows that already passed.
     */
    private final TransactionTemplate rowTx;

    public MockAiJobServiceImpl(NamedParameterJdbcTemplate jdbc, MockSpaceService spaceService,
                                MockStubService stubService, SystemConfigReader configReader,
                                AuditLogService auditLogService, ArtifactStorage artifactStorage,
                                ObjectMapper objectMapper, ApiSpecService apiSpecService,
                                PlatformTransactionManager txManager) {
        this.jdbc = jdbc;
        this.spaceService = spaceService;
        this.stubService = stubService;
        this.configReader = configReader;
        this.auditLogService = auditLogService;
        this.artifactStorage = artifactStorage;
        this.objectMapper = objectMapper;
        this.apiSpecService = apiSpecService;
        this.rowTx = new TransactionTemplate(txManager);
        this.rowTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Override
    @Transactional
    public MockAiJobInfo createJob(MockAiJobCreateInput input) {
        String prompt = input.prompt() == null ? "" : input.prompt().trim();
        if (prompt.isBlank()) {
            throw MockAiJobRefusals.promptBlank();
        }
        String jobType = input.jobType() == null ? "" : input.jobType().trim();
        if (!SUPPORTED_TYPES.contains(jobType)) {
            throw MockAiJobRefusals.jobTypeUnsupported(jobType,
                    String.join(" / ", SUPPORTED_TYPES));
        }
        // Cassette binding spectrum runs AFTER the gate matrix so a
        // closed switch still wins with FORBIDDEN (the abuse-resistance order is
        // a frozen contract). record-summarize induction MUST name a
        // sealed box with recorded frames of the SAME space; every other
        // drafting point MUST NOT carry one. Refusals land before any row
        // exists — a refusal never persists a queued job.
        MockSpaceInfo space = spaceService.get(input.spaceId());

        // Master gate first — an open sub-switch never overrides a closed master.
        String closedKey = null;
        String closedLabel = null;
        if (!configReader.getBoolean(MASTER_KEY, false)) {
            closedKey = MASTER_KEY;
            closedLabel = "The Mock module AI master switch";
        } else if (!configReader.getBoolean(SUB_SWITCH_KEYS.get(jobType), false)) {
            closedKey = SUB_SWITCH_KEYS.get(jobType);
            closedLabel = "The sub-switch of application point \"" + jobType + "\"";
        }
        if (closedKey != null) {
            refuseAtGate(space, jobType, prompt, closedKey, closedLabel);
        }
        requireCassetteBinding(jobType, input.spaceId(), input.recordingId());
        requireSpecEnrichTarget(jobType, input.specId());

        int inputTokens = estimateInputTokens(prompt);
        int quota = OUTPUT_QUOTA_TOKENS.get(jobType);
        Long id = jdbc.queryForObject("""
                INSERT INTO tp_mock_ai_job
                    (space_id, job_type, input_json, status, budget_snapshot, updated_at)
                VALUES
                    (:spaceId, :jobType, CAST(:input AS jsonb), 'queued',
                     CAST(:snapshot AS jsonb), :now)
                RETURNING id
                """, new MapSqlParameterSource()
                .addValue("spaceId", input.spaceId())
                .addValue("jobType", jobType)
                .addValue("input", writeJson(inputBody(prompt, jobType, input.recordingId(), input.specId())))
                .addValue("snapshot", writeJson(budgetBody(jobType, prompt, inputTokens, quota)))
                .addValue("now", LocalDateTime.now()), Long.class);
        return get(id);
    }

    /**
     * A-4 cassette binding contract: exactly the record-summarize point carries
     * a recordingId, and the box must be one that actually finished capture in
     * this space. Each refusal names the real fact the caller violated (ghost /
     * still open / nothing recorded / foreign space / stray binding) so the UI
     * can act on it; an induction over an empty cassette would burn tokens to
     * summarize nothing, so honesty gates it out before queuing.
     */
    private void requireCassetteBinding(String jobType, long spaceId, Long recordingId) {
        if (!TYPE_RECORD_SUMMARIZE.equals(jobType)) {
            if (recordingId != null) {
                throw MockAiJobRefusals.cassetteStrayBinding(jobType);
            }
            return;
        }
        if (recordingId == null) {
            throw MockAiJobRefusals.cassetteMissingForInduction();
        }
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT space_id, status, cassette_ref FROM tp_mock_recording WHERE id = :id",
                new MapSqlParameterSource("id", recordingId));
        if (rows.isEmpty()) {
            throw MockAiJobRefusals.cassetteGone(recordingId);
        }
        Map<String, Object> box = rows.get(0);
        if (spaceId != ((Number) box.get("space_id")).longValue()) {
            throw MockAiJobRefusals.cassetteForeignSpace(recordingId);
        }
        if ("recording".equals(box.get("status"))) {
            throw MockAiJobRefusals.cassetteStillRecording(recordingId);
        }
        if (box.get("cassette_ref") == null || String.valueOf(box.get("cassette_ref")).isBlank()) {
            throw MockAiJobRefusals.cassetteEmpty(recordingId);
        }
    }

    /** K8 hot key: how many endpoints ONE bulk enrichment task may cover. */
    static final String BULK_ENDPOINT_LIMIT_KEY = "mock.spec-import.bulk-endpoint-limit";
    static final int BULK_ENDPOINT_LIMIT_DEFAULT = 200;

    /** spec-enrich input contract: exactly one parsed contract version row is
     *  required and its endpoint count must fit the per-task cap; every other
     *  drafting point must not smuggle one in. Refusals name the real numbers
     *  and the batching path so the operator can act in one step (an over-cap
     *  contract is never silently truncated, never queued to fail later). */
    private void requireSpecEnrichTarget(String jobType, Long specId) {
        if (!TYPE_SPEC_ENRICH.equals(jobType)) {
            if (specId != null) {
                throw MockAiJobRefusals.specStrayBinding(jobType);
            }
            return;
        }
        if (specId == null) {
            throw MockAiJobRefusals.specMissingForBulk();
        }
        int endpoints;
        try {
            endpoints = apiSpecService.get(specId).endpoints().size();
        } catch (ServiceException e) {
            throw MockAiJobRefusals.specGone(specId, e.getCode());
        }
        int cap = configReader.getInt(BULK_ENDPOINT_LIMIT_KEY, BULK_ENDPOINT_LIMIT_DEFAULT);
        if (endpoints > cap) {
            throw MockAiJobRefusals.specOverCap(endpoints, cap,
                    BULK_ENDPOINT_LIMIT_KEY);
        }
    }

    /** Stored input body: prompt + type always, recordingId only for induction,
     *  specId only for the bulk enrichment point (the run re-reads endpoints
     *  from the pinned contract row, never from a re-parsed attachment). */
    private Map<String, Object> inputBody(String prompt, String jobType,
                                          Long recordingId, Long specId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("prompt", prompt);
        body.put("jobType", jobType);
        if (recordingId != null) {
            body.put("recordingId", recordingId);
        }
        if (specId != null) {
            body.put("specId", specId);
        }
        return body;
    }

    /** Closed-gate refusal: zero rows, plain words naming the key, one audit line. */
    private void refuseAtGate(MockSpaceInfo space, String jobType, String prompt,
                              String key, String label) {
        auditLogService.record(new AuditLogInput(null, space.projectId(), "mock_ai_job",
                String.valueOf(space.id()), AUDIT_GATE_REFUSED,
                Map.of("jobType", jobType, "prompt", prompt),
                Map.of("closedKey", key, "label", label,
                        "hint", MockAiJobRefusals.gateAuditHint())));
        throw new ServiceException(MockAiJobRefusals.gateClosed(label, key),
                BizErrorCode.FORBIDDEN);
    }

    @Override
    public MockAiJobEstimateView estimatePreview(long jobId) {
        MockAiJobDO job = findJob(jobId);
        String prompt = promptOf(job.getInputJson());
        int inputTokens = estimateInputTokens(prompt);
        int quota = OUTPUT_QUOTA_TOKENS.getOrDefault(job.getJobType(), 2_000);
        return new MockAiJobEstimateView(job.getId(), job.getJobType(),
                inputTokens, quota, inputTokens + quota);
    }

    @Override
    public MockAiJobInfo get(long jobId) {
        return toInfo(findJob(jobId));
    }

    @Override
    public List<MockAiJobInfo> listBySpace(long spaceId) {
        // A ghost space is refused with real wording, never answered with a
        // pretend-empty page (same posture as the recording ledger).
        spaceService.get(spaceId);
        return jdbc.query("SELECT " + JOB_COLUMNS
                        + " FROM tp_mock_ai_job WHERE space_id = :sid ORDER BY id DESC",
                new MapSqlParameterSource("sid", spaceId), JOB_MAPPER)
                .stream().map(this::toInfo).toList();
    }

    @Override
    public MockAiJobConfirmResult confirm(long jobId, List<MockStubInput> selectedStubs) {
        MockAiJobDO job = findJob(jobId);
        if (!STATUS_PREVIEW.equals(job.getStatus())) {
            throw new ServiceException(MockAiJobRefusals.confirmWrongStatus(job.getStatus()),
                    BizErrorCode.VALIDATION_ERROR);
        }
        if (selectedStubs == null || selectedStubs.isEmpty()) {
            throw new ServiceException(MockAiJobRefusals.confirmEmptySelection(),
                    BizErrorCode.VALIDATION_ERROR);
        }
        List<MockStubInfo> landed = new ArrayList<>(selectedStubs.size());
        List<MockAiJobConfirmFailure> failed = new ArrayList<>();
        boolean enrichAnchor = TYPE_SPEC_ENRICH.equals(job.getJobType());
        for (int index = 0; index < selectedStubs.size(); index++) {
            MockStubInput draft = selectedStubs.get(index);
            // Provenance is service-enforced, not caller-supplied: every rule
            // born from a job row is traceable back to it (badges + stale flags).
            // A bulk spec-enrich job improves rules that already exist as
            // contract-direct drafts, so its confirm also stamps the
            // enrichment anchor (same server-side job id, never client-fed).
            // Ordinary AI-born jobs (nl-stub and friends) keep the slot null:
            // birth facts and the two-click door are otherwise byte-for-byte
            // unchanged.
            MockStubInput traced = new MockStubInput(draft.name(), draft.priority(),
                    draft.method(), draft.pathMatchType(), draft.pathPattern(),
                    draft.matchersJson(), draft.responseJson(), draft.scenarioName(),
                    draft.requiredState(), draft.newState(),
                    "nl-ai", "job:" + jobId, draft.enabled(), null,
                    enrichAnchor ? "job:" + jobId : null);
            try {
                Long stubId = rowTx.execute(status -> stubService.create(job.getSpaceId(), traced));
                landed.add(stubService.get(stubId));
            } catch (RuntimeException refused) {
                // A refused row keeps its identity and the save chain's own
                // wording; the rows around it are already committed, so the
                // receipt — not a rollback — is what the operator acts on.
                failed.add(new MockAiJobConfirmFailure(index,
                        draft.name() == null ? "" : draft.name(), reasonOf(refused)));
            }
        }
        String status = job.getStatus();
        if (failed.isEmpty()) {
            sealStatus(jobId, STATUS_CONSUMED);
            status = STATUS_CONSUMED;
        }
        return new MockAiJobConfirmResult(jobId, status, selectedStubs.size(), landed, failed);
    }

    /** Blank-safe reason text: an exception without a sentence contributes an
     *  empty string and the caller shows its own locale fallback. */
    private static String reasonOf(RuntimeException refused) {
        String message = refused.getMessage();
        return message == null ? "" : message.trim();
    }

    @Override
    @Transactional
    public MockAiJobInfo ignore(long jobId) {
        MockAiJobDO job = findJob(jobId);
        if (!CANCELLABLE.contains(job.getStatus())) {
            throw new ServiceException(MockAiJobRefusals.ignoreTerminal(job.getStatus()),
                    BizErrorCode.VALIDATION_ERROR);
        }
        sealStatus(jobId, STATUS_CANCELLED);
        return get(jobId);
    }

    private void sealStatus(long jobId, String status) {
        jdbc.update("UPDATE tp_mock_ai_job SET status = :st, updated_at = :now WHERE id = :id",
                new MapSqlParameterSource().addValue("st", status)
                        .addValue("now", LocalDateTime.now()).addValue("id", jobId));
    }

    @Override
    @Transactional
    public MockAiJobInfo markRunning(long jobId) {
        transition(jobId, STATUS_QUEUED, STATUS_RUNNING, MockAiJobRefusals.whyQueuedToRun());
        return get(jobId);
    }

    @Override
    @Transactional
    public MockAiJobInfo markPreview(long jobId, String resultPreviewRef) {
        String ref = resultPreviewRef == null ? "" : resultPreviewRef.trim();
        if (ref.isBlank()) {
            throw new ServiceException(MockAiJobRefusals.previewRefBlank(),
                    BizErrorCode.VALIDATION_ERROR);
        }
        if (ref.length() > RESULT_PREVIEW_REF_MAX) {
            throw new ServiceException(MockAiJobRefusals.previewRefTooLong(ref.length(),
                    RESULT_PREVIEW_REF_MAX), BizErrorCode.VALIDATION_ERROR);
        }
        transition(jobId, STATUS_RUNNING, STATUS_PREVIEW,
                MockAiJobRefusals.whyRunToPreview());
        jdbc.update("UPDATE tp_mock_ai_job SET result_preview_ref = :ref, updated_at = :now WHERE id = :id",
                new MapSqlParameterSource().addValue("ref", ref)
                        .addValue("now", LocalDateTime.now()).addValue("id", jobId));
        return get(jobId);
    }

    @Override
    @Transactional
    public MockAiJobInfo markFailed(long jobId, String errorMessage) {
        String reason = errorMessage == null || errorMessage.isBlank()
                ? MockAiJobRefusals.failReasonFallback()
                : errorMessage.trim();
        if (reason.length() > ERROR_MESSAGE_MAX) {
            reason = reason.substring(0, ERROR_MESSAGE_MAX);
        }
        transition(jobId, STATUS_RUNNING, STATUS_FAILED,
                MockAiJobRefusals.whyRunToFail());
        jdbc.update("UPDATE tp_mock_ai_job SET error_message = :msg, updated_at = :now WHERE id = :id",
                new MapSqlParameterSource().addValue("msg", reason)
                        .addValue("now", LocalDateTime.now()).addValue("id", jobId));
        return get(jobId);
    }

    /**
     * Single-point status spectrum guard for the consumer write-backs: the row
     * must currently sit in {@code from} or the refusal names the real status
     * in plain words. Being @Transactional on the impl seam, this reads and
     * checks inside the same transaction the UPDATE rides — terminal and
     * out-of-spectrum states can never slip past the transition.
     */
    private void transition(long jobId, String from, String to, String why) {
        MockAiJobDO job = findJob(jobId);
        if (!from.equals(job.getStatus())) {
            throw new ServiceException(why + MockAiJobRefusals.transitionSuffix(
                    job.getStatus(), from), BizErrorCode.VALIDATION_ERROR);
        }
        sealStatus(jobId, to);
    }

    /**
 * Draft-bundle upload grant prereq): resolves the job row, reads
 * the owning project from its space (never from a request context), and
 * hands the presigned PUT to the caller. Storage routing stays a single
 * point inside ArtifactStorage.
 */
    @Override
    public MockDraftArtifactGrantView artifactGrant(long jobId, String fileName) {
        MockAiJobDO job = findJob(jobId);
        MockSpaceInfo space = spaceService.get(job.getSpaceId());
        Long projectId = space.projectId();
        StorageGrant grant = artifactStorage.grantMockDraftUpload(
                projectId == null ? 0L : projectId, fileName);
        return new MockDraftArtifactGrantView(job.getId(), grant.key(), grant.url());
    }

    /**
 * Draft read-back : status spectrum first — items only exist
 * once the consumer sealed a preview (consumed stays readable so the
 * drawer can review what was actually landed). The reference column is
 * read as an object key through the same route the grant wrote to; a
 * missing object or unparseable bundle is refused in plain words rather
 * than answered with an empty list (the drawer would render "the model
 * drafted nothing" — a lie this door exists to prevent).
 */
    @Override
    public List<MockAiJobDraftItemView> previewDraftItems(long jobId) {
        MockAiJobDO job = findJob(jobId);
        String status = job.getStatus();
        if (!STATUS_PREVIEW.equals(status) && !STATUS_CONSUMED.equals(status)) {
            throw new ServiceException(MockAiJobRefusals.draftsNotReadable(status),
                    BizErrorCode.VALIDATION_ERROR);
        }
        String ref = job.getResultPreviewRef();
        byte[] bundle = ref == null || ref.isBlank()
                ? null : artifactStorage.readBytesQuietly(ref.trim());
        if (bundle == null) {
            throw new ServiceException(MockAiJobRefusals.draftArtifactUnreadable(ref),
                    BizErrorCode.VALIDATION_ERROR);
        }
        try {
            JsonNode root = objectMapper.readTree(new String(bundle, java.nio.charset.StandardCharsets.UTF_8));
            List<MockAiJobDraftItemView> items = new ArrayList<>();
            for (JsonNode item : root.path("items")) {
                JsonNode fault = item.path("fault");
                items.add(new MockAiJobDraftItemView(
                        item.path("name").asText(""),
                        item.path("method").asText(""),
                        item.path("path").asText(""),
                        item.path("pathMatchType").asText(""),
                        item.path("responseJson").asText(""),
                        item.hasNonNull("scenarioName") ? item.get("scenarioName").asText() : null,
                        fault.isObject() ? fault.toString() : null,
                        item.path("sourceAnchor").asText("")));
            }
            return items;
        } catch (ServiceException e) {
            throw e;
        } catch (Exception e) {
            throw new ServiceException(MockAiJobRefusals.draftArtifactUnparseable(),
                    BizErrorCode.VALIDATION_ERROR);
        }
    }

    private MockAiJobDO findJob(long id) {
        List<MockAiJobDO> rows = jdbc.query("SELECT " + JOB_COLUMNS
                + " FROM tp_mock_ai_job WHERE id = :id",
                new MapSqlParameterSource("id", id), JOB_MAPPER);
        if (rows.isEmpty()) {
            throw new ServiceException(MockAiJobRefusals.jobGone(),
                    BizErrorCode.VALIDATION_ERROR);
        }
        return rows.get(0);
    }

    /**
     * Creation-time cost pin (single write point; readers use the column, never
     * the live keys — a hot switch flip must not re-price an in-flight job).
     */
    private Map<String, Object> budgetBody(String jobType, String prompt,
                                           int inputTokens, int quota) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("jobType", jobType);
        body.put("promptChars", prompt.length());
        body.put("estimatedInputTokens", inputTokens);
        body.put("outputQuotaTokens", quota);
        body.put("estimatedTotalTokens", inputTokens + quota);
        return body;
    }

    /**
     * Input-size heuristic: CJK-dominant prompts run ~1 token per char; mixed
     * text is discounted. Deliberately dumb and constant — an estimate shown
     * before the fact must not depend on anything the operator can flip.
     */
    private int estimateInputTokens(String prompt) {
        int len = prompt == null ? 0 : prompt.trim().length();
        return Math.max(1, (int) Math.ceil(len / 1.5));
    }

    private String promptOf(String inputJson) {
        try {
            return objectMapper.readTree(inputJson == null ? "{}" : inputJson)
                    .path("prompt").asText("");
        } catch (Exception e) {
            return "";
        }
    }

    private String writeJson(Object body) {
        try {
            return objectMapper.writeValueAsString(body);
        } catch (Exception e) {
            throw new ServiceException(MockAiJobRefusals.payloadUnserializable(),
                    BizErrorCode.VALIDATION_ERROR);
        }
    }

    private MockAiJobInfo toInfo(MockAiJobDO row) {
        return new MockAiJobInfo(row.getId(), row.getSpaceId(), row.getJobType(),
                row.getStatus(), row.getInputJson(), row.getBudgetSnapshotJson(),
                row.getResultPreviewRef(), row.getErrorMessage(),
                row.getCreatedAt(), row.getUpdatedAt());
    }
}
