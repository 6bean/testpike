package com.sixbean.testpike.core.apitest.domain.service.impl;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.apitest.api.dto.ApiCollectionInfo;
import com.sixbean.testpike.core.apitest.api.dto.ApiRequestInfo;
import com.sixbean.testpike.core.apitest.api.dto.ApiRunSetDetail;
import com.sixbean.testpike.core.apitest.api.dto.ApiRunSetClosure;
import com.sixbean.testpike.core.apitest.api.dto.ApiRunSetInfo;
import com.sixbean.testpike.core.apitest.api.dto.ApiRunSetPageView;
import com.sixbean.testpike.core.apitest.api.dto.ApiRunSetPreviewDep;
import com.sixbean.testpike.core.apitest.api.dto.ApiRunSetPreviewStep;
import com.sixbean.testpike.core.apitest.api.dto.ApiRunSetStep;
import com.sixbean.testpike.core.apitest.api.dto.ClosureRunCreateInput;
import com.sixbean.testpike.core.apitest.api.dto.RunSetCreateInput;
import com.sixbean.testpike.core.apitest.domain.component.ApiRequestSnapshotSupport;
import com.sixbean.testpike.core.apitest.domain.component.ApiRunRefusals;
import com.sixbean.testpike.core.apitest.domain.component.ApiRunSetRefusals;
import com.sixbean.testpike.core.apitest.domain.component.ApiRunSetAdvancer;
import com.sixbean.testpike.core.apitest.domain.component.ApiRunSetPlanSupport;
import com.sixbean.testpike.core.apitest.domain.component.ApiRunSetPreflight;
import com.sixbean.testpike.core.apitest.domain.component.ApiTestEnvGuard;
import com.sixbean.testpike.core.apitest.domain.service.ApiCollectionService;
import com.sixbean.testpike.core.apitest.domain.service.ApiRequestService;
import com.sixbean.testpike.core.apitest.domain.service.ApiRunSetService;
import com.sixbean.testpike.core.apitest.infrastructure.dataobject.ApiRunSetRow;
import com.sixbean.testpike.core.audit.domain.component.Audit;
import com.sixbean.testpike.core.mock.domain.component.PageWindow;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.context.annotation.Lazy;
import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Collection-run ledger implementation ; dev DB, NamedParameterJdbcTemplate
 * baseline path, no mocks).
 * <p>create = the launch instant: mode validated against the shared plan grammar,
 * env whitelist guard shared with single-request runs (ApiTestEnvGuard, no second
 * spectrum), definitions frozen in tree order (listByCollection ORDER BY id — the
 * existing "tree order = id order" baseline), pool snapshot taken from the live
 * collection row for display/bookkeeping, child runs inserted as pending rows.
 * <p>Dispatching the first hop and advancing on results is the next segment's
 * orchestrator — this class deliberately performs no executor calls so the ledger
 * stays the single source of what was pinned.
 */
@Service
public class ApiRunSetServiceImpl implements ApiRunSetService {

    private final NamedParameterJdbcTemplate namedJdbc;
    private final ApiCollectionService apiCollectionService;
    private final ApiRequestService apiRequestService;
    private final ApiTestEnvGuard envGuard;
    private final ApiRunSetPlanSupport planSupport;
    private final ApiRunSetPreflight preflight;
    private final ApiRunSetAdvancer advancer;

    public ApiRunSetServiceImpl(NamedParameterJdbcTemplate namedJdbc,
                                @Lazy ApiCollectionService apiCollectionService,
                                @Lazy ApiRequestService apiRequestService,
                                ApiTestEnvGuard envGuard,
                                ApiRunSetPlanSupport planSupport,
                                ApiRunSetPreflight preflight,
                                ApiRunSetAdvancer advancer) {
        this.namedJdbc = namedJdbc;
        this.apiCollectionService = apiCollectionService;
        this.apiRequestService = apiRequestService;
        this.envGuard = envGuard;
        this.planSupport = planSupport;
        this.preflight = preflight;
        this.advancer = advancer;
    }

    @Override
    @Transactional
    @Audit(objectType = "apitestRunSet", action = "create", after = "#result")
    public ApiRunSetInfo create(Long operatorId, RunSetCreateInput input) {
        if (input == null || input.collectionId() == null || input.collectionId() <= 0) {
            throw ApiRunSetRefusals.collectionRequired();
        }
        String mode = resolveMode(input.interruptionMode());
        ApiCollectionInfo collection = apiCollectionService.get(input.collectionId());
        envGuard.requireSameProject(input.envId(), collection.projectId());

        List<ApiRequestInfo> requests = apiRequestService.list(collection.id());
        if (requests.isEmpty()) {
            throw ApiRunSetRefusals.collectionEmpty();
        }
        return openRun(operatorId, collection, input.envId(), input.name(), mode, requests);
    }

    @Override
    @Transactional
    @Audit(objectType = "apitestRunSet", action = "create", after = "#result")
    public ApiRunSetInfo createClosureRun(Long operatorId, ClosureRunCreateInput input) {
        if (input == null || input.collectionId() == null || input.collectionId() <= 0) {
            throw ApiRunSetRefusals.closureCollectionRequired();
        }
        if (input.requestId() == null || input.requestId() <= 0) {
            throw ApiRunSetRefusals.closureRequestRequired(input.requestId());
        }
        String mode = resolveMode(input.interruptionMode());
        ApiCollectionInfo collection = apiCollectionService.get(input.collectionId());
        envGuard.requireSameProject(input.envId(), collection.projectId());

        List<ApiRequestInfo> requests = apiRequestService.list(collection.id());
        if (requests.isEmpty()) {
            throw ApiRunSetRefusals.collectionEmpty();
        }
        ApiRunSetPlanSupport.RunSetPlan plan = planSupport.buildPlan(pinDefinitions(requests));
        int targetIndex = indexOfRequest(requests, input.requestId());
        JsonNode pool = ApiRequestSnapshotSupport.readJson(initialVars(collection.id()), "{}");
        ClosurePlan computed = computeClosure(plan.steps(), targetIndex, pool);
        if (!computed.missingKeys().isEmpty()) {
            // A key with no earlier producer and no pool value cannot be closed
            // from inside the collection: refuse by name before opening a ledger
            // that would send the literal placeholder.
            throw new ServiceException(ApiRunRefusals.runSetClosureVariableWithoutSource(
                    requests.get(targetIndex).name(), computed.missingKeys().get(0)),
                    BizErrorCode.VALIDATION_ERROR);
        }
        TreeSet<Integer> indices = new TreeSet<>(computed.predecessorIndices());
        indices.add(targetIndex);
        List<ApiRequestInfo> subset = new ArrayList<>();
        for (int index : indices) {
            subset.add(requests.get(index));
        }
        return openRun(operatorId, collection, input.envId(), input.name(), mode, List.copyOf(subset));
    }

    /**
     * Ledger write shared by the whole-collection launch and the closure launch:
     * mode already validated, ownership already proven, steps already chosen in
     * tree order (pinning, pooling, preflight and child rows happen once here).
     */
    private ApiRunSetInfo openRun(Long operatorId, ApiCollectionInfo collection, Long envId,
                                  String name, String mode, List<ApiRequestInfo> requests) {
        String pinnedJson = pinDefinitions(requests);
        // Fail fast on a broken snapshot before touching the ledger (the plan must
        // parse — same component the advancer will use later).
        ApiRunSetPlanSupport.RunSetPlan plan = planSupport.buildPlan(pinnedJson);

        String initialVars = initialVars(collection.id());

        // Four launch preconditions (environment selected, target domain present,
        // every variable sourced, an online executor): refusing here keeps the
        // screen honest instead of opening a ledger whose hops can never move.
        preflight.requireLaunchable(envId, requests, plan, initialVars);

        Long setId = namedJdbc.queryForObject("""
                INSERT INTO tp_apitest_run_set (collection_id, project_id, env_id, name,
                        interruption_mode, status, pinned_json, initial_vars_json, total_steps, created_by)
                VALUES (:collectionId, :projectId, :envId, :name, :mode, 0, :pinned::jsonb,
                        :initialVars::jsonb, :total, :operatorId)
                RETURNING id
                """, new MapSqlParameterSource()
                .addValue("collectionId", collection.id())
                .addValue("projectId", collection.projectId())
                .addValue("envId", envId)
                .addValue("name", name == null ? "" : name)
                .addValue("mode", mode)
                .addValue("pinned", pinnedJson)
                .addValue("initialVars", initialVars)
                .addValue("total", requests.size())
                .addValue("operatorId", operatorId), Long.class);

        int seq = 0;
        for (ApiRequestInfo req : requests) {
            seq++;
            namedJdbc.update("""
                    INSERT INTO tp_apitest_run (request_id, env_id, status, run_set_id, seq_no, created_by)
                    VALUES (:requestId, :envId, 0, :setId, :seq, :operatorId)
                    """, new MapSqlParameterSource()
                    .addValue("requestId", req.id())
                    .addValue("envId", envId)
                    .addValue("setId", setId)
                    .addValue("seq", seq)
                    .addValue("operatorId", operatorId));
        }
        // First hop goes out once this ledger transaction commits
        // the orchestrator dispatches one hop at a time; no env selected = the
        // rows honestly wait at pending, same posture as single-request runs).
        advancer.dispatchAfterCommit(setId);
        // The ledger is opened and the first dispatch is scheduled: the read-back
        // keeps the row honest (status flips 0→1 for the running set after commit).
        return get(setId);
    }

    /** Mode domain guard stays the shared plan component's single source. */
    private static String resolveMode(String raw) {
        String mode = raw == null || raw.isBlank() ? ApiRunSetPlanSupport.MODE_STOP : raw.trim();
        ApiRunSetPlanSupport.requireValidMode(mode);
        return mode;
    }

    @Override
    public ApiRunSetInfo get(long runSetId) {
        List<ApiRunSetRow> rows = queryRows(" WHERE s.id = :id", new MapSqlParameterSource("id", runSetId));
        return rows.stream().findFirst()
                .map(ApiRunSetServiceImpl::toInfo)
                .orElseThrow(() -> ApiRunSetRefusals.runSetNotFound(runSetId));
    }

    @Override
    public ApiRunSetDetail detail(long runSetId) {
        ApiRunSetInfo ledger = get(runSetId);
        List<ApiRunSetStep> steps = namedJdbc.query("""
                SELECT r.id AS runId, r.request_id AS requestId, r.seq_no AS seqNo,
                       q.name, q.method, q.protocol, r.status, r.duration_ms AS durationMs,
                       r.error_msg AS errorMsg,
                       jsonb_array_length(COALESCE(r.assert_detail, '[]'::jsonb)) AS assertCount
                  FROM tp_apitest_run r
                  JOIN tp_apitest_request q ON r.request_id = q.id
                 WHERE r.run_set_id = :setId
                 ORDER BY r.seq_no
                """, new MapSqlParameterSource("setId", runSetId),
                (rs, n) -> new ApiRunSetStep(rs.getLong("runId"), rs.getLong("requestId"),
                        rs.getInt("seqNo"), rs.getString("name"), rs.getString("method"),
                        rs.getInt("status"),
                        rs.getObject("durationMs") == null ? null : rs.getLong("durationMs"),
                        rs.getString("errorMsg"), rs.getString("protocol"),
                        rs.getInt("assertCount")));
        return new ApiRunSetDetail(ledger, steps);
    }

    @Override
    public ApiRunSetPageView listByCollection(long collectionId, int page, int pageSize) {
        // Existence/ownership verdict stays the collection service's single point.
        apiCollectionService.get(collectionId);
        PageWindow window = PageWindow.of(page, pageSize);
        MapSqlParameterSource params = new MapSqlParameterSource("collectionId", collectionId)
                .addValue("limit", window.size()).addValue("offset", window.offset());
        Long total = namedJdbc.queryForObject(
                "SELECT COUNT(*) FROM tp_apitest_run_set WHERE collection_id = :collectionId",
                new MapSqlParameterSource("collectionId", collectionId), Long.class);
        List<ApiRunSetInfo> list = queryRows(" WHERE s.collection_id = :collectionId"
                        + " ORDER BY s.created_at DESC, s.id DESC LIMIT :limit OFFSET :offset", params)
                .stream().map(ApiRunSetServiceImpl::toInfo).toList();
        return new ApiRunSetPageView(list, total == null ? 0L : total, window.page(), window.size());
    }

    @Override
    public List<ApiRunSetPreviewStep> preview(long collectionId) {
        // Ownership/non-existence reuse the collection service's single point (404).
        apiCollectionService.get(collectionId);
        List<ApiRequestInfo> requests = apiRequestService.list(collectionId);
        if (requests.isEmpty()) {
            return List.of();
        }
        // Same snapshot + same plan component the launch and the advancer use:
        // the preview arrows are literally the dispatch dependency graph, so a
        // user reading the card sees what the run will actually do (no second
        // {{VAR:...}} parser anywhere in the stack).
        return previewOf(requests, planSupport.buildPlan(pinDefinitions(requests)));
    }

    @Override
    public ApiRunSetClosure closure(long collectionId, long requestId) {
        // Ownership/non-existence reuse the collection service's single point (404).
        apiCollectionService.get(collectionId);
        List<ApiRequestInfo> requests = apiRequestService.list(collectionId);
        ApiRunSetPlanSupport.RunSetPlan plan = planSupport.buildPlan(pinDefinitions(requests));
        int targetIndex = indexOfRequest(requests, requestId);
        ClosurePlan computed = computeClosure(plan.steps(), targetIndex,
                ApiRequestSnapshotSupport.readJson(initialVars(collectionId), "{}"));
        List<ApiRunSetPreviewStep> previewSteps = previewOf(requests, plan);
        List<ApiRunSetPreviewStep> predecessors = computed.predecessorIndices().stream()
                .map(previewSteps::get).toList();
        return new ApiRunSetClosure(collectionId, requestId, predecessors,
                List.copyOf(computed.missingKeys()), predecessors.size());
    }

    /** One preview row per pinned step, in tree order (shared by preview and closure). */
    private List<ApiRunSetPreviewStep> previewOf(List<ApiRequestInfo> requests,
                                                 ApiRunSetPlanSupport.RunSetPlan plan) {
        List<ApiRunSetPreviewStep> out = new ArrayList<>();
        for (int i = 0; i < plan.steps().size(); i++) {
            ApiRunSetPlanSupport.PinnedStep step = plan.steps().get(i);
            ApiRequestInfo req = requests.get(i);
            List<ApiRunSetPreviewDep> deps = new ArrayList<>();
            for (String key : step.references()) {
                Producer producer = findProducer(plan.steps(), i, key);
                if (producer != null) {
                    deps.add(new ApiRunSetPreviewDep(key, producer.requestId(), producer.earlier()));
                }
            }
            out.add(new ApiRunSetPreviewStep(req.id(), step.seqNo(), req.name(), req.method(),
                    req.urlPath(), List.copyOf(step.extracts()), List.copyOf(step.references()),
                    List.copyOf(deps)));
        }
        return List.copyOf(out);
    }

    /** Index of the request inside the collection's tree order (404 by name when absent). */
    private static int indexOfRequest(List<ApiRequestInfo> requests, long requestId) {
        for (int i = 0; i < requests.size(); i++) {
            if (requests.get(i).id() == requestId) {
                return i;
            }
        }
        throw new ServiceException(ApiRunRefusals.requestMissing(requestId), BizErrorCode.NOT_FOUND);
    }

    /**
     * Backward walk over the plan graph: for every key the target references, the
     * nearest earlier producer becomes a predecessor, and that predecessor's own
     * references are walked the same way (transitive, tree order preserved).
     * Keys with no earlier producer and no pool value are reported as missing —
     * a later producer is not a valid prerequisite (the order cannot be flipped).
     */
    private static ClosurePlan computeClosure(List<ApiRunSetPlanSupport.PinnedStep> steps,
                                              int targetIndex, JsonNode pool) {
        TreeSet<Integer> predecessors = new TreeSet<>();
        Set<String> missing = new LinkedHashSet<>();
        ArrayDeque<Integer> pending = new ArrayDeque<>();
        Set<Integer> visited = new HashSet<>();
        pending.push(targetIndex);
        visited.add(targetIndex);
        while (!pending.isEmpty()) {
            int consumerIndex = pending.pop();
            for (String key : steps.get(consumerIndex).references()) {
                if (pool.has(key)) {
                    continue;
                }
                int producerIndex = earlierProducer(steps, consumerIndex, key);
                if (producerIndex < 0) {
                    missing.add(key);
                    continue;
                }
                predecessors.add(producerIndex);
                if (visited.add(producerIndex)) {
                    pending.push(producerIndex);
                }
            }
        }
        return new ClosurePlan(List.copyOf(predecessors), List.copyOf(missing));
    }

    /** Nearest earlier extractor of the key (-1 when the collection cannot produce it first). */
    private static int earlierProducer(List<ApiRunSetPlanSupport.PinnedStep> steps,
                                       int consumerIndex, String key) {
        for (int i = consumerIndex - 1; i >= 0; i--) {
            if (steps.get(i).extracts().contains(key)) {
                return i;
            }
        }
        return -1;
    }

    /** Computed closure: predecessor indices in tree order plus uncloseable keys. */
    private record ClosurePlan(List<Integer> predecessorIndices, List<String> missingKeys) {
    }

    /** Live pool snapshot of the collection row (single read shape for every door). */
    private String initialVars(long collectionId) {
        String vars = namedJdbc.queryForObject(
                "SELECT vars_json::text FROM tp_apitest_collection WHERE id = :id",
                new MapSqlParameterSource("id", collectionId), String.class);
        return vars == null ? "{}" : vars;
    }

    /** Producer lookup: the nearest earlier extractor wins; a later one is flagged. */
    private static Producer findProducer(List<ApiRunSetPlanSupport.PinnedStep> steps,
                                         int consumerIndex, String key) {
        // Runtime truth = last writer before the consumer (the pool overwrites),
        // so scan backwards first; only when nothing earlier produces the key do
        // we look forward and flag the out-of-order reference honestly.
        for (int j = consumerIndex - 1; j >= 0; j--) {
            if (steps.get(j).extracts().contains(key)) {
                return new Producer(steps.get(j).requestId(), true);
            }
        }
        for (int j = consumerIndex + 1; j < steps.size(); j++) {
            if (steps.get(j).extracts().contains(key)) {
                return new Producer(steps.get(j).requestId(), false);
            }
        }
        return null;
    }

    /** Where a referenced key is produced inside this collection (null = external pool/global). */
    private record Producer(long requestId, boolean earlier) {
    }

    @Override
    public List<Long> childRunIds(long runSetId) {
        return namedJdbc.query("""
                SELECT id FROM tp_apitest_run WHERE run_set_id = :setId ORDER BY seq_no
                """, new MapSqlParameterSource("setId", runSetId), (rs, n) -> rs.getLong(1));
    }

    /**
 * Freeze the definition rows in tree order — delegates to the shared
 * snapshot freezer the flow template pins the identical
 * shape through the identical code path, red line 6 no second copy).
 */
    private String pinDefinitions(List<ApiRequestInfo> requests) {
        return ApiRequestSnapshotSupport.pin(requests);
    }

    private List<ApiRunSetRow> queryRows(String whereClause, MapSqlParameterSource params) {
        return namedJdbc.query("""
                SELECT s.id, s.collection_id AS collectionId, s.project_id AS projectId,
                       s.env_id AS envId, s.name, s.interruption_mode AS interruptionMode,
                       s.status, s.pinned_json::text AS pinnedJson,
                       s.initial_vars_json::text AS initialVarsJson,
                       s.total_steps AS totalSteps, s.passed_count AS passedCount,
                       s.failed_count AS failedCount, s.skipped_count AS skippedCount
                  FROM tp_apitest_run_set s
                """ + whereClause, params, new BeanPropertyRowMapper<>(ApiRunSetRow.class));
    }

    private static ApiRunSetInfo toInfo(ApiRunSetRow row) {
        return new ApiRunSetInfo(row.getId(), row.getCollectionId(), row.getProjectId(),
                row.getEnvId(), row.getName(), row.getInterruptionMode(), row.getStatus(),
                row.getPinnedJson(), row.getInitialVarsJson(), row.getTotalSteps(),
                row.getPassedCount(), row.getFailedCount(), row.getSkippedCount());
    }
}
