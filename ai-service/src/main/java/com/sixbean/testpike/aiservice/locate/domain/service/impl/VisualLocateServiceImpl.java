package com.sixbean.testpike.aiservice.locate.domain.service.impl;

import com.sixbean.testpike.common.pipeline.DenialGuidanceFrame;

import com.fasterxml.jackson.databind.JsonNode;
import com.sixbean.testpike.aiservice.aichat.domain.component.ChatBehaviorDirectives;
import com.sixbean.testpike.aiservice.doc.domain.component.VisionOutputParser;
import com.sixbean.testpike.aiservice.doc.domain.component.VisionOutputSchema;
import com.sixbean.testpike.aiservice.doc.domain.component.VisionParseResult;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatCompletionRequest;
import com.sixbean.testpike.aiservice.llm.domain.component.AiCallLogWriter;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmChatHandle;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.pipeline.BehaviorKernelAssembly;
import com.sixbean.testpike.aiservice.locate.api.dto.VisualLocateRequest;
import com.sixbean.testpike.aiservice.locate.domain.component.VisualLocatePromptTemplate;
import com.sixbean.testpike.aiservice.locate.domain.service.VisualLocateService;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionFeatureRegistry;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionMaterialArchive;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionPromptFamilyReader;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionRunRecorder;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;
import com.sixbean.testpike.aiservice.llm.domain.component.SysConfigBooleans;


@Service
public class VisualLocateServiceImpl implements VisualLocateService {

    private static final Logger log = LoggerFactory.getLogger(VisualLocateServiceImpl.class);

 
    static final String KEY_VISION_ENABLED = "ai.vision.enabled";
 
    static final String KEY_LOCATE_ENABLED = "ai.vision.appauto-locate";
 
    static final String KEY_MODEL = "ai.vision.model";
    
    private static final String FUNCTION_NAME = "视觉定位兜底";

    /**
     * Factory-on governance key for the operator-tuned behaviour-directive
     * template read (same tri-state semantics as the dialog family: only an
     * explicit 0/false closes it; a missing row keeps directives on).
     */
    public static final String KEY_DIRECTIVES_ENABLED = "ai.vision.locate-directives.enabled";

    /** Template family of this domain (tp_prompt_template name). */
    public static final String TEMPLATE_NAME = "locate-directives";

    /** Template business domain of this family (tp_prompt_template domain). */
    public static final String TEMPLATE_DOMAIN = "visual-locate";

    private final CoreGateway coreGateway;
    private final LlmFallbackChain llmFallbackChain;
    private final AiCallLogWriter aiCallLogWriter;
    private final VisualLocatePromptTemplate promptTemplate;
    private final VisionRunRecorder visionRunRecorder;
    private final VisionMaterialArchive visionMaterialArchive;
    private final VisionPromptFamilyReader promptFamilyReader;

    /** Seam without the material archive (pure-chain tests). */
    public VisualLocateServiceImpl(CoreGateway coreGateway, LlmFallbackChain llmFallbackChain,
                                   AiCallLogWriter aiCallLogWriter,
                                   VisualLocatePromptTemplate promptTemplate,
                                   VisionRunRecorder visionRunRecorder) {
        this(coreGateway, llmFallbackChain, aiCallLogWriter, promptTemplate, visionRunRecorder,
                null, null);
    }

    /** Seam with the material archive but without the prompt-family reader. */
    public VisualLocateServiceImpl(CoreGateway coreGateway, LlmFallbackChain llmFallbackChain,
                                   AiCallLogWriter aiCallLogWriter,
                                   VisualLocatePromptTemplate promptTemplate,
                                   VisionRunRecorder visionRunRecorder,
                                   VisionMaterialArchive visionMaterialArchive) {
        this(coreGateway, llmFallbackChain, aiCallLogWriter, promptTemplate, visionRunRecorder,
                visionMaterialArchive, null);
    }

    @Autowired
    public VisualLocateServiceImpl(CoreGateway coreGateway, LlmFallbackChain llmFallbackChain,
                                   AiCallLogWriter aiCallLogWriter,
                                   VisualLocatePromptTemplate promptTemplate,
                                   VisionRunRecorder visionRunRecorder,
                                   VisionMaterialArchive visionMaterialArchive,
                                   VisionPromptFamilyReader promptFamilyReader) {
        this.coreGateway = coreGateway;
        this.llmFallbackChain = llmFallbackChain;
        this.aiCallLogWriter = aiCallLogWriter;
        this.promptTemplate = promptTemplate;
        this.visionRunRecorder = visionRunRecorder;
        this.visionMaterialArchive = visionMaterialArchive;
        this.promptFamilyReader = promptFamilyReader;
    }

    @Override
    public Map<String, Object> locate(VisualLocateRequest request) {
        assertSwitchesOn();
        if (request.taskId() == null || request.projectId() == null) {
            throw new ServiceException("视觉定位请求缺少任务号或项目号，无法定位留痕与成本归属",
                    BizErrorCode.VALIDATION_ERROR);
        }
        if (request.screenshotB64() == null || request.screenshotB64().isBlank()) {
            throw new ServiceException("视觉定位缺少失败现场截图，无素材不烧模型，保持原样报错",
                    BizErrorCode.VALIDATION_ERROR);
        }
        String model = coreGateway.getSysConfig(KEY_MODEL);
        if (model == null || model.isBlank()) {
            throw new ServiceException("视觉模型未配置（系统设置-" + KEY_MODEL
                    + "），视觉定位兜底不可用；不会改用文本模型假装视觉，保持原样报错",
                    BizErrorCode.SERVICE_UNAVAILABLE);
        }

        String dataUrl = "data:" + (request.screenshotMime() == null
                || request.screenshotMime().isBlank() ? "image/png" : request.screenshotMime())
                + ";base64," + request.screenshotB64();
        VisionPromptFamilyReader.ResolvedFamily promptFamily = resolvePromptFamily();
        long runId = visionRunRecorder.begin(
                VisionOutputSchema.Feature.VISUAL_LOCATE.token(),
                VisionFeatureRegistry.TARGET_EXECUTION_FAILURE,
                "task-" + request.taskId(),
                VisionRunRecorder.digestBase64(request.screenshotB64()), model,
                promptFamily.promptVersion());
        if (visionMaterialArchive != null) {
            Map<String, Object> rerunContext = new java.util.LinkedHashMap<>();
            rerunContext.put("taskId", request.taskId());
            rerunContext.put("projectId", request.projectId());
            rerunContext.put("a11yCandidates", request.a11yCandidates());
            rerunContext.put("step", request.step());
            rerunContext.put("action", request.action());
            rerunContext.put("verb", request.verb());
            visionMaterialArchive.archiveInlineBase64ForRun(runId,
                    VisionOutputSchema.Feature.VISUAL_LOCATE.token(),
                    VisionFeatureRegistry.TARGET_EXECUTION_FAILURE, "task-" + request.taskId(),
                    request.screenshotMime() == null || request.screenshotMime().isBlank()
                            ? "image/png" : request.screenshotMime(),
                    request.screenshotB64(), rerunContext);
        }
        LlmChatHandle handle;
        try {
            handle = llmFallbackChain.chatHandle(
                    ChatCompletionRequest.of(model, promptTemplate.messages(request, dataUrl,
                            promptFamily.head())),
                    request.projectId(), null);
        } catch (RuntimeException providerFailure) {
            visionRunRecorder.sealFailed(runId, "vision.locate.failed",
                    VisionRunRecorder.reasonOf(providerFailure), null);
            throw providerFailure;
        }
        writeCallLog(request, handle);

        VisionParseResult parsed = VisionOutputParser.parse(handle.result().content(),
                VisionOutputSchema.Feature.VISUAL_LOCATE);
        if (!parsed.structured()) {
            visionRunRecorder.sealFailed(runId, "vision.locate.failed",
                    String.join("; ", parsed.defects()), VisionRunRecorder.latencyOf(handle));
            throw new ServiceException("视觉模型未给出有效坐标（任务#" + request.taskId() // no-cjk-keep: user-facing refusal, keyed with the surface i18n batch
                    + "，问题：" + String.join("；", parsed.defects()) // no-cjk-keep: user-facing refusal, keyed with the surface i18n batch
                    + "），不采用猜测点位，保持原样报错", BizErrorCode.AI_FORMAT_ERROR); // no-cjk-keep: user-facing refusal, keyed with the surface i18n batch
        }
        JsonNode answer = parsed.json();
        double confidence = answer.path("confidence").asDouble(0.0);
        Map<String, Object> point = new LinkedHashMap<>();
        point.put("x", answer.path("x").numberValue());
        point.put("y", answer.path("y").numberValue());
        point.put("label", answer.path("label").asText(""));
        point.put("confidence", confidence);
        visionRunRecorder.sealSucceeded(runId, answer.toString(),
                handle.result().promptTokens(), handle.result().completionTokens(),
                VisionRunRecorder.latencyOf(handle));
        log.info("视觉定位应答 taskId={} x={} y={} confidence={} model={}",
                request.taskId(), point.get("x"), point.get("y"), confidence,
                handle.result().model());
        return point;
    }

    private static Long taskId(VisualLocateRequest request) {
        return request.taskId();
    }

    
    private void assertSwitchesOn() {
        if (!SysConfigBooleans.on(coreGateway.getSysConfig(KEY_VISION_ENABLED))
                || !SysConfigBooleans.on(coreGateway.getSysConfig(KEY_LOCATE_ENABLED))) {
            throw new ServiceException(DenialGuidanceFrame.switchClosed("视觉定位兜底", KEY_VISION_ENABLED, KEY_LOCATE_ENABLED), BizErrorCode.FORBIDDEN);
        }
    }

    private void writeCallLog(VisualLocateRequest request, LlmChatHandle handle) {
        aiCallLogWriter.insert(request.projectId(), handle.result().provider(),
                handle.result().model(), FUNCTION_NAME,
                handle.result().promptTokens(), handle.result().completionTokens(),
                handle.result().latencyMs());
    }

    /**
     * Head for this run: the published vision family when one exists, else the
     * legacy directive route, else the built-in contract. The resolved tier
     * carries the version the ledger pins, so a stored run names the family
     * version only when one was really used.
     */
    private VisionPromptFamilyReader.ResolvedFamily resolvePromptFamily() {
        boolean templateRouteOpen = BehaviorKernelAssembly.directivesEnabled(
                coreGateway.getSysConfig(KEY_DIRECTIVES_ENABLED));
        if (promptFamilyReader == null) {
            return new VisionPromptFamilyReader.ResolvedFamily(behaviorDirectivesHead(), null,
                    templateRouteOpen ? VisionPromptFamilyReader.SOURCE_LEGACY
                            : VisionPromptFamilyReader.SOURCE_BUILTIN);
        }
        return promptFamilyReader.resolve(VisionOutputSchema.Feature.VISUAL_LOCATE,
                VisualLocatePromptTemplate.SYSTEM,
                templateRouteOpen ? this::behaviorDirectivesHead : null, templateRouteOpen);
    }

    /**
     * Behaviour-kernel head for one locate answer (single-sourced gate, read
     * and degrade sequence in the assembly piece). A failing read degrades to
     * the built-in contract and never takes the locate answer chain down (the
     * coordinate contract itself stays enforced by the shared vision parser).
     */
    private String behaviorDirectivesHead() {
        return BehaviorKernelAssembly.assembleHead(
                coreGateway.getSysConfig(KEY_DIRECTIVES_ENABLED),
                () -> coreGateway.promptTemplateLatestByStatus(TEMPLATE_NAME,
                        TEMPLATE_DOMAIN, ChatBehaviorDirectives.PUBLISHED_STATUS),
                VisualLocatePromptTemplate.SYSTEM,
                "A2 行为指令模板读路径不可用，本轮定位回退内置契约");
    }
}
