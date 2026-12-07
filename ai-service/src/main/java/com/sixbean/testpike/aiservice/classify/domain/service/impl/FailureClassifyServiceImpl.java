package com.sixbean.testpike.aiservice.classify.domain.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.aichat.domain.component.ChatBehaviorDirectives;
import com.sixbean.testpike.aiservice.classify.domain.component.FailureClassifyPromptTemplate;
import com.sixbean.testpike.aiservice.classify.domain.service.FailureClassifyService;
import com.sixbean.testpike.aiservice.doc.domain.component.VisionOutputSchema;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatCompletionRequest;
import com.sixbean.testpike.aiservice.llm.api.dto.LlmAuditRequest;
import com.sixbean.testpike.aiservice.llm.domain.LlmChatResult;
import com.sixbean.testpike.aiservice.llm.domain.component.AiCallLogWriter;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmChatHandle;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import com.sixbean.testpike.aiservice.llm.pipeline.BehaviorKernelAssembly;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionFeatureRegistry;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionPromptFamilyReader;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionRunRecorder;
import com.sixbean.testpike.common.mq.ExecFailedEventMessage;
import com.sixbean.testpike.common.util.JsonOutputExtractor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.DigestUtils;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import com.sixbean.testpike.aiservice.llm.domain.component.SysConfigBooleans;


@Service
public class FailureClassifyServiceImpl implements FailureClassifyService {

    private static final Logger log = LoggerFactory.getLogger(FailureClassifyServiceImpl.class);

    
    static final String KEY_ENABLED = "ai.classify.enabled";
    
    
    private static final int CLASS_MIN = 1;
    private static final int CLASS_MAX = 3;
    
    private static final String FUNCTION_NAME = "失败归因";

    /**
     * Factory-on governance key for the operator-tuned behaviour-directive
     * template read (same tri-state semantics as the dialog family: only an
     * explicit 0/false closes it; a missing row keeps directives on).
     */
    public static final String KEY_DIRECTIVES_ENABLED = "ai.classify.directives.enabled";

    /** Template family of this domain (tp_prompt_template name). */
    public static final String TEMPLATE_NAME = "classify-directives";

    /** Template business domain of this family (tp_prompt_template domain). */
    public static final String TEMPLATE_DOMAIN = "failure-classify";

    /** Reason key carried by a failed attribution run on the vision ledger. */
    public static final String REASON_VISION_FAILED = "vision.failure-attribution.failed";

    private final CoreGateway coreGateway;
    private final LlmFallbackChain llmFallbackChain;
    private final ProjectLlmRouter projectLlmRouter;
    private final AiCallLogWriter aiCallLogWriter;
    private final ObjectMapper objectMapper;
    private final FailureClassifyPromptTemplate promptTemplate;
    private final VisionRunRecorder visionRunRecorder;

    /** Published family reader; {@code null} in tests keeps the legacy directive route. */
    private final VisionPromptFamilyReader promptFamilyReader;

    public FailureClassifyServiceImpl(CoreGateway coreGateway, LlmFallbackChain llmFallbackChain,
                                      ProjectLlmRouter projectLlmRouter,
                                      AiCallLogWriter aiCallLogWriter,
                                      ObjectMapper objectMapper,
                                      FailureClassifyPromptTemplate promptTemplate,
                                      VisionRunRecorder visionRunRecorder) {
        this(coreGateway, llmFallbackChain, projectLlmRouter, aiCallLogWriter, objectMapper,
                promptTemplate, visionRunRecorder, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public FailureClassifyServiceImpl(CoreGateway coreGateway, LlmFallbackChain llmFallbackChain,
                                      ProjectLlmRouter projectLlmRouter,
                                      AiCallLogWriter aiCallLogWriter,
                                      ObjectMapper objectMapper,
                                      FailureClassifyPromptTemplate promptTemplate,
                                      VisionRunRecorder visionRunRecorder,
                                      VisionPromptFamilyReader promptFamilyReader) {
        this.coreGateway = coreGateway;
        this.llmFallbackChain = llmFallbackChain;
        this.projectLlmRouter = projectLlmRouter;
        this.aiCallLogWriter = aiCallLogWriter;
        this.objectMapper = objectMapper;
        this.promptTemplate = promptTemplate;
        this.visionRunRecorder = visionRunRecorder;
        this.promptFamilyReader = promptFamilyReader;
    }

    /**
     * Head for one attribution run: the face's published vision family when the
     * face's template route is open, else the legacy directive route, else the
     * built-in contract. The resolved tier names the family version the ledger
     * pins; a head that came from no published family names no version.
     */
    VisionPromptFamilyReader.ResolvedFamily resolvePromptFamily() {
        String gate = coreGateway.getSysConfig(KEY_DIRECTIVES_ENABLED);
        return promptFamilyReader == null
                ? VisionPromptFamilyReader.withoutReader(gate, this::behaviorDirectivesHead)
                : promptFamilyReader.resolveGated(VisionOutputSchema.Feature.FAILURE_ATTRIBUTION,
                        FailureClassifyPromptTemplate.SYSTEM, gate, this::behaviorDirectivesHead);
    }

    @Override
    public void classify(ExecFailedEventMessage message) {
        Long projectId = message.projectId();
        if (!SysConfigBooleans.on(coreGateway.getSysConfig(KEY_ENABLED))) {
            Map<String, Object> before = new LinkedHashMap<>();
            before.put("execTaskId", message.execTaskId());
            before.put("caseId", message.caseId());
            coreGateway.writeAudit(new LlmAuditRequest(message.operatorId(), projectId,
                    "mq_consume", "exec-classify:task:" + message.execTaskId(),
                    "CLASSIFY_GATE_SKIP", before, Map.of("action", "skip_classify_disabled")));
            return;
        }
        if (message.execErrorDetail() == null || message.execErrorDetail().isBlank()) {
            log.info("C3 attribution skipped taskId={}: the failure detail text is empty, nothing to judge", message.execTaskId());
            return;
        }

        Integer reused = findReusableClass(message);
        if (reused != null) {
            coreGateway.aiClassify(message.execTaskId(), reused,
                    "同类错误复用近 24 小时归类结果");
            log.info("C3 attribution reused taskId={} class={} (zero LLM calls)", message.execTaskId(), reused);
            return;
        }

        String model = projectLlmRouter.visualModelName(projectId);
        if (model == null || model.isBlank()) {
            var generated = projectLlmRouter.route(projectId);
            model = generated == null ? null : generated.modelName();
        }
        String visionImageUrl = resolveVisionImageUrl(message);
        VisionPromptFamilyReader.ResolvedFamily head = resolvePromptFamily();
        long visionRunId = bookVisionRun(message, model, visionImageUrl, head.promptVersion());
        LlmChatHandle handle;
        try {
            handle = llmFallbackChain.chatHandle(
                    ChatCompletionRequest.of(model, promptTemplate.messages(
                            message.execErrorType(), message.execErrorDetail(), visionImageUrl,
                            head.head())),
                    projectId, null);
        } catch (RuntimeException providerFailure) {
            visionRunRecorder.sealFailed(visionRunId, REASON_VISION_FAILED,
                    VisionRunRecorder.reasonOf(providerFailure), null);
            throw providerFailure;
        }
        LlmChatResult result = handle.result();

        JsonNode parsed = parseContract(result.content());
        int classification = parsed == null ? 0 : parsed.path("classification").asInt(0);
        if (classification < CLASS_MIN || classification > CLASS_MAX) {
            log.warn("C3 attribution output outside the value domain taskId={} nothing written back content={}",
                    message.execTaskId(), abbreviate(result.content()));
            visionRunRecorder.sealFailed(visionRunId, REASON_VISION_FAILED,
                    abbreviate(result.content()), VisionRunRecorder.latencyOf(handle));
            writeCallLog(projectId, message, result);
            return;
        }
        visionRunRecorder.sealSucceeded(visionRunId, parsed.toString(),
                result.promptTokens(), result.completionTokens(), VisionRunRecorder.latencyOf(handle));
        String note = parsed.path("note").asText("");
        coreGateway.aiClassify(message.execTaskId(), classification, note);
        writeCallLog(projectId, message, result);
        log.info("C3 attribution finished taskId={} class={} model={}",
                message.execTaskId(), classification, result.model());
    }

    /**
     * Books the vision ledger row for one attribution run. Only a run that
     * actually carried the failure screenshot is a vision face run, so a
     * text-only classification leaves the ledger untouched. The digest names
     * exactly what the model saw: the error type, the failure text and the
     * issued picture url (this chain forwards a url, not picture bytes).
     */
    private long bookVisionRun(ExecFailedEventMessage message, String model, String visionImageUrl,
                               String promptVersion) {
        if (visionImageUrl == null) {
            return VisionRunRecorder.NO_ROW;
        }
        String material = java.util.Objects.toString(message.execErrorType(), "") + "\n"
                + java.util.Objects.toString(message.execErrorDetail(), "") + "\n" + visionImageUrl;
        return visionRunRecorder.begin(
                VisionOutputSchema.Feature.FAILURE_ATTRIBUTION.token(),
                VisionFeatureRegistry.TARGET_EXECUTION_FAILURE,
                "task-" + message.execTaskId(),
                VisionRunRecorder.digest(material.getBytes(StandardCharsets.UTF_8)), model,
                promptVersion);
    }

    
    private String resolveVisionImageUrl(ExecFailedEventMessage message) {
        try {
            if (message.execScreenshotKey() == null || message.execScreenshotKey().isBlank()) {
                return null;
            }
            CoreGateway.ProjectBrief brief = coreGateway.getProject(message.projectId());
            if (brief == null || !Integer.valueOf(1).equals(brief.classifyVision())) {
                return null;
            }
            return coreGateway.screenshotUrl(message.execTaskId(), message.execScreenshotKey());
        } catch (Exception e) {
            log.warn("C3 vision enhancement degraded taskId={}: screenshot grant failed, falling back to text-only attribution err={}",
                    message.execTaskId(), e.getMessage());
            return null;
        }
    }

    
    private Integer findReusableClass(ExecFailedEventMessage message) {
        if (message.caseId() == null) {
            return null;
        }
        String digest = md5(message.execErrorDetail());
        List<Map<String, Object>> recent;
        try {
            recent = coreGateway.listRecentClassify(message.caseId());
        } catch (Exception e) {
            log.warn("C3 recent-classification read path failed taskId={} err={} (degrading to a fresh classification)",
                    message.execTaskId(), e.getMessage());
            return null;
        }
        for (Map<String, Object> row : recent) {
            Object detail = row.get("error_detail");
            if (detail != null && digest.equals(md5(String.valueOf(detail)))) {
                Object old = row.get("ai_failure_class");
                if (old instanceof Number n && n.intValue() >= CLASS_MIN && n.intValue() <= CLASS_MAX) {
                    return n.intValue();
                }
            }
        }
        return null;
    }

    
    private JsonNode parseContract(String content) {
        try {
            return objectMapper.readTree(JsonOutputExtractor.extractJson(content));
        } catch (Exception e) {
            return null;
        }
    }

    
    private void writeCallLog(Long projectId, ExecFailedEventMessage message, LlmChatResult result) {
        aiCallLogWriter.insert(projectId, result.provider(), result.model(), FUNCTION_NAME,
                result.promptTokens(), result.completionTokens(), result.latencyMs());
    }

    private static String md5(String text) {
        return DigestUtils.md5DigestAsHex(text.getBytes(StandardCharsets.UTF_8));
    }

    private static String abbreviate(String text) {
        if (text == null) {
            return "";
        }
        return text.length() <= 200 ? text : text.substring(0, 200) + "…";
    }

    /**
 * Behaviour-kernel head for one classification run , R40:
 * gate/read/degrade sequence single-sourced in the assembly piece). Fresh
 * reads per run (uncached, so a template edit lands on the very next
 * classification); a failing read degrades to the built-in contract and
 * never takes the classification chain down.
 */
    private String behaviorDirectivesHead() {
        return BehaviorKernelAssembly.assembleHead(
                coreGateway.getSysConfig(KEY_DIRECTIVES_ENABLED),
                () -> coreGateway.promptTemplateLatestByStatus(TEMPLATE_NAME,
                        TEMPLATE_DOMAIN, ChatBehaviorDirectives.PUBLISHED_STATUS),
                FailureClassifyPromptTemplate.SYSTEM,
                "C3 行为指令模板读路径不可用，本轮归因回退内置契约");
    }
}
