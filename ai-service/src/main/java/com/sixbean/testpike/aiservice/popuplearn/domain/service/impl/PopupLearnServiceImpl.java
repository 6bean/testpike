package com.sixbean.testpike.aiservice.popuplearn.domain.service.impl;

import com.sixbean.testpike.common.pipeline.DenialGuidanceFrame;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.aichat.domain.component.ChatBehaviorDirectives;
import com.sixbean.testpike.aiservice.doc.domain.component.VisionOutputParser;
import com.sixbean.testpike.aiservice.doc.domain.component.VisionOutputSchema;
import com.sixbean.testpike.aiservice.doc.domain.component.VisionParseResult;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatCompletionRequest;
import com.sixbean.testpike.aiservice.llm.pipeline.BehaviorKernelAssembly;
import com.sixbean.testpike.aiservice.llm.domain.component.AiCallLogWriter;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmChatHandle;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import com.sixbean.testpike.aiservice.popuplearn.api.dto.PopupLearnRequest;
import com.sixbean.testpike.aiservice.popuplearn.domain.component.PopupLearnPromptTemplate;
import com.sixbean.testpike.aiservice.popuplearn.domain.service.PopupLearnService;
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
import java.util.List;
import java.util.Map;
import com.sixbean.testpike.aiservice.llm.domain.component.SysConfigBooleans;


@Service
public class PopupLearnServiceImpl implements PopupLearnService {

    private static final Logger log = LoggerFactory.getLogger(PopupLearnServiceImpl.class);

 
    static final String KEY_VISION_ENABLED = "ai.vision.enabled";
 
    static final String KEY_LEARN_ENABLED = "ai.appauto.popup-rule-learn";
 
    
    private static final String FUNCTION_NAME = "弹窗规则学习";

    /**
 * Governance switch of the behaviour-directive family for this leg (
 * per-domain upgrade): only an explicit 0/false closes the template read;
 * a missing row keeps directives on, same tri-state as the dialog family.
 */
    public static final String KEY_DIRECTIVES_ENABLED = "ai.appauto.popup-learn-directives.enabled";

    /** Template family of this leg (tp_prompt_template name). */
    public static final String TEMPLATE_NAME = "popup-learn-directives";

    /** Template business domain of this family (tp_prompt_template domain). */
    public static final String TEMPLATE_DOMAIN = "popup-rule-learn";

    /**
     * Behaviour-kernel head for one learning call (R40 single source: gate,
     * read and degrade sequence live in BehaviorKernelAssembly). Fresh read per
     * call; a closed gate performs zero template reads; a failing read degrades
     * to the built-in contract and never takes the learning run down.
     */
    String behaviorDirectivesHead() {
        String localeTag = org.springframework.context.i18n.LocaleContextHolder
                .getLocale().toLanguageTag();
        return BehaviorKernelAssembly.assembleHeadFromGateway(coreGateway,
                KEY_DIRECTIVES_ENABLED, TEMPLATE_NAME, TEMPLATE_DOMAIN,
                PopupLearnPromptTemplate.systemContractFor(localeTag),
                "behavior-directive template read path unavailable; this popup "
                        + "learning round falls back to the built-in contract",
                localeTag);
    }

    /**
     * Head for one learning round: the face's published vision family while the
     * face's template route is open and the thread is on the Chinese track, else
     * the legacy directive route, else the built-in contract. The family store
     * carries no language dimension and its seed row repeats the Chinese
     * contract, so an English thread keeps its own English contract instead of
     * receiving a Chinese head. The resolved tier names the version the ledger
     * pins, so a stored run says which family version it really sent.
     */
    VisionPromptFamilyReader.ResolvedFamily resolvePromptFamily() {
        String localeTag = org.springframework.context.i18n.LocaleContextHolder
                .getLocale().toLanguageTag();
        String gate = coreGateway.getSysConfig(KEY_DIRECTIVES_ENABLED);
        boolean englishTrack = "en-US".equals(
                com.sixbean.testpike.common.config.XLocaleResolver.normalizeTag(localeTag));
        if (englishTrack || promptFamilyReader == null) {
            return VisionPromptFamilyReader.withoutReader(gate, this::behaviorDirectivesHead);
        }
        return promptFamilyReader.resolveGated(VisionOutputSchema.Feature.POPUP_LEARN,
                PopupLearnPromptTemplate.systemContractFor(localeTag), gate,
                this::behaviorDirectivesHead);
    }

    private final CoreGateway coreGateway;
    private final LlmFallbackChain llmFallbackChain;
    private final AiCallLogWriter aiCallLogWriter;
    private final ObjectMapper objectMapper;
    private final PopupLearnPromptTemplate promptTemplate;
    private final VisionRunRecorder visionRunRecorder;
    private final VisionMaterialArchive visionMaterialArchive;
    private final VisionPromptFamilyReader promptFamilyReader;
    private final ProjectLlmRouter projectLlmRouter;

    /** Seam without the material archive or the family reader (pure-chain tests). */
    public PopupLearnServiceImpl(CoreGateway coreGateway, LlmFallbackChain llmFallbackChain,
                                 AiCallLogWriter aiCallLogWriter, ObjectMapper objectMapper,
                                 PopupLearnPromptTemplate promptTemplate,
                                 VisionRunRecorder visionRunRecorder,
                                 ProjectLlmRouter projectLlmRouter) {
        this(coreGateway, llmFallbackChain, aiCallLogWriter, objectMapper, promptTemplate,
                visionRunRecorder, projectLlmRouter, null, null);
    }

    @Autowired
    public PopupLearnServiceImpl(CoreGateway coreGateway, LlmFallbackChain llmFallbackChain,
                                 AiCallLogWriter aiCallLogWriter, ObjectMapper objectMapper,
                                 PopupLearnPromptTemplate promptTemplate,
                                 VisionRunRecorder visionRunRecorder,
                                 ProjectLlmRouter projectLlmRouter,
                                 VisionMaterialArchive visionMaterialArchive,
                                 VisionPromptFamilyReader promptFamilyReader) {
        this.coreGateway = coreGateway;
        this.llmFallbackChain = llmFallbackChain;
        this.aiCallLogWriter = aiCallLogWriter;
        this.objectMapper = objectMapper;
        this.promptTemplate = promptTemplate;
        this.visionRunRecorder = visionRunRecorder;
        this.projectLlmRouter = projectLlmRouter;
        this.visionMaterialArchive = visionMaterialArchive;
        this.promptFamilyReader = promptFamilyReader;
    }

    @Override
    public Map<String, Object> learn(PopupLearnRequest request) {
        assertSwitchesOn();
        if (request.taskId() == null || request.projectId() == null) {
            throw new ServiceException("弹窗学习请求缺少任务号或项目号，无法留痕与成本归属",
                    BizErrorCode.VALIDATION_ERROR);
        }
        List<String> images = request.images() == null ? List.of()
                : request.images().stream().filter(s -> s != null && !s.isBlank()).toList();
        if (images.isEmpty()) {
            throw new ServiceException("弹窗学习缺少监看帧素材，无图不烧模型，本次自学零落草稿",
                    BizErrorCode.VALIDATION_ERROR);
        }
        String model = projectLlmRouter.visualModelName(request.projectId());
        if (model == null || model.isBlank()) {
            throw new ServiceException(ProjectLlmRouter.MISSING_VISUAL_ROW_MESSAGE
                    + "；弹窗规则自学不可用，本次自学零落草稿", // no-cjk-keep: user-facing refusal tail (R63)
                    BizErrorCode.SERVICE_UNAVAILABLE);
        }

        List<String> dataUrls = images.stream()
                .map(b64 -> "data:image/png;base64," + b64)
                .toList();
        VisionPromptFamilyReader.ResolvedFamily head = resolvePromptFamily();
        long runId = visionRunRecorder.begin(
                VisionOutputSchema.Feature.POPUP_LEARN.token(),
                VisionFeatureRegistry.TARGET_POPUP_RULE,
                "task-" + request.taskId(),
                VisionRunRecorder.digestBase64(String.join("\n", images)), model,
                head.promptVersion());
        if (visionMaterialArchive != null) {
            Map<String, Object> rerunContext = new java.util.LinkedHashMap<>();
            rerunContext.put("taskId", request.taskId());
            rerunContext.put("projectId", request.projectId());
            for (String frame : images) {
                visionMaterialArchive.archiveInlineBase64ForRun(runId,
                        VisionOutputSchema.Feature.POPUP_LEARN.token(),
                        VisionFeatureRegistry.TARGET_POPUP_RULE, "task-" + request.taskId(),
                        "image/png", frame, rerunContext);
            }
        }
        LlmChatHandle handle;
        try {
            handle = llmFallbackChain.chatHandle(
                    ChatCompletionRequest.of(model, promptTemplate.messages(images.size(), dataUrls,
                            head.head())),
                    request.projectId(), null);
        } catch (RuntimeException providerFailure) {
            visionRunRecorder.sealFailed(runId, "vision.popup-learn.failed",
                    VisionRunRecorder.reasonOf(providerFailure), null);
            throw providerFailure;
        }
        writeCallLog(request, handle);

        Map<String, Object> exchange;
        try {
            exchange = parseStrict(request.taskId(), handle.result().content());
        } catch (RuntimeException contractFailure) {
            visionRunRecorder.sealFailed(runId, "vision.popup-learn.failed",
                    VisionRunRecorder.reasonOf(contractFailure), VisionRunRecorder.latencyOf(handle));
            throw contractFailure;
        }
        visionRunRecorder.sealSucceeded(runId, handle.result().content(),
                handle.result().promptTokens(), handle.result().completionTokens(),
                VisionRunRecorder.latencyOf(handle));
        log.info("popup learning answered taskId={} frames={} title={} model={}",
                request.taskId(), images.size(), exchange.get("title"),
                handle.result().model());
        return exchange;
    }

    
    private void assertSwitchesOn() {
        if (!SysConfigBooleans.on(coreGateway.getSysConfig(KEY_VISION_ENABLED))
                || !SysConfigBooleans.on(coreGateway.getSysConfig(KEY_LEARN_ENABLED))) {
            throw new ServiceException(DenialGuidanceFrame.switchClosed("弹窗规则自学", KEY_VISION_ENABLED, KEY_LEARN_ENABLED), BizErrorCode.FORBIDDEN);
        }
    }

    
    private Map<String, Object> parseStrict(Long taskId, String content) {
        VisionParseResult parsed = VisionOutputParser.parse(content,
                VisionOutputSchema.Feature.POPUP_LEARN);
        if (!parsed.structured()) {
            throw new ServiceException("弹窗识别模型返回的不是契约内的规则 JSON（任务#" // no-cjk-keep: user-facing refusal, keyed with the surface i18n batch
                    + taskId + "，问题：" + String.join("；", parsed.defects()) // no-cjk-keep: user-facing refusal, keyed with the surface i18n batch
                    + "），本次自学零落草稿，可稍后重试", BizErrorCode.AI_FORMAT_ERROR); // no-cjk-keep: user-facing refusal, keyed with the surface i18n batch
        }
        return objectMapper.convertValue(parsed.json(), new TypeReference<LinkedHashMap<String, Object>>() {
        });
    }

    private void writeCallLog(PopupLearnRequest request, LlmChatHandle handle) {
        aiCallLogWriter.insert(request.projectId(), handle.result().provider(),
                handle.result().model(), FUNCTION_NAME,
                handle.result().promptTokens(), handle.result().completionTokens(),
                handle.result().latencyMs());
    }
}
