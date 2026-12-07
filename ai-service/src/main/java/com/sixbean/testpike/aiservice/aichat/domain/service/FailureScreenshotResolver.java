package com.sixbean.testpike.aiservice.aichat.domain.service;

import com.sixbean.testpike.common.pipeline.DenialGuidanceFrame;
import com.sixbean.testpike.aiservice.aichat.domain.component.FailureDiagnosis;
import com.sixbean.testpike.aiservice.aichat.domain.component.FailureScenePromptTemplate;
import com.sixbean.testpike.aiservice.aichat.domain.component.FailureScreenshotBytesFetcher;
import com.sixbean.testpike.aiservice.aichat.domain.component.FailureScreenshotEvidence;
import com.sixbean.testpike.aiservice.aichat.infrastructure.remote.TaskScreenshotView;
import com.sixbean.testpike.aiservice.doc.domain.component.VisionOutputSchema;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.pipeline.BehaviorKernelAssembly;
import com.sixbean.testpike.aiservice.llm.domain.component.AiCallLogWriter;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import com.sixbean.testpike.aiservice.llm.domain.component.SysConfigInts;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionChatFaceRerun;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionContextValues;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionFeatureRegistry;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionPromptFamilyReader;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionReadRound;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionRunRecorder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.Base64;
import java.util.List;
import java.util.Map;
import com.sixbean.testpike.aiservice.llm.domain.component.SysConfigBooleans;
import com.sixbean.testpike.aiservice.ocr.api.dto.OcrFallbackOutcome;
import com.sixbean.testpike.aiservice.ocr.domain.service.OcrTextFallbackReader;

/**
 * Failure-scene screenshot round-trip (AO batch AO-8 screenshot
 * multimodal): when a badge-deep-link question carries a RESOLVED diagnosis
 * and the vision application point is switched on, the last screenshot
 * artifact of that execution is fetched through core's F-8 door, read by the
 * configured vision model, and the resulting observation rides the dialog
 * prompt next to the diagnosis.
 * <p>Gate posture (7a one-application-point-one-switch, R32 shipped-on):
 * <ul>
 * <li>sub-switch {@code ai.vision.failure-screenshot} off = silent pass-
 * through: the deterministic text-only chain, zero artifact reads, zero
 * model calls, zero extra frames (acceptance = "off state returns to the
 * deterministic chain with no half-baked side effects");</li>
 * <li>sub-switch on but the master gate {@code ai.vision.enabled} off =
 * ONE honest state frame naming both literal keys and where to open them
 * (system settings) — someone configured the sub-switch, so the refusal
 * must say which door blocked it, never silence;</li>
 * <li>no enabled visual catalogue row = refused with the single-source guidance
 * — the project text router is NEVER borrowed to pretend vision (a text
 * model receiving no image would confidently invent a scene);</li>
 * <li>missing artifact / door down / provider failure = degraded with the
 * reason named, the text-only turn still runs (the screenshot is an
 * enhancement, blocking the whole answer on it would be worse).</li>
 * </ul>
 * <p>Storage posture (stage-2 fix, live-proven ): the presigned GET
 * url points at the deployment's own storage host, which cloud vision
 * providers cannot reach server-side (Dashscope rejects it with 400), so this
 * service downloads the artifact bytes once through {@link
 * FailureScreenshotBytesFetcher} and inlines them as a base64 data url — the
 * same shape VisualLocateServiceImpl ships. The ownership gate and storage
 * routing stay single-sourced in core's F-8 door; only the bytes transit, and
 * only after that door approved the url.
 * <p>Cost posture: one call_log row per model round-trip through
 * {@link AiCallLogWriter} (same door as every other application point).
 */
@Service
public class FailureScreenshotResolver implements VisionChatFaceRerun {

    /** Vision master gate (shared upstream switch, V155 seed). */
    static final String KEY_VISION_ENABLED = "ai.vision.enabled";
    /** This application point's own switch (V308 seed, shipped on per R32). */
    static final String KEY_POINT_ENABLED = "ai.vision.failure-screenshot";
    /** Vision model key (single-sourced with visual locate, V156 seed). */
    /** Hard cap of the inlined screenshot bytes (V309 seed, hot-tunable). */
    static final String KEY_MAX_BYTES = "ai.vision.failure-screenshot-max-bytes";
    /** Vision-less OCR fallback gate . */
    static final String KEY_OCR_FALLBACK_ENABLED = "ai.ocr.fallback.enabled";
    /** Density floor for the OCR dense verdict (V520 seed, default 3, hot-tunable). */
    static final String KEY_OCR_LINE_MIN = "ai.ocr.fallback-line-min";
    /** Floor fallback when the key is absent/illegal. */
    static final int DEFAULT_MIN_LINES = 3;
    /** Fallback cap when the key is absent/illegal = 8 MB. */
    static final int DEFAULT_MAX_BYTES = 8 * 1024 * 1024;
    /** tp_ai_call_log function label for this application point. */
    private static final String FUNCTION_NAME = "对话失败现场读图";
    /** Prompt-weight bound of the vision observation block. */
    private static final int SCENE_MAX_CHARS = 600;

    /** Named reason when the vision answer carries no readable description. */
    private static final String EMPTY_SCENE_REASON = "视觉模型没有给出这张截图的可读描述"; // no-cjk-keep: user-facing degraded line, keyed with the surface i18n batch

    private static final Logger log = LoggerFactory.getLogger(FailureScreenshotResolver.class);

    /** Behaviour-directive gate key for failure-screenshot reading (factory default on). */
    public static final String KEY_DIRECTIVES_ENABLED = "ai.aichat.failure-scene-directives.enabled";

    /** Template family (tp_prompt_template name/domain pair). */
    public static final String TEMPLATE_NAME = "aichat-failure-scene-directives";
    public static final String TEMPLATE_DOMAIN = "aichat-failure-scene";

    private final CoreGateway coreGateway;
    private final FailureScenePromptTemplate promptTemplate;
    private final FailureScreenshotBytesFetcher bytesFetcher;
    private final OcrTextFallbackReader fallbackReader;
    private final VisionRunRecorder visionRunRecorder;

    /** Single-source read round shared with every single-picture face. */
    private final VisionReadRound readRound;

    /** Published family reader; {@code null} in the test seams keeps the built-in path. */
    private final VisionPromptFamilyReader promptFamilyReader;
    private final ProjectLlmRouter llmRouter;

    @Autowired
    public FailureScreenshotResolver(CoreGateway coreGateway, FailureScenePromptTemplate promptTemplate,
                                     FailureScreenshotBytesFetcher bytesFetcher,
                                     OcrTextFallbackReader fallbackReader,
                                     VisionRunRecorder visionRunRecorder,
                                     VisionReadRound readRound,
                                     VisionPromptFamilyReader promptFamilyReader,
                                     ProjectLlmRouter llmRouter) {
        this.coreGateway = coreGateway;
        this.promptTemplate = promptTemplate;
        this.bytesFetcher = bytesFetcher;
        this.fallbackReader = fallbackReader;
        this.visionRunRecorder = visionRunRecorder;
        this.readRound = readRound;
        this.promptFamilyReader = promptFamilyReader;
        this.llmRouter = llmRouter;
    }

    /** Seam without the fallback reader (head-directive tests): legacy refusal on blank model. */
    public FailureScreenshotResolver(CoreGateway coreGateway, LlmFallbackChain llmFallbackChain,
                                     AiCallLogWriter aiCallLogWriter,
                                     FailureScenePromptTemplate promptTemplate,
                                     FailureScreenshotBytesFetcher bytesFetcher,
                                     VisionRunRecorder visionRunRecorder,
                                     ProjectLlmRouter llmRouter) {
        this(coreGateway, promptTemplate, bytesFetcher, null, visionRunRecorder,
                new VisionReadRound(llmFallbackChain, aiCallLogWriter, visionRunRecorder, null), null, llmRouter);
    }

    /**
     * Behaviour-kernel head for one scene read (R40 single source): the
     * gate/read/degrade sequence lives in BehaviorKernelAssembly. The
     * failure detail anchor stays code-side in the user turn.
     */
    String behaviorDirectivesHead() {
        return BehaviorKernelAssembly.assembleHeadFromGateway(coreGateway,
                KEY_DIRECTIVES_ENABLED, TEMPLATE_NAME, TEMPLATE_DOMAIN,
                FailureScenePromptTemplate.SYSTEM,
                "行为指令模板读路径不可用，本轮失败现场读图回退内置契约");
    }

    /**
     * Head for this run: the face's published vision family when one exists,
     * else the legacy dialog directive route, else the built-in contract. The
     * resolved tier carries the version the ledger pins, so a stored run names
     * a family version only when one was really sent.
     */
    VisionPromptFamilyReader.ResolvedFamily resolvePromptFamily() {
        String gate = coreGateway.getSysConfig(KEY_DIRECTIVES_ENABLED);
        return promptFamilyReader == null
                ? VisionPromptFamilyReader.withoutReader(gate, this::behaviorDirectivesHead)
                : promptFamilyReader.resolveGated(VisionOutputSchema.Feature.FAILURE_SCREENSHOT,
                        FailureScenePromptTemplate.SYSTEM, gate, this::behaviorDirectivesHead);
    }

    /**
     * Try the screenshot round-trip for one resolved diagnosis. Anything that
     * is not a resolved diagnosis short-circuits to {@link
     * FailureScreenshotEvidence#NONE} before the gates are even read — no
     * execution on the table means no scene to look at.
     */
    public FailureScreenshotEvidence resolve(long projectId, FailureDiagnosis diagnosis) {
        if (diagnosis == null || !diagnosis.resolved()) {
            return FailureScreenshotEvidence.NONE;
        }
        if (!SysConfigBooleans.on(coreGateway.getSysConfig(KEY_POINT_ENABLED))) {
            // Sub-switch off: application point dormant, deterministic chain untouched.
            return FailureScreenshotEvidence.NONE;
        }
        if (!SysConfigBooleans.on(coreGateway.getSysConfig(KEY_VISION_ENABLED))) {
            return FailureScreenshotEvidence.absent(DenialGuidanceFrame.switchClosed(
                    "失败现场截图读图应用点", KEY_VISION_ENABLED, KEY_POINT_ENABLED)
                    + "；本次回答仅基于失败详情文本。");
        }
        String model = llmRouter.visualModelName(projectId);
        if (model == null || model.isBlank()) {
            // B1b: vision-less OCR fallback for the failure scene
            // attachment point); fallback off keeps the legacy refusal.
            if (fallbackReader == null || !SysConfigBooleans.on(
                    coreGateway.getSysConfig(KEY_OCR_FALLBACK_ENABLED))) {
                return FailureScreenshotEvidence.absent("截图读图应用点未执行：" // no-cjk-keep: user-facing refusal path sentence (R63), backend locale migration is a separate registered batch
                        + ProjectLlmRouter.MISSING_VISUAL_ROW_MESSAGE
                        + "；不会改用文本模型假装视觉；本次回答仅基于失败详情文本。"); // no-cjk-keep: user-facing refusal path sentence (R63), backend locale migration is a separate registered batch
            }
            return resolveByVisionLessOcr(projectId, diagnosis);
        }
        TaskScreenshotView shot = lastUsableScreenshot(diagnosis.executionId());
        if (shot == null) {
            return FailureScreenshotEvidence.absent("该执行记录（#" + diagnosis.executionId()
                    + "）没有可用的失败现场截图产物，本次回答仅基于失败详情文本。");
        }
        long runId = VisionRunRecorder.NO_ROW;
        try {
            // Download once through the presigned url, then inline as a base64
            // data url — the provider cannot reach the storage host itself.
            int maxBytes = SysConfigInts.positiveInt(
                    coreGateway.getSysConfig(KEY_MAX_BYTES), DEFAULT_MAX_BYTES);
            byte[] image = bytesFetcher.fetch(shot.url(), maxBytes);
            String detail = diagnosis.errorDetail();
            // Keep the diagnosis text beside the picture: the prompt the model
            // read is part of the face input, so a re-run must not have to
            // re-download or re-derive it.
            VisionPromptFamilyReader.ResolvedFamily head = resolvePromptFamily();
            VisionReadRound.Outcome round = readRound.read(new VisionReadRound.Request(
                    VisionOutputSchema.Feature.FAILURE_SCREENSHOT,
                    VisionFeatureRegistry.TARGET_CHAT_TURN,
                    "execution-" + diagnosis.executionId(), projectId, model, "image/png", image,
                    picture -> promptTemplate.messages(head.head(), detail, picture),
                    FUNCTION_NAME,
                    Map.of("projectId", projectId,
                            "executionId", diagnosis.executionId(),
                            "errorDetail", detail == null ? "" : detail),
                    head.promptVersion()));
            runId = round.runId();
            if (round.failed()) {
                throw new IllegalStateException(VisionRunRecorder.reasonOf(round.failure()),
                        round.failure());
            }
            if (round.empty()) {
                visionRunRecorder.sealFailed(runId, "vision.failure-screenshot.failed",
                        EMPTY_SCENE_REASON, round.latencyMs());
                return FailureScreenshotEvidence.absent("视觉模型对截图未给出可读描述，"
                        + "本次回答仅基于失败详情文本。");
            }
            log.info("Failure screenshot reading done projectId={} executionId={} model={}",
                    projectId, diagnosis.executionId(), model);
            return FailureScreenshotEvidence.attached(bound(round.observation()), shot.objectKey());
        } catch (RuntimeException failure) {
            visionRunRecorder.sealFailed(runId, "vision.failure-screenshot.failed",
                    VisionRunRecorder.reasonOf(failure), null);
            // Enhancement leg only: the text-only answer proceeds with one honest line.
            log.warn("Failure screenshot reading degraded executionId={} err={}",
                    diagnosis.executionId(), failure.getMessage());
            return FailureScreenshotEvidence.absent("失败现场截图读取未完成（"
                    + failure.getMessage() + "），本次回答仅基于失败详情文本。");
        }
    }

    @Override
    public String featureToken() {
        return VisionOutputSchema.Feature.FAILURE_SCREENSHOT.token();
    }

    /**
     * Run this face again from the screenshot and diagnosis text kept with the
     * run, so the re-run asks the same question the first run asked. A missing
     * vision model refuses with the single-source guidance, and every refusal seals its new
     * row so a dead re-run never blocks the next one.
     */
    @Override
    public void rerunFromArchivedMaterial(Map<String, Object> context, byte[] image, String mime) {
        long projectId = VisionContextValues.longOf(context == null ? null : context.get("projectId"));
        String model = VisionReadRound.requireModel(llmRouter, projectId);
        long executionId = VisionContextValues.longOf(context == null ? null : context.get("executionId"));
        String detail = VisionContextValues.textOf(context == null ? null : context.get("errorDetail"));
        String mimeType = mime == null || mime.isBlank() ? "image/png" : mime;
        VisionPromptFamilyReader.ResolvedFamily head = resolvePromptFamily();
        VisionReadRound.Outcome round = readRound.read(new VisionReadRound.Request(
                VisionOutputSchema.Feature.FAILURE_SCREENSHOT, VisionFeatureRegistry.TARGET_CHAT_TURN,
                "execution-" + executionId, projectId, model, mimeType, image,
                picture -> promptTemplate.messages(head.head(), detail, picture),
                FUNCTION_NAME, VisionContextValues.of(context), head.promptVersion()));
        if (round.failed() || round.empty()) {
            readRound.requireUsable(round, "vision.failure-screenshot.failed", EMPTY_SCENE_REASON);
        }
    }

    /**
 * Vision-less scene read : the screenshot
 * bytes are fetched once, transcribed by the shared {@link
 * OcrTextFallbackReader} against the hot-tunable density floor, and only
 * a text-dense verdict rides the scene block — marker pair plus the
 * honest transcription notice. Sparse or engine-failed = one honest
 * degraded line; zero model rounds, zero call_log rows.
 */
    private FailureScreenshotEvidence resolveByVisionLessOcr(long projectId,
                                                             FailureDiagnosis diagnosis) {
        TaskScreenshotView shot = lastUsableScreenshot(diagnosis.executionId());
        if (shot == null) {
            return FailureScreenshotEvidence.absent("该执行记录（#" + diagnosis.executionId()
                    + "）没有可用的失败现场截图产物，本次回答仅基于失败详情文本。");
        }
        try {
            int maxBytes = SysConfigInts.positiveInt(
                    coreGateway.getSysConfig(KEY_MAX_BYTES), DEFAULT_MAX_BYTES);
            int minLines = SysConfigInts.positiveInt(
                    coreGateway.getSysConfig(KEY_OCR_LINE_MIN), DEFAULT_MIN_LINES);
            byte[] image = bytesFetcher.fetch(shot.url(), maxBytes);
            OcrFallbackOutcome outcome = fallbackReader.read(image, minLines);
            if (outcome == null) {
                throw new IllegalStateException("OCR fallback reading returned nothing");
            }
            if (!outcome.textDense()) {
                String why = outcome.failureReason() != null
                        ? outcome.failureReason()
                        : OcrTextFallbackReader.sparseReason(outcome.lineCount());
                return FailureScreenshotEvidence.absent("失败现场截图 OCR 降级读取未完成（" + why
                        + "）；" // no-cjk-keep: user-facing refusal path sentence (R63), backend locale migration is a separate registered batch
                        + ProjectLlmRouter.MISSING_VISUAL_ROW_MESSAGE
                        + "，配置后自动改走图像理解；本次回答仅基于失败详情文本。"); // no-cjk-keep: user-facing refusal path sentence (R63), backend locale migration is a separate registered batch
            }
            String scene = OcrTextFallbackReader.degradedNotice() + "\n"
                    + OcrTextFallbackReader.boundTranscription(outcome.derivedText());
            log.info("Failure screenshot OCR fallback reading done projectId={} executionId={} lines={}",
                    projectId, diagnosis.executionId(), outcome.lineCount());
            return FailureScreenshotEvidence.attached(scene, shot.objectKey());
        } catch (RuntimeException failure) {
            log.warn("Failure screenshot OCR fallback reading error executionId={} err={}",
                    diagnosis.executionId(), failure.getMessage());
            return FailureScreenshotEvidence.absent("失败现场截图 OCR 降级读取未完成（"
                    + failure.getMessage() + "）；" // no-cjk-keep: user-facing refusal path sentence (R63), backend locale migration is a separate registered batch
                    + ProjectLlmRouter.MISSING_VISUAL_ROW_MESSAGE
                    + "，本次回答仅基于失败详情文本。"); // no-cjk-keep: user-facing refusal path sentence (R63), backend locale migration is a separate registered batch
        }
    }

    /**
     * Last screenshot of the task = the failure scene (executor uploads per
     * step, the tail lands where the run died). A door error or an empty list
     * returns null so the caller degrades with the reason. One door read per
     * turn: the row carries both the presigned url and the trace anchor.
     */
    private TaskScreenshotView lastUsableScreenshot(long executionId) {
        List<TaskScreenshotView> shots;
        try {
            shots = coreGateway.taskScreenshots(executionId);
        } catch (RuntimeException doorFailure) {
            log.warn("Failure screenshot list reading failed executionId={} err={}",
                    executionId, doorFailure.getMessage());
            return null;
        }
        for (int i = shots.size() - 1; i >= 0; i--) {
            TaskScreenshotView shot = shots.get(i);
            if (shot.url() != null && !shot.url().isBlank()) {
                return shot;
            }
        }
        return null;
    }

    private static String bound(String raw) {
        return raw.length() <= SCENE_MAX_CHARS ? raw : raw.substring(0, SCENE_MAX_CHARS) + "…";
    }
}
