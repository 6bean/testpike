package com.sixbean.testpike.aiservice.llm.domain.component;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.api.dto.LlmConfigBrief;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;


@Component
public class ProjectLlmRouter {

    private static final Logger log = LoggerFactory.getLogger(ProjectLlmRouter.class);

 
    private static final String KEY_PROVIDER = "llm.provider";
    private static final String KEY_BASE_URL = "llm.base-url";
    private static final String KEY_MODEL = "llm.model";
    private static final String KEY_API_KEY = "llm.api-key";

    private final CoreGateway coreGateway;
    private final LlmProperties properties;

    public ProjectLlmRouter(CoreGateway coreGateway, LlmProperties properties) {
        this.coreGateway = coreGateway;
        this.properties = properties;
    }

    
    public LlmEndpointConfig route(long projectId) {
        try {
            LlmConfigBrief brief = coreGateway.getProjectLlmConfig(projectId);
            if (brief != null) {
                String source = "project".equals(brief.source())
                        ? LlmEndpointConfig.SOURCE_PROJECT : LlmEndpointConfig.SOURCE_DEFAULT;
                log.info("LLM route projectId={} source={} model={} baseUrl={}",
                        projectId, source, brief.modelName(), brief.baseUrl());
                return toEndpoint(brief, source);
            }
            LlmEndpointConfig fromConfigDb = routeFromConfigDb();
            if (fromConfigDb != null) {
                return fromConfigDb;
            }
            log.info("LLM route projectId={} has no catalog and no K8 config, falling back to config file source={}; "
                            + "to stop the fallback: maintain the model catalog on the LLM configuration page, "
                            + "or set the default endpoint on the system configuration page (keys llm.provider/llm.base-url/llm.model)",
                    projectId, LlmEndpointConfig.SOURCE_CONFIG);
        } catch (Exception e) {
            log.warn("LLM route core query failed projectId={} err={}, falling back to config file", projectId, e.getMessage());
        }
        return new LlmEndpointConfig(properties.getProvider(), properties.getModel(),
                properties.getApiKey(), properties.getBaseUrl(), LlmEndpointConfig.SOURCE_CONFIG);
    }

    
    private LlmEndpointConfig routeFromConfigDb() {
        String provider = coreGateway.getSysConfig(KEY_PROVIDER);
        String baseUrl = coreGateway.getSysConfig(KEY_BASE_URL);
        String model = coreGateway.getSysConfig(KEY_MODEL);
        if (isBlank(provider) && isBlank(baseUrl) && isBlank(model)) {
            return null;
        }
        String apiKey = coreGateway.getSysConfig(KEY_API_KEY);
        if (isBlank(apiKey)) {
            apiKey = properties.getApiKey();
        }
        log.info("LLM route K8 system config table default endpoint source={} model={} baseUrl={}",
                LlmEndpointConfig.SOURCE_CONFIG_DB, model, baseUrl);
        return new LlmEndpointConfig(provider, model, apiKey, baseUrl, LlmEndpointConfig.SOURCE_CONFIG_DB);
    }

    
    public List<LlmEndpointConfig> routeChain(long projectId) {
        List<LlmEndpointConfig> chain = new ArrayList<>();
        LlmEndpointConfig primary = route(projectId);
        if (!isBlank(primary.baseUrl())) {
            chain.add(primary);
        }
        for (var brief : coreGateway.listEnabledLlmConfigs()) {
            if (isBlank(brief.baseUrl())) {
                continue;
            }
            boolean duplicate = chain.stream().anyMatch(e -> e.baseUrl().equals(brief.baseUrl()));
            if (!duplicate) {
                String source = "project".equals(brief.source())
                        ? LlmEndpointConfig.SOURCE_PROJECT : LlmEndpointConfig.SOURCE_CHAIN;
                chain.add(toEndpoint(brief, source));
            }
        }
        return chain;
    }

    /**
     * Visual catalogue single source: the first enabled type-3 row with a
     * usable model name (the core list is default-first). Null means no
     * visual row exists — every vision face must then refuse by naming the
     * model catalogue page and the create action instead of borrowing a text
     * model to pretend it can see.
     */
    public LlmEndpointConfig visualRoute(long projectId) {
        try {
            for (LlmConfigBrief brief : coreGateway.listEnabledVisualConfigs()) {
                if (brief == null || isBlank(brief.modelName())) {
                    continue;
                }
                String source = "project".equals(brief.source())
                        ? LlmEndpointConfig.SOURCE_PROJECT : LlmEndpointConfig.SOURCE_DEFAULT;
                log.info("Visual route projectId={} source={} model={} catalogueId={}",
                        projectId, source, brief.modelName(), brief.id());
                return toEndpoint(brief, source);
            }
            log.info("Visual route projectId={} found no enabled visual catalogue row; "
                            + "vision faces refuse until one is created on the model catalogue page",
                    projectId);
            return null;
        } catch (Exception e) {
            log.warn("Visual route core query failed projectId={} err={}", projectId, e.getMessage());
            return null;
        }
    }

    /**
     * Single-source refusal guidance every vision face appends when the
     * catalogue has no enabled visual row: it names the settings page path
     * exactly as the menu shows it and the create action the operator must
     * take (reason + fix path, no dead ends).
     */
    public String missingVisualRowGuidance() {
        return MISSING_VISUAL_ROW_GUIDANCE;
    }

    /**
     * The one refusal sentence every vision face appends (exposed so a mocked
     * router can answer with the production text instead of a test-invented one).
     */
    public static final String MISSING_VISUAL_ROW_GUIDANCE =
            "请在「系统管理 → 大模型配置」新建视觉类型模型并启用"; // no-cjk-keep: user-facing refusal path sentence (R63), backend locale migration is a separate registered batch

    /**
     * Reason plus fix path: the sentence every vision face leads its
     * refusal with, so no application point drifts from the catalogue wording.
     */
    public static final String MISSING_VISUAL_ROW_MESSAGE =
            "视觉模型未配置（模型目录没有启用的视觉类型行），" // no-cjk-keep: user-facing refusal path sentence (R63), backend locale migration is a separate registered batch
            + MISSING_VISUAL_ROW_GUIDANCE;

    /** Model name of the default visual catalogue row, or null when absent. */
    public String visualModelName(long projectId) {
        LlmEndpointConfig route = visualRoute(projectId);
        return route == null ? null : route.modelName();
    }

    /** Shared brief-to-endpoint conversion (generation, chain and visual). */
    private static LlmEndpointConfig toEndpoint(LlmConfigBrief brief, String source) {
        return new LlmEndpointConfig(brief.provider(), brief.modelName(), brief.apiKey(),
                brief.baseUrl(), source, brief.promptLimitTokens(), brief.id(),
                brief.tokenizerFamily(), brief.cacheHint(), brief.structuredOutput());
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
