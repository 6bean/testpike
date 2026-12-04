package com.sixbean.testpike.aiservice.llm.domain.component;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.api.dto.LlmConfigBrief;
import com.sixbean.testpike.aiservice.testsupport.LogbackSink;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;


class ProjectLlmRouterTest {

    private CoreGateway stubGateway(LlmConfigBrief brief) {
        return new CoreGateway("http://localhost:8083") {
            @Override
            public LlmConfigBrief getProjectLlmConfig(long projectId) {
                return brief;
            }

            @Override
            public String getSysConfig(String key) {
                return null;
            }
        };
    }

    @Test
    void routePrefersProjectSelectedModelConfig() {
        LlmConfigBrief brief = new LlmConfigBrief(7L, "deepseek-main", "deepseek",
                "deepseek-chat", "sk-project", "https://api.deepseek.com/v1", "project");
        ProjectLlmRouter router = new ProjectLlmRouter(stubGateway(brief), new LlmProperties());

        LlmEndpointConfig cfg = router.route(10L);
        assertEquals("deepseek", cfg.provider());
        assertEquals("deepseek-chat", cfg.modelName());
        assertEquals("sk-project", cfg.apiKey());
        assertEquals("https://api.deepseek.com/v1", cfg.baseUrl());
        assertEquals(LlmEndpointConfig.SOURCE_PROJECT, cfg.source(), "project selection takes precedence");
    }

    @Test
    void routeFallsBackToSystemDefaultModelWhenNotSelected() {
        LlmConfigBrief brief = new LlmConfigBrief(3L, "sys-default", "openai",
                "gpt-4o", "sk-default", "http://gw/v1", "default");
        ProjectLlmRouter router = new ProjectLlmRouter(stubGateway(brief), new LlmProperties());

        LlmEndpointConfig cfg = router.route(10L);
        assertEquals("gpt-4o", cfg.modelName());
        assertEquals(LlmEndpointConfig.SOURCE_DEFAULT, cfg.source(), "system default model source");
    }

    @Test
    void routeFallsBackToConfigFileWithoutAnyConfig() {
        LlmProperties p = new LlmProperties();
        p.setProvider("deepseek");
        p.setModel("deepseek-chat");
        p.setApiKey("sk-config");
        p.setBaseUrl("http://localhost:18080/v1");
        ProjectLlmRouter router = new ProjectLlmRouter(stubGateway(null), p);

        LlmEndpointConfig cfg = router.route(10L);
        assertEquals("deepseek", cfg.provider());
        assertEquals("deepseek-chat", cfg.modelName());
        assertEquals("sk-config", cfg.apiKey());
        assertEquals(LlmEndpointConfig.SOURCE_CONFIG, cfg.source(), "falls back to the shipped config file");
    }

    @Test
    void routeFallsBackToConfigFileWhenCoreUnreachableWithoutThrowing() {
        LlmProperties p = new LlmProperties();
        p.setModel("fallback-model");
        CoreGateway broken = new CoreGateway("http://localhost:1") {
            @Override
            public LlmConfigBrief getProjectLlmConfig(long projectId) {
                throw new RuntimeException("core unreachable");
            }
        };
        ProjectLlmRouter router = new ProjectLlmRouter(broken, p);

        LlmEndpointConfig cfg = router.route(10L);
        assertEquals("fallback-model", cfg.modelName());
        assertEquals(LlmEndpointConfig.SOURCE_CONFIG, cfg.source(), "degraded path falls back visibly, never silently");
    }


    @Test
    void routeUsesSysConfigTableEndpointWhenProjectSelectionMissing() {
        CoreGateway gw = new CoreGateway("http://localhost:8083") {
            @Override
            public LlmConfigBrief getProjectLlmConfig(long projectId) {
                return null;
            }

            @Override
            public String getSysConfig(String key) {
                return switch (key) {
                    case "llm.provider" -> "openai";
                    case "llm.base-url" -> "http://cfg-gw/v1";
                    case "llm.model" -> "gpt-4o-cfg";
                    case "llm.api-key" -> "sk-cfg";
                    default -> null;
                };
            }
        };
        ProjectLlmRouter router = new ProjectLlmRouter(gw, new LlmProperties());

        LlmEndpointConfig cfg = router.route(10L);
        assertEquals("openai", cfg.provider());
        assertEquals("gpt-4o-cfg", cfg.modelName());
        assertEquals("sk-cfg", cfg.apiKey(), "api key is served from the system config table");
        assertEquals("http://cfg-gw/v1", cfg.baseUrl());
        assertEquals(LlmEndpointConfig.SOURCE_CONFIG_DB, cfg.source(), "config table wins over shipped config file");
    }

    @Test
    void routeFallsBackToEnvApiKeyWhenConfigTableOmitsKey() {
        CoreGateway gw = new CoreGateway("http://localhost:8083") {
            @Override
            public LlmConfigBrief getProjectLlmConfig(long projectId) {
                return null;
            }

            @Override
            public String getSysConfig(String key) {
                return switch (key) {
                    case "llm.provider" -> "deepseek";
                    case "llm.base-url" -> "http://cfg-gw/v1";
                    case "llm.model" -> "deepseek-chat";
                    default -> null;
                };
            }
        };
        LlmProperties p = new LlmProperties();
        p.setApiKey("sk-env");
        ProjectLlmRouter router = new ProjectLlmRouter(gw, p);

        LlmEndpointConfig cfg = router.route(10L);
        assertEquals("sk-env", cfg.apiKey(), "missing config-table key falls back to the env value");
        assertEquals(LlmEndpointConfig.SOURCE_CONFIG_DB, cfg.source());
    }

    @Test
    void routeFallsBackToConfigFileWhenConfigTableEmpty() {
        LlmProperties p = new LlmProperties();
        p.setProvider("deepseek");
        p.setModel("deepseek-chat");
        p.setApiKey("sk-config");
        p.setBaseUrl("http://localhost:18080/v1");
        ProjectLlmRouter router = new ProjectLlmRouter(stubGateway(null), p);

        LlmEndpointConfig cfg = router.route(10L);
        assertEquals(LlmEndpointConfig.SOURCE_CONFIG, cfg.source(), "empty config table falls back to the shipped config file");
        assertEquals("sk-config", cfg.apiKey());
    }

    @Test
    void routeFallbackLogNamesConfigPagesAndKeyLiterals() {
        // R32 honest-pointer: whenever routing degrades to the shipped config
        // file, the operator must be told where to fix it (menu path literal +
        // config key literals) instead of seeing a silent fallback.
        LlmProperties p = new LlmProperties();
        p.setModel("deepseek-chat");
        ProjectLlmRouter router = new ProjectLlmRouter(stubGateway(null), p);

        try (LogbackSink sink = LogbackSink.attach(ProjectLlmRouter.class)) {
            router.route(10L);
            // Runtime log text is English (open-source runtime copy rule); the
            // honest-pointer contract stays: page names + config key literals.
            String line = sink.infosContaining("falling back to config file").stream()
                    .findFirst().orElse("<missing>");
            assertTrue(line.contains("LLM configuration page")
                            && line.contains("system configuration page")
                            && line.contains("llm.provider"),
                    "fallback text must name the settings pages and the config keys (R32): " + line);
        }
    }
}
