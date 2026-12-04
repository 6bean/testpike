package com.sixbean.testpike.aiservice.goldenreplay.domain.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.gen.domain.component.PairwiseSimilarity;
import com.sixbean.testpike.aiservice.gen.domain.component.SemanticMatcher;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.doc.domain.component.ExtractJsonParser;
import com.sixbean.testpike.aiservice.goldenreplay.api.dto.GoldenHeadReplayRequest;
import com.sixbean.testpike.aiservice.goldenreplay.api.dto.GoldenPipelineReplayRequest;
import com.sixbean.testpike.aiservice.goldenreplay.api.dto.GoldenReplayRequest;
import com.sixbean.testpike.aiservice.goldenreplay.api.dto.GoldenReplayResult;
import com.sixbean.testpike.aiservice.goldenreplay.api.dto.GoldenRouteReplayRequest;
import com.sixbean.testpike.aiservice.goldenreplay.api.dto.GoldenSelectionReplayRequest;
import com.sixbean.testpike.aiservice.goldenreplay.domain.component.GoldenPack;
import com.sixbean.testpike.aiservice.goldenreplay.domain.component.OutputDriftDigest;
import com.sixbean.testpike.aiservice.goldenreplay.domain.service.GoldenReplayService;
import com.sixbean.testpike.aiservice.judge.infrastructure.remote.JudgeCoreGateway;
import com.sixbean.testpike.aiservice.judge.infrastructure.remote.JudgeSampleBrief;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatCompletionRequest;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatMessage;
import com.sixbean.testpike.aiservice.llm.domain.LlmChatResult;
import com.sixbean.testpike.aiservice.llm.domain.LlmToolCall;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackNotice;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import com.sixbean.testpike.aiservice.llm.domain.component.SysConfigDoubles;
import com.sixbean.testpike.aiservice.llm.pipeline.BehaviorKernelAssembly;
import com.sixbean.testpike.aiservice.tool.domain.FcPlan;
import com.sixbean.testpike.aiservice.tool.domain.component.LlmFunctionCalling;
import com.sixbean.testpike.aiservice.tool.domain.component.ToolSelectionActual;
import com.sixbean.testpike.aiservice.tool.domain.component.ToolSelectionGoldenSample;
import com.sixbean.testpike.aiservice.tool.domain.component.ToolSelectionGoldenSetLoader;
import com.sixbean.testpike.aiservice.tool.domain.component.ToolSelectionPair;
import com.sixbean.testpike.aiservice.tool.domain.component.ToolSelectionReplay;
import com.sixbean.testpike.aiservice.tool.domain.component.ToolSelectionReplayOutcome;
import com.sixbean.testpike.aiservice.tool.domain.component.ToolSelectionReport;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.exception.ValidationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Golden-set replay executor (the replay side of the drift gate): reads the
 * domain's registered golden pack from the judge eval-set, runs every sample
 * through the two sides of one comparison axis, and lands the resulting pair
 * digests on the core drift ledger. The ledger re-derives the drift rate
 * server-side — this service never ships a verdict of its own, only
 * normalized digests.
 * <p>Three axes share one loop widened the mechanism without a
 * second replayer): the template axis (control vs candidate version of one
 * pinned model, the promotion-gate feed), the route axis (one released
 * template through two model routes, so a planned model switch is measured
 * before it ships) and the head axis (one template+model through the old and
 * the new assembler head, so an assembly-segment change is measured the same
 * way). On every axis the non-varied parts stay byte-identical between the
 * two sides — that is what makes the drift number mean the change.
 * <p>Refusal semantics (all BEFORE any model call, so a malformed comparison
 * burns no tokens): unknown domain mapping, empty pack, missing template row,
 * identical sides on any axis. Every refusal names the config key and the
 * page to fix it on.
 */
@Service
public class GoldenReplayServiceImpl implements GoldenReplayService {

    /** Single-source registry: template domain -> golden pack (judge eval-set). */
    public static final String KEY_PACK_MAPPING = "ai.behavior.golden-pack.mapping";
    /** Hot threshold for "the two titles say the same thing" on the golden pipeline axis. */
    public static final String KEY_SEMANTIC_THRESHOLD = "ai.behavior.golden-semantic-threshold";
    /** Shipped default and the interval a hand-typed value must stay inside. */
    static final double SHIPPED_SEMANTIC_THRESHOLD = 0.82;
    static final double SEMANTIC_THRESHOLD_MIN = 0.5;
    static final double SEMANTIC_THRESHOLD_MAX = 0.99;
    /** Full-release row status (mirrors core PromptTemplateStatus.FULL). */
    static final int TEMPLATE_STATUS_FULL = 2;
    /** Head-axis control side: the legacy assembly, bare template body sent as-is. */
    public static final String HEAD_REF_LEGACY = "bare-body-head";
    /** Head-axis candidate side: the production shape, kernel invariant leads the body. */
    public static final String HEAD_REF_KERNEL = "kernel-prefixed-head";
    /** Wire literals mirroring the core ledger axis kinds (HTTP boundary, same mirroring precedent as TEMPLATE_STATUS_FULL). */
    private static final String AXIS_ROUTE = "route";
    private static final String AXIS_HEAD = "head";
    private static final String AXIS_PIPELINE = "pipeline";
    private static final String AXIS_SELECTION = "selection";
    /** Ledger subject of the selection axis: the assistant's tool choice, not a prompt template family. */
    static final String SELECTION_DOMAIN = "tool";
    static final String SELECTION_NAME = "intent-selection";
    /** The shipped pack carries no version field; bump this when the pack file itself changes. */
    static final String SELECTION_PACK_NAME = "tool-selection-golden";
    static final int SELECTION_PACK_VERSION = 1;
    /**
     * Instruction both sides receive — the control variable of the selection
     * axis. Identical text on both sides is what makes the drift number mean
     * the model route.
     */
    static final String SELECTION_SYSTEM = "You are the product assistant. Decide whether the user's request"
            + " needs one of the provided tools. Call at most one tool, with the arguments its schema requires."
            + " When no tool is needed (greetings, thanks, capability questions), answer without calling any tool.";
    /** JSON fields an annotation list may hide behind (frozen eval-pack shapes). */
    private static final String[] ANNOTATION_ARRAY_FIELDS = {"requirements", "titles", "items", "cases"};

    private static final Logger log = LoggerFactory.getLogger(GoldenReplayServiceImpl.class);

    private final CoreGateway coreGateway;
    private final JudgeCoreGateway judgeCoreGateway;
    private final LlmFallbackChain llmFallbackChain;
    private final ProjectLlmRouter projectLlmRouter;
    private final LlmFunctionCalling llmFunctionCalling;
    private final ObjectMapper objectMapper;
    private final SemanticMatcher semanticMatcher;

    public GoldenReplayServiceImpl(CoreGateway coreGateway, JudgeCoreGateway judgeCoreGateway,
                                   LlmFallbackChain llmFallbackChain, ProjectLlmRouter projectLlmRouter,
                                   LlmFunctionCalling llmFunctionCalling, ObjectMapper objectMapper,
                                   SemanticMatcher semanticMatcher) {
        this.coreGateway = coreGateway;
        this.judgeCoreGateway = judgeCoreGateway;
        this.llmFallbackChain = llmFallbackChain;
        this.projectLlmRouter = projectLlmRouter;
        this.llmFunctionCalling = llmFunctionCalling;
        this.objectMapper = objectMapper;
        this.semanticMatcher = semanticMatcher;
    }

    @Override
    public GoldenReplayResult replay(GoldenReplayRequest request) {
        String domain = requireText(request.domain(), "template domain");
        String name = requireText(request.templateName(), "template name");
        Long candidateId = request.candidateVersionId();
        if (candidateId == null || candidateId <= 0) {
            throw new ValidationException("candidate template version id must be a positive number");
        }
        if (candidateId.equals(request.controlVersionId())) {
            throw new ValidationException(
                    "candidate and control must be two different template versions (id=" + candidateId + ")");
        }
        CoreGateway.PromptTemplateBrief candidate = detailOrThrow(candidateId, "candidate");
        CoreGateway.PromptTemplateBrief control = resolveControl(request, name, domain);
        if (candidateId.equals(control.id())) {
            throw new ValidationException("the resolved full-release control version is the candidate itself "
                    + "(id=" + candidateId + ") — promote another version first or name a different control");
        }

        GoldenPack pack = resolvePack(domain);
        List<JudgeSampleBrief> samples = requireSamples(pack);
        long projectId = request.projectId() == null ? 0L : request.projectId();
        boolean hintPinned = isPinned(request.modelHint());
        String model = resolvePinnedModel(request.modelHint(), projectId);
        LlmFallbackNotice notice = new LlmFallbackNotice(null, request.projectId(),
                "黄金样本集回放漂移对比（" + domain + "）");

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("templateDomain", domain);
        body.put("templateName", name);
        body.put("candidateVersionId", candidateId);
        body.put("controlVersionId", control.id());
        return runComparison(domain, name, pack, body, samples,
                input -> callTemplate(control.content(), input, model, projectId, notice),
                input -> callTemplate(candidate.content(), input, model, projectId, notice),
                "replay model=" + model + " pin=" + (hintPinned ? "explicit" : "project-routing")
                        + " samples=" + samples.size());
    }

    @Override
    public GoldenReplayResult replayRouteSwitch(GoldenRouteReplayRequest request) {
        String domain = requireText(request.domain(), "template domain");
        String name = requireText(request.templateName(), "template name");
        String controlModel = requireText(request.controlModel(), "control model route");
        String candidateModel = requireText(request.candidateModel(), "candidate model route");
        if (controlModel.equals(candidateModel)) {
            throw new ValidationException("route comparison needs two different model routes "
                    + "(both sides are \"" + candidateModel + "\")");
        }
        CoreGateway.PromptTemplateBrief released = requireReleasedRow(name, domain);
        GoldenPack pack = resolvePack(domain);
        List<JudgeSampleBrief> samples = requireSamples(pack);
        long projectId = request.projectId() == null ? 0L : request.projectId();
        LlmFallbackNotice notice = new LlmFallbackNotice(null, request.projectId(),
                "模型换档黄金回放漂移对比（" + domain + "）");
        // Control variable: one byte-identical production head on both sides.
        String head = BehaviorKernelAssembly.prefixKernelClause(
                released.content() == null ? "" : released.content());
        Map<String, Object> body = axisBody(domain, name, AXIS_ROUTE, controlModel, candidateModel);
        return runComparison(domain, name, pack, body, samples,
                input -> callHead(head, input, controlModel, projectId, notice),
                input -> callHead(head, input, candidateModel, projectId, notice),
                "route axis control=" + controlModel + " candidate=" + candidateModel
                        + " templateRow=" + released.id() + " samples=" + samples.size());
    }

    @Override
    public GoldenReplayResult replayHeadSwitch(GoldenHeadReplayRequest request) {
        String domain = requireText(request.domain(), "template domain");
        String name = requireText(request.templateName(), "template name");
        CoreGateway.PromptTemplateBrief released = requireReleasedRow(name, domain);
        GoldenPack pack = resolvePack(domain);
        List<JudgeSampleBrief> samples = requireSamples(pack);
        long projectId = request.projectId() == null ? 0L : request.projectId();
        boolean hintPinned = isPinned(request.modelHint());
        String model = resolvePinnedModel(request.modelHint(), projectId);
        LlmFallbackNotice notice = new LlmFallbackNotice(null, request.projectId(),
                "装配段变更黄金回放漂移对比（" + domain + "）");
        String content = released.content() == null ? "" : released.content();
        String legacyHead = content;
        String kernelHead = BehaviorKernelAssembly.prefixKernelClause(content);
        Map<String, Object> body = axisBody(domain, name, AXIS_HEAD, HEAD_REF_LEGACY, HEAD_REF_KERNEL);
        return runComparison(domain, name, pack, body, samples,
                input -> callHead(legacyHead, input, model, projectId, notice),
                input -> callHead(kernelHead, input, model, projectId, notice),
                "head axis model=" + model + " pin=" + (hintPinned ? "explicit" : "project-routing")
                        + " control=" + HEAD_REF_LEGACY + " candidate=" + HEAD_REF_KERNEL
                        + " samples=" + samples.size());
    }

    /**
     * Pipeline axis replay (piece 3 of the pipeline-wide golden evaluation):
     * the golden pack's document material is pushed through the live
     * extraction shape — the released template behind the production kernel
     * head on the project's effective route, outputs parsed by the same
     * {@link ExtractJsonParser} the extraction chain uses (no second parser)
     * — and the annotation/produced pair list lands on the core
     * pipeline-verdict face where the three rates are re-derived. The verdict
     * row is pinned with the live replay-input fingerprint (watch watermark),
     * so a landed replay immediately satisfies the change-watch until the
     * inputs move again.
     */
    @Override
    public GoldenReplayResult replayPipeline(GoldenPipelineReplayRequest request) {
        String domain = requireText(request.domain(), "pipeline template domain");
        String name = requireText(request.templateName(), "pipeline template name");
        CoreGateway.PromptTemplateBrief released = requireReleasedRow(name, domain);
        GoldenPack pack = resolvePack(domain);
        List<JudgeSampleBrief> samples = requireSamples(pack);
        List<String> expectedTitles = new ArrayList<>();
        for (JudgeSampleBrief sample : samples) {
            expectedTitles.addAll(annotationTitles(sample.expected()));
        }
        if (expectedTitles.isEmpty()) {
            throw new ValidationException("golden pack " + pack.setName() + " version " + pack.version()
                    + " carries no annotation titles — record the expected requirement titles on the"
                    + " samples in the eval management page before a pipeline replay");
        }
        long projectId = request.projectId() == null ? 0L : request.projectId();
        CoreGateway.GoldenPipelineWatchBrief watch =
                coreGateway.goldenPipelineWatch(projectId, domain, name);
        String fingerprint = watch == null || watch.currentFingerprint() == null
                ? "unknown-input-" + OutputDriftDigest.packDigest(samples).substring(0, 12)
                : watch.currentFingerprint();
        String lastDigest = watch == null ? null : watch.lastReplayDigest();
        String controlRef = lastDigest == null || lastDigest.isBlank()
                ? "never-replayed" : "last@" + head12(lastDigest);
        String candidateRef = "replay@" + head12(fingerprint);
        LlmFallbackNotice notice = new LlmFallbackNotice(null, request.projectId(),
                "流水线黄金回放漂移对比（" + domain + "）");
        String head = BehaviorKernelAssembly.prefixKernelClause(
                released.content() == null ? "" : released.content());
        String model = projectLlmRouter.route(projectId).modelName();
        ExtractJsonParser parser = new ExtractJsonParser(objectMapper);
        List<Map<String, Object>> producedItems = new ArrayList<>();
        for (JudgeSampleBrief sample : samples) {
            String raw = callHead(head, sample.input(), model, projectId, notice);
            List<Map<String, Object>> items;
            try {
                items = parser.parse(raw);
            } catch (RuntimeException parseRefusal) {
                log.warn("pipeline replay sample {} output not parseable ({}), measured as zero items",
                        sample.id(), parseRefusal.getMessage());
                continue;
            }
            for (Map<String, Object> item : items) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("title", item.get("title"));
                row.put("evidenceAnchored", item.get("evidence") != null);
                producedItems.add(row);
            }
        }
        Map<String, Object> body = axisBody(domain, name, AXIS_PIPELINE, controlRef, candidateRef);
        body.put("packName", pack.setName());
        body.put("packVersion", pack.version());
        body.put("snapshotDigest", fingerprint);
        body.put("expectedTitles", expectedTitles);
        body.put("producedItems", producedItems);
        Map<String, Object> semanticRates = semanticRates(expectedTitles, producedItems, projectId, domain, name);
        if (semanticRates != null) {
            body.put("semanticRates", semanticRates);
        }
        body.put("note", "pipeline axis samples=" + samples.size() + " produced=" + producedItems.size()
                + " control=" + controlRef + " model=" + model
                + (semanticRates == null ? " semantic=unavailable(exact fallback)" : " semantic=on"));
        coreGateway.postGoldenPipelineVerdict(body);
        log.info("golden pipeline replay landed domain={} name={} samples={} produced={} digest={}",
                domain, name, samples.size(), producedItems.size(), head12(fingerprint));
        return new GoldenReplayResult(domain, name, pack.setName(), pack.version(),
                fingerprint, samples.size(), producedItems.size());
    }

    /**
     * Semantic reading of the same pair lists the exact columns were measured
     * on: one batched embedding round-trip through {@link SemanticMatcher} (the
     * repository's only embedding/cosine source) and the hot threshold decides
     * which title counts as covered. A missing annotation title or an empty
     * output measures as zero coverage rather than being skipped. When the
     * embedding route refuses (no model row, provider error, dimension drift),
     * the method answers null: the ledger then judges on the exact reading and
     * the note says so — never a fabricated semantic number, never a silent pass.
     */
    private Map<String, Object> semanticRates(List<String> expectedTitles,
                                              List<Map<String, Object>> producedItems,
                                              long projectId, String domain, String name) {
        List<String> producedTitles = new ArrayList<>();
        int unanchored = 0;
        for (Map<String, Object> item : producedItems) {
            Object title = item.get("title");
            if (title != null && !String.valueOf(title).isBlank()) {
                producedTitles.add(String.valueOf(title));
            }
            if (!Boolean.TRUE.equals(item.get("evidenceAnchored"))) {
                unanchored++;
            }
        }
        if (producedTitles.isEmpty()) {
            Map<String, Object> zero = new LinkedHashMap<>();
            zero.put("recallPercent", BigDecimal.ZERO.setScale(2));
            zero.put("precisionPercent", BigDecimal.ZERO.setScale(2));
            zero.put("hallucinationPercent", percent(unanchored, producedItems.size()));
            return zero;
        }
        double threshold = SysConfigDoubles.parse(coreGateway.getSysConfig(KEY_SEMANTIC_THRESHOLD),
                SHIPPED_SEMANTIC_THRESHOLD, SEMANTIC_THRESHOLD_MIN, SEMANTIC_THRESHOLD_MAX);
        try {
            PairwiseSimilarity match = semanticMatcher.bestMatches(expectedTitles, producedTitles, projectId);
            int covered = 0;
            for (Double best : match.expectedBest()) {
                if (best != null && best >= threshold) {
                    covered++;
                }
            }
            int outputCovered = 0;
            for (Double best : match.producedBest()) {
                if (best != null && best >= threshold) {
                    outputCovered++;
                }
            }
            Map<String, Object> rates = new LinkedHashMap<>();
            rates.put("recallPercent", percent(covered, expectedTitles.size()));
            rates.put("precisionPercent", percent(outputCovered, producedTitles.size()));
            rates.put("hallucinationPercent", percent(unanchored, producedItems.size()));
            return rates;
        } catch (ServiceException unavailable) {
            log.warn("golden pipeline semantic comparison unavailable, verdict falls back to the exact reading"
                    + " domain={} name={} projectId={} cause={}", domain, name, projectId, unavailable.getMessage());
            return null;
        }
    }

    /** Percentage with the ledger's 2-decimal form; a zero total measures as zero, not as a division error. */
    private static BigDecimal percent(int part, int total) {
        if (total <= 0) {
            return BigDecimal.ZERO.setScale(2);
        }
        return BigDecimal.valueOf(part)
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(total), 2, RoundingMode.HALF_UP);
    }

    /**
     * Selection axis replay: the shipped intent-selection golden pack runs
     * through two model routes on the project's own tool assembly. Each sample
     * becomes one function-calling turn per side; the selected tool name and
     * its arguments canonicalize into the shared digest shape, and both judged
     * reports ride along in the note. The ledger never receives a self-declared
     * pass — only digests plus the three measured rates.
     */
    @Override
    public GoldenReplayResult replaySelection(GoldenSelectionReplayRequest request) {
        String controlModel = requireText(request.controlModel(), "control model route");
        String candidateModel = requireText(request.candidateModel(), "candidate model route");
        if (controlModel.equals(candidateModel)) {
            throw new ValidationException("an intent-selection comparison needs two different model routes"
                    + " (both sides are \"" + candidateModel + "\")");
        }
        long projectId = request.projectId() == null ? 0L : request.projectId();
        List<ToolSelectionGoldenSample> samples = new ToolSelectionGoldenSetLoader(objectMapper).load();
        FcPlan plan = llmFunctionCalling.assemblePlan(projectId, null);
        if (plan.isEmpty()) {
            throw new ValidationException("project " + projectId + " assembles no executable tool, so an"
                    + " intent-selection replay would measure nothing. Enable at least one executable tool on"
                    + " that project's tool assembly page, then replay.");
        }
        LlmFallbackNotice notice = new LlmFallbackNotice(null, request.projectId(),
                "intent selection golden replay drift comparison");
        ToolSelectionReplayOutcome outcome = ToolSelectionReplay.run(samples,
                sample -> selectOnce(sample, controlModel, projectId, plan, notice),
                sample -> selectOnce(sample, candidateModel, projectId, plan, notice));
        Map<String, Object> body = axisBody(SELECTION_DOMAIN, SELECTION_NAME, AXIS_SELECTION,
                controlModel, candidateModel);
        body.put("packName", SELECTION_PACK_NAME);
        body.put("packVersion", SELECTION_PACK_VERSION);
        body.put("snapshotDigest", outcome.snapshotDigest());
        body.put("pairs", pairMaps(outcome.pairs()));
        body.put("note", "selection axis samples=" + samples.size()
                + " drifted=" + outcome.driftedCount()
                + " control[" + rates(outcome.control()) + "]"
                + " candidate[" + rates(outcome.candidate()) + "]");
        coreGateway.postGoldenDriftVerdict(body);
        log.info("golden selection replay landed control={} candidate={} samples={} drifted={} digest={}",
                controlModel, candidateModel, samples.size(), outcome.driftedCount(),
                head12(outcome.snapshotDigest()));
        return new GoldenReplayResult(SELECTION_DOMAIN, SELECTION_NAME, SELECTION_PACK_NAME,
                SELECTION_PACK_VERSION, outcome.snapshotDigest(), samples.size(), outcome.driftedCount());
    }

    /**
     * One selection turn: the shared instruction plus the project's assembled
     * tool definitions, the utterance as user turn. The first tool call is the
     * selection (a turn without calls is how silence is measured); the wire
     * name is mapped back to its catalog name through the plan index, so a
     * provider-side alias never reads as a wrong tool.
     */
    private ToolSelectionActual selectOnce(ToolSelectionGoldenSample sample, String model, long projectId,
                                          FcPlan plan, LlmFallbackNotice notice) {
        List<ChatMessage> messages = List.of(
                new ChatMessage("system", SELECTION_SYSTEM),
                new ChatMessage("user", sample.utterance()));
        ChatCompletionRequest decorated = llmFunctionCalling.decorate(
                new ChatCompletionRequest(model, messages, null, null), plan);
        LlmChatResult result = llmFallbackChain.chat(decorated, projectId, notice, true);
        List<LlmToolCall> calls = result == null ? null : result.toolCalls();
        if (calls == null || calls.isEmpty()) {
            return new ToolSelectionActual(sample.id(), "", null);
        }
        LlmToolCall call = calls.get(0);
        return new ToolSelectionActual(sample.id(), catalogName(plan, call.name()),
                argumentsOf(sample, call));
    }

    /** Wire name back to the catalog name (identity unless an alias was assigned). */
    private static String catalogName(FcPlan plan, String wireName) {
        if (wireName == null || wireName.isBlank()) {
            return "";
        }
        var item = plan.index().get(wireName);
        return item == null ? wireName : item.name();
    }

    /** Argument AST of one call; a broken payload reads as "no arguments" and is logged, never guessed. */
    private JsonNode argumentsOf(ToolSelectionGoldenSample sample, LlmToolCall call) {
        String raw = call.argumentsJson();
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readTree(raw);
        } catch (Exception broken) {
            log.warn("selection replay sample {} carried an unparsable argument payload ({}), measured as no arguments",
                    sample.id(), broken.getMessage());
            return null;
        }
    }

    private static List<Map<String, Object>> pairMaps(List<ToolSelectionPair> pairs) {
        List<Map<String, Object>> rows = new ArrayList<>(pairs.size());
        for (ToolSelectionPair pair : pairs) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("sampleKey", pair.sampleKey());
            row.put("controlDigest", pair.controlDigest());
            row.put("candidateDigest", pair.candidateDigest());
            rows.add(row);
        }
        return rows;
    }

    /** One side's three rates as percentage points, kept apart so an argument drop never hides inside tool accuracy. */
    private static String rates(ToolSelectionReport report) {
        return "tool=" + pp(report.toolAccuracy()) + " args=" + pp(report.argumentAccuracy())
                + " silence=" + pp(report.silenceHonesty());
    }

    private static String pp(double rate) {
        return Math.round(rate * 100) + "pp";
    }

    /** Annotation titles of one sample: JSON array/object forms first, plain lines as fallback. */
    private List<String> annotationTitles(String expected) {
        if (expected == null || expected.isBlank()) {
            return List.of();
        }
        List<String> titles = new ArrayList<>();
        try {
            JsonNode root = objectMapper.readTree(expected);
            if (root.isArray()) {
                collectTitleEntries(root, titles);
            } else {
                for (String field : ANNOTATION_ARRAY_FIELDS) {
                    JsonNode array = root.path(field);
                    if (array.isArray()) {
                        collectTitleEntries(array, titles);
                        break;
                    }
                }
            }
        } catch (Exception notJson) {
            titles.clear();
        }
        if (!titles.isEmpty()) {
            return titles;
        }
        for (String line : expected.split("\\R")) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty()) {
                titles.add(trimmed);
            }
        }
        return titles;
    }

    private static void collectTitleEntries(JsonNode array, List<String> out) {
        for (JsonNode element : array) {
            if (element.isTextual() && !element.asText().isBlank()) {
                out.add(element.asText().trim());
            } else if (element.isObject()) {
                String title = element.path("title").asText(element.path("name").asText(""));
                if (!title.isBlank()) {
                    out.add(title.trim());
                }
            }
        }
    }

    private static String head12(String value) {
        return value.length() <= 12 ? value : value.substring(0, 12);
    }

    private CoreGateway.PromptTemplateBrief resolveControl(GoldenReplayRequest request,
                                                           String name, String domain) {
        Long controlId = request.controlVersionId();
        if (controlId != null && controlId > 0) {
            return detailOrThrow(controlId, "control");
        }
        return requireReleasedRow(name, domain);
    }

    /**
     * The family's current full-release row — the fixed template side of the
     * route and head axes (the template text is never the varied subject
     * there). A refusal names the family and stays before any model call.
     */
    private CoreGateway.PromptTemplateBrief requireReleasedRow(String name, String domain) {
        CoreGateway.PromptTemplateBrief released =
                coreGateway.promptTemplateLatestByStatus(name, domain, TEMPLATE_STATUS_FULL);
        if (released == null || released.id() == null) {
            throw new ValidationException("template family " + domain + "/" + name
                    + " has no full-release version to compare against — a golden replay needs a released control version");
        }
        return released;
    }

    private List<JudgeSampleBrief> requireSamples(GoldenPack pack) {
        List<JudgeSampleBrief> samples = judgeCoreGateway.listSamples(pack.setName(), pack.version());
        if (samples == null || samples.isEmpty()) {
            throw new ValidationException("golden pack " + pack.setName() + " version " + pack.version()
                    + " has no samples — freeze the sample set in the eval management page before replaying");
        }
        return samples;
    }

    private static boolean isPinned(String modelHint) {
        return modelHint != null && !modelHint.isBlank();
    }

    private String resolvePinnedModel(String modelHint, long projectId) {
        return isPinned(modelHint) ? modelHint.trim() : projectLlmRouter.route(projectId).modelName();
    }

    /** Non-template axis body: subjects live on the ref pair, never on template FKs. */
    private static Map<String, Object> axisBody(String domain, String name, String kind,
                                                String controlRef, String candidateRef) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("templateDomain", domain);
        body.put("templateName", name);
        body.put("comparisonKind", kind);
        body.put("controlRef", controlRef);
        body.put("candidateRef", candidateRef);
        return body;
    }

    /**
     * The single replay loop every axis shares (R40: no second replayer):
     * per sample it runs the two side-operators, normalizes both outputs to
     * digests and posts the pair list plus the axis-specific body fields to
     * the core ledger. The drifted count returned is only an echo — the
     * authoritative rate is re-derived server-side.
     */
    private GoldenReplayResult runComparison(String domain, String name, GoldenPack pack,
                                             Map<String, Object> body, List<JudgeSampleBrief> samples,
                                             Function<String, String> controlSide,
                                             Function<String, String> candidateSide, String note) {
        String snapshotDigest = OutputDriftDigest.packDigest(samples);
        List<Map<String, Object>> pairs = new ArrayList<>(samples.size());
        int drifted = 0;
        for (JudgeSampleBrief sample : samples) {
            String controlDigest = OutputDriftDigest.digestOf(controlSide.apply(sample.input()));
            String candidateDigest = OutputDriftDigest.digestOf(candidateSide.apply(sample.input()));
            if (!controlDigest.equals(candidateDigest)) {
                drifted++;
            }
            Map<String, Object> pair = new LinkedHashMap<>();
            pair.put("sampleKey", String.valueOf(sample.id()));
            pair.put("controlDigest", controlDigest);
            pair.put("candidateDigest", candidateDigest);
            pairs.add(pair);
        }
        body.put("packName", pack.setName());
        body.put("packVersion", pack.version());
        body.put("snapshotDigest", snapshotDigest);
        body.put("pairs", pairs);
        body.put("note", note);
        coreGateway.postGoldenDriftVerdict(body);
        log.info("golden replay landed kind={} domain={} name={} samples={} drifted={} digest={}",
                body.getOrDefault("comparisonKind", "template"), domain, name,
                samples.size(), drifted, snapshotDigest.substring(0, 12));
        return new GoldenReplayResult(domain, name, pack.setName(), pack.version(),
                snapshotDigest, samples.size(), drifted);
    }

    private CoreGateway.PromptTemplateBrief detailOrThrow(long templateVersionId, String side) {
        CoreGateway.PromptTemplateBrief row = coreGateway.promptTemplateDetail(templateVersionId);
        if (row == null || row.id() == null) {
            throw new ValidationException(side + " template version " + templateVersionId
                    + " no longer exists — re-check the version on the prompt template management page");
        }
        return row;
    }

    private GoldenPack resolvePack(String domain) {
        String setName = null;
        int version = 0;
        String raw = coreGateway.getSysConfig(KEY_PACK_MAPPING);
        if (raw != null && !raw.isBlank()) {
            try {
                JsonNode node = objectMapper.readTree(raw).path(domain);
                if (!node.isMissingNode() && !node.isNull()) {
                    setName = node.path("setName").asText(null);
                    version = node.path("version").asInt(0);
                }
            } catch (Exception parseFailure) {
                log.warn("golden pack mapping for key {} is not valid JSON, refusing replay: {}",
                        KEY_PACK_MAPPING, parseFailure.getMessage());
            }
        }
        if (setName == null || setName.isBlank() || version <= 0) {
            throw new ValidationException("域名 " + domain + " 尚未登记黄金样本包：请到 系统设置→参数设置，"
                    + "在参数 " + KEY_PACK_MAPPING + " 中补充 {\"" + domain
                    + "\":{\"setName\":\"评测集名称\",\"version\":版本号}} 后重试，保存后立即生效");
        }
        return new GoldenPack(setName.trim(), version);
    }

    /**
     * One version side of the template-axis comparison: the replayed version's
     * template body behind the shared kernel invariant (single-source head
     * from {@link BehaviorKernelAssembly}, so the drift verdict compares the
     * exact head shape production traffic sends — same clause, same cache
     * prefix, never a bare body) and the sample input as user turn.
     */
    private String callTemplate(String templateContent, String sampleInput, String model,
                                long projectId, LlmFallbackNotice notice) {
        String head = BehaviorKernelAssembly.prefixKernelClause(
                templateContent == null ? "" : templateContent);
        return callHead(head, sampleInput, model, projectId, notice);
    }

    /** One model call with a fully-assembled head and the sample input as user turn. */
    private String callHead(String head, String sampleInput, String model,
                            long projectId, LlmFallbackNotice notice) {
        List<ChatMessage> messages = List.of(
                new ChatMessage("system", head),
                new ChatMessage("user", sampleInput == null ? "" : sampleInput));
        LlmChatResult result = llmFallbackChain.chat(
                new ChatCompletionRequest(model, messages, null, null), projectId, notice, true);
        return result == null ? null : result.content();
    }

    private static String requireText(String value, String label) {
        if (value == null || value.isBlank()) {
            throw new ValidationException(label + " is required for a golden replay");
        }
        return value.trim();
    }
}
