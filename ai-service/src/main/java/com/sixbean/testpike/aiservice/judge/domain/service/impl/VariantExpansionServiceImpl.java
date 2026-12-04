package com.sixbean.testpike.aiservice.judge.domain.service.impl;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.judge.api.dto.VariantExpandRequest;
import com.sixbean.testpike.aiservice.judge.api.dto.VariantStrategyView;
import com.sixbean.testpike.aiservice.judge.domain.component.variant.DeterministicVariantEngine;
import com.sixbean.testpike.aiservice.judge.domain.component.variant.LlmVariantStrategyExecutor;
import com.sixbean.testpike.aiservice.judge.domain.component.variant.VariantOutcome;
import com.sixbean.testpike.aiservice.judge.domain.component.variant.VariantStrategy;
import com.sixbean.testpike.aiservice.judge.domain.component.variant.VariantStrategyCatalog;
import com.sixbean.testpike.aiservice.judge.domain.service.VariantExpansionService;
import com.sixbean.testpike.aiservice.judge.infrastructure.remote.JudgeCoreGateway;
import com.sixbean.testpike.aiservice.llm.domain.component.SysConfigBooleans;
import com.sixbean.testpike.aiservice.llm.domain.component.SysConfigInts;
import com.sixbean.testpike.aiservice.taskstream.domain.component.TaskProcessEvent;
import com.sixbean.testpike.aiservice.taskstream.domain.component.TaskProcessEventStore;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Job plane of the variant expansion: the submit face validates the request
 * inline (registered codes, ceiling, seed material availability), books one
 * accepted step event, then a single daemon worker walks the planned units —
 * deterministic rows on the shared deterministic engine, model-driven rows on
 * the catalog executor, both single-sourced — landing a progress event every
 * ten produced rows. The terminal write appends the produced rows to the
 * preserved union of the target set through the core publish door, so exact
 * generation-batch rollback (the removal door built alongside this one)
 * deletes precisely this run's lineage rows.
 *
 * <p>Fail-closed by contract: any strategy failure closes the run with one
 * error event and publishes nothing — a half batch would strand rows under a
 * batch id the operator cannot distinguish from a complete one. Rows already
 * carrying a generation batch are never re-expanded: a variant of a variant
 * would orphan its parent when its own batch is rolled back.
 *
 * <p>Process events ride the shared tail-window door (single writer, hot-key
 * caps, retention sweeper), so the run stays replayable from the batch list
 * long after the worker thread is gone.
 */
@Service
public class VariantExpansionServiceImpl implements VariantExpansionService {

    private static final Logger log = LoggerFactory.getLogger(VariantExpansionServiceImpl.class);

    /** Tail-window job kind of this door, declared by the async-revisit ledger. */
    static final String JOB_KIND = "variant-expand";

    /** Per-batch ceiling of produced variant rows (install-tunable hot key). */
    static final String KEY_MAX_ROWS = "judge.variant-expand.max-rows";

    /** Factory ceiling: a batch big enough for a full regression variant set. */
    static final int DEFAULT_MAX_ROWS = 200;

    static final String SOURCE_EVALSET = "evalset";
    static final String SOURCE_REQUIREMENT = "requirement";

    /** Operator repair entry shown in every ceiling refusal (three-element). */
    static final String SETTINGS_PATH = "System settings - Parameter configuration";

    private static final String LINEAGE_SOURCE = "ai-generated";

    /** Progress event cadence: one landing note per produced rows of this size. */
    private static final int EVENT_EVERY_ROWS = 10;

    private final VariantStrategyCatalog catalog;
    private final DeterministicVariantEngine deterministic;
    private final LlmVariantStrategyExecutor llmExecutor;
    private final JudgeCoreGateway core;
    private final CoreGateway genGateway;
    private final TaskProcessEventStore events;

    public VariantExpansionServiceImpl(VariantStrategyCatalog catalog,
                                       DeterministicVariantEngine deterministic,
                                       LlmVariantStrategyExecutor llmExecutor,
                                       JudgeCoreGateway core,
                                       CoreGateway genGateway,
                                       TaskProcessEventStore events) {
        this.catalog = catalog;
        this.deterministic = deterministic;
        this.llmExecutor = llmExecutor;
        this.core = core;
        this.genGateway = genGateway;
        this.events = events;
    }

    @Override
    public String submit(VariantExpandRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Variant expansion needs a request body with "
                    + "sourceType, setName, strategies and count.");
        }
        List<String> strategies = request.strategies();
        if (strategies == null || strategies.isEmpty()) {
            throw new IllegalArgumentException("Variant expansion needs at least one strategy "
                    + "code; registered codes are: " + String.join(", ", registeredCodes()));
        }
        for (String code : strategies) {
            if (catalog.find(code) == null) {
                throw new IllegalArgumentException("Unknown variant strategy \"" + code
                        + "\" -- registered codes are: " + String.join(", ", registeredCodes())
                        + "; register a new strategy in judge/variant-strategy-catalog.json first");
            }
        }
        int ceiling = SysConfigInts.positiveInt(
                genGateway.getSysConfig(KEY_MAX_ROWS), DEFAULT_MAX_ROWS);
        int count = request.count() == null ? 0 : request.count();
        if (count < 1 || count > ceiling) {
            throw new ServiceException("Variant expansion count " + count
                    + " is outside the allowed range 1-" + ceiling
                    + "; raise the ceiling on the " + SETTINGS_PATH
                    + " page under key " + KEY_MAX_ROWS + " or submit a smaller batch",
                    BizErrorCode.AI_FORMAT_ERROR);
        }
        String setName = request.setName() == null ? "" : request.setName().trim();
        if (setName.isEmpty()) {
            throw new ServiceException("Variant expansion needs the target evaluation-set name "
                    + "(the produced rows are appended to that set)", BizErrorCode.AI_FORMAT_ERROR);
        }
        int version = latestVersion(setName);
        List<Map<String, Object>> existing = version <= 0
                ? List.of() : core.sampleRows(setName, version);
        List<Map<String, Object>> seeds = planSeeds(request, existing);
        if (seeds.isEmpty()) {
            throw new ServiceException(refuseEmptySource(request.sourceType(), setName),
                    BizErrorCode.AI_FORMAT_ERROR);
        }

        List<String> codes = new ArrayList<>(count);
        List<Map<String, Object>> unitSeeds = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            codes.add(strategies.get(i % strategies.size()));
            unitSeeds.add(seeds.get((i / strategies.size()) % seeds.size()));
        }
        String batchId = "vb-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        events.record(JOB_KIND, batchId, batchId, "step",
                "Variant expansion batch " + batchId + " accepted: " + count
                        + " rows planned from " + strategies.size() + " strategies over "
                        + seeds.size() + " source rows",
                "setName=" + setName + " strategies=" + String.join(",", strategies));
        Thread worker = new Thread(() -> runBatch(batchId, setName, request.projectId(),
                request.operatorId(), codes, unitSeeds), "variant-expand-" + batchId);
        worker.setDaemon(true);
        worker.start();
        log.info("variant expansion accepted batchId={} set={} count={} strategies={}",
                batchId, setName, count, strategies);
        return batchId;
    }

    @Override
    public List<TaskProcessEvent> events(String batchId, long cursor, int limit) {
        return events.fetchSince(JOB_KIND, batchId, batchId, cursor, limit);
    }

    /**
     * Catalog rows for the run dialog. Deterministic legs are always open;
     * model legs reuse the executor's fail-soft switch read (same parser,
     * same shipped default), so this list and a submitted batch can never
     * disagree on whether a strategy runs.
     */
    @Override
    public List<VariantStrategyView> strategies() {
        List<VariantStrategyView> rows = new ArrayList<>();
        for (VariantStrategy strategy : catalog.strategies()) {
            boolean open = strategy.deterministic()
                    || SysConfigBooleans.parse(
                            genGateway.getSysConfig(strategy.enabledKey()), true);
            rows.add(new VariantStrategyView(strategy.code(), strategy.kind(),
                    strategy.description(),
                    strategy.deterministic() ? null : strategy.enabledKey(), open));
        }
        return List.copyOf(rows);
    }

    /**
     * Seed material of the batch. The evalset source keeps only rows without
     * generation lineage (see class note); the requirement source seeds one
     * row from the requirement title with its acceptance criteria drafted as
     * the expected answer (reviewable before any judge run consumes the set).
     */
    private List<Map<String, Object>> planSeeds(VariantExpandRequest request,
                                                List<Map<String, Object>> existing) {
        List<Map<String, Object>> seeds = new ArrayList<>();
        if (SOURCE_EVALSET.equals(request.sourceType())) {
            for (Map<String, Object> row : existing) {
                if (str(row.get("genBatch")).isBlank() && !str(row.get("input")).isBlank()) {
                    seeds.add(row);
                }
            }
            return seeds;
        }
        if (SOURCE_REQUIREMENT.equals(request.sourceType())) {
            if (request.requirementId() == null) {
                throw new ServiceException("Requirement-sourced variant expansion needs the "
                        + "requirementId of the requirement point to expand",
                        BizErrorCode.AI_FORMAT_ERROR);
            }
            CoreGateway.RequirementBrief brief = genGateway.getRequirement(request.requirementId());
            if (brief == null || brief.title() == null || brief.title().isBlank()) {
                throw new ServiceException("Requirement point #" + request.requirementId()
                        + " has no wording to expand from - confirm the requirement still "
                        + "exists, then submit the expansion again", BizErrorCode.AI_FORMAT_ERROR);
            }
            Map<String, Object> seed = new LinkedHashMap<>();
            seed.put("input", brief.title());
            seed.put("expected", brief.acceptanceCriteria() == null
                    ? "" : brief.acceptanceCriteria());
            seeds.add(seed);
            return seeds;
        }
        throw new ServiceException("Unknown variant-expansion source \"" + request.sourceType()
                + "\" - submit " + SOURCE_EVALSET + " (expand existing samples) or "
                + SOURCE_REQUIREMENT + " (expand one requirement point)",
                BizErrorCode.AI_FORMAT_ERROR);
    }

    private static String refuseEmptySource(String sourceType, String setName) {
        if (SOURCE_EVALSET.equals(sourceType)) {
            return "Evaluation set \"" + setName + "\" has no plain rows to expand - every row "
                    + "already carries a generation batch (expanding a variant of a variant "
                    + "would break exact-batch rollback) or the set was never published; "
                    + "seed the set first or select another source";
        }
        return "Variant expansion found no usable source rows for set \"" + setName + "\"";
    }

    /**
     * Background body: walks the planned units in order, refuses rows whose
     * variant came out identical to the source (a no-op variant would dilute
     * the set without adding coverage), then appends the produced rows to the
     * preserved union and publishes one new version through the core door.
     */
    void runBatch(String batchId, String setName, Long projectId, Long operatorId,
                  List<String> codes, List<Map<String, Object>> unitSeeds) {
        List<Map<String, Object>> produced = new ArrayList<>();
        try {
            for (int i = 0; i < codes.size(); i++) {
                String code = codes.get(i);
                Map<String, Object> seed = unitSeeds.get(i);
                VariantStrategy strategy = catalog.find(code);
                VariantOutcome outcome = strategy.deterministic()
                        ? deterministic.expand(code, str(seed.get("input")), str(seed.get("expected")))
                        : llmExecutor.expand(code, str(seed.get("input")), str(seed.get("expected")),
                                projectId == null ? 0L : projectId,
                                operatorId == null ? 0L : operatorId);
                if (outcome.input() == null || outcome.input().isBlank()
                        || outcome.input().equals(str(seed.get("input")))) {
                    events.record(JOB_KIND, batchId, batchId, "step",
                            "Planned row " + (i + 1) + "/" + codes.size() + " came out identical "
                                    + "under strategy \"" + code + "\", the slot was skipped",
                            "seedInput=" + abbreviate(str(seed.get("input"))));
                    continue;
                }
                produced.add(variantRow(outcome, batchId));
                if (produced.size() % EVENT_EVERY_ROWS == 0) {
                    events.record(JOB_KIND, batchId, batchId, "step",
                            "Variant expansion batch " + batchId + " produced "
                                    + produced.size() + "/" + codes.size() + " rows",
                            "strategy=" + code);
                }
            }
            if (produced.isEmpty()) {
                throw new ServiceException("Every planned variant came out identical to its "
                        + "source row, so nothing was published - deterministic casing and "
                        + "layout strategies no-op on text without ASCII letters or digits; "
                        + "add a model-driven strategy or widen the source wording");
            }
            int version = latestVersion(setName);
            List<Map<String, Object>> union = new ArrayList<>();
            for (Map<String, Object> row : version <= 0
                    ? List.<Map<String, Object>>of() : core.sampleRows(setName, version)) {
                union.add(preservedRow(row));
            }
            union.addAll(produced);
            core.publishSamples(setName, union, operatorId);
            events.record(JOB_KIND, batchId, batchId, "step",
                    "Variant expansion batch " + batchId + " published " + produced.size()
                            + " new rows into set \"" + setName + "\" (set now holds "
                            + union.size() + " rows)",
                    "unionRows=" + union.size());
            log.info("variant expansion published batchId={} set={} produced={} union={}",
                    batchId, setName, produced.size(), union.size());
        } catch (RuntimeException failure) {
            events.record(JOB_KIND, batchId, batchId, "error",
                    "Variant expansion batch " + batchId + " failed and nothing was published: "
                            + failure.getMessage(),
                    "failedAfter=" + produced.size() + " produced rows");
            log.warn("variant expansion failed batchId={} set={} reason={}",
                    batchId, setName, failure.getMessage());
        }
    }

    /** Newest published version of one set, 0 when the set never existed. */
    private int latestVersion(String setName) {
        int latest = 0;
        for (Map<String, Object> row : core.evalsetVersions()) {
            if (setName.equals(str(row.get("setName")))) {
                Object version = row.get("version");
                int value = version instanceof Number number ? number.intValue() : 0;
                latest = Math.max(latest, value);
            }
        }
        return latest;
    }

    private static Map<String, Object> variantRow(VariantOutcome outcome, String batchId) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("input", outcome.input());
        row.put("expected", outcome.expected());
        row.put("referenceDocs", List.of());
        row.put("source", LINEAGE_SOURCE);
        row.put("sensitive", 0);
        row.put("genBatch", batchId);
        return row;
    }

    /** Existing row re-emitted field-for-field so the union publish keeps provenance. */
    private static Map<String, Object> preservedRow(Map<String, Object> row) {
        Map<String, Object> kept = new LinkedHashMap<>();
        kept.put("input", row.get("input"));
        kept.put("expected", row.get("expected"));
        kept.put("referenceDocs", row.get("referenceDocs") == null
                ? List.of() : row.get("referenceDocs"));
        kept.put("source", row.get("source"));
        kept.put("sensitive", row.get("sensitive") == null ? 0 : row.get("sensitive"));
        String genBatch = str(row.get("genBatch"));
        kept.put("genBatch", genBatch.isBlank() ? null : genBatch);
        return kept;
    }

    private List<String> registeredCodes() {
        List<String> codes = new ArrayList<>();
        for (VariantStrategy strategy : catalog.strategies()) {
            codes.add(strategy.code());
        }
        return codes;
    }

    private static String str(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static String abbreviate(String value) {
        return value.length() <= 80 ? value : value.substring(0, 80) + "...";
    }

    /** Publish body builder kept on the gateway side; this seam only maps fields. */
    static Map<String, Object> publishBody(String setName, List<Map<String, Object>> samples,
                                           Long createdBy) {
        Map<String, Object> body = new HashMap<>();
        body.put("setName", setName);
        body.put("samples", samples);
        body.put("createdBy", createdBy);
        return body;
    }
}
