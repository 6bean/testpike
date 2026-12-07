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

    private CoreGateway visualCatalogueGateway(java.util.List<LlmConfigBrief> rows) {
        return new CoreGateway("http://localhost:8083") {
            @Override
            public java.util.List<LlmConfigBrief> listEnabledVisualConfigs() {
                return rows;
            }

            @Override
            public String getSysConfig(String key) {
                return null;
            }
        };
    }

    // Vision faces read the model name from the type-3 catalogue rows
    // (default row first), never from a free-standing system config key.
    @Test
    void visualRouteReturnsDefaultVisualCatalogueRow() {
        LlmConfigBrief head = new LlmConfigBrief(9L, "vision-main", "openai",
                "gpt-4o-mini-vision", "sk-v", "https://api.vision.test/v1", "default",
                null, null, 3, null, null);
        LlmConfigBrief tail = new LlmConfigBrief(10L, "vision-alt", "openai",
                "other-vision", "sk-alt", "https://alt.test/v1", "default",
                null, null, 3, null, null);
        ProjectLlmRouter router = new ProjectLlmRouter(
                visualCatalogueGateway(java.util.List.of(head, tail)), new LlmProperties());

        LlmEndpointConfig cfg = router.visualRoute(10L);
        assertEquals("gpt-4o-mini-vision", cfg.modelName(), "default row sits at the catalogue head");
        assertEquals("https://api.vision.test/v1", cfg.baseUrl());
        assertEquals(LlmEndpointConfig.SOURCE_DEFAULT, cfg.source());
        assertEquals("sk-v", cfg.apiKey());
    }

    @Test
    void visualRouteReturnsNullWhenCatalogueHasNoUsableRow() {
        LlmConfigBrief blankName = new LlmConfigBrief(11L, "broken-row", "openai",
                "   ", "sk-x", "https://x.test/v1", "default", null, null, 3, null, null);
        ProjectLlmRouter empty = new ProjectLlmRouter(
                visualCatalogueGateway(java.util.List.of()), new LlmProperties());
        assertEquals(null, empty.visualRoute(10L), "no rows is a refusal signal, not a fabricated model");
        ProjectLlmRouter unusable = new ProjectLlmRouter(
                visualCatalogueGateway(java.util.List.of(blankName)), new LlmProperties());
        assertEquals(null, unusable.visualRoute(10L), "blank model name row is skipped");
        assertEquals(null, unusable.visualModelName(10L));
    }

    @Test
    void visualRouteSkipsUnusableHeadRowAndPicksNextCatalogueRow() {
        LlmConfigBrief blankName = new LlmConfigBrief(12L, "row-a", "openai",
                null, "sk-a", "https://a.test/v1", "default", null, null, 3, null, null);
        LlmConfigBrief usable = new LlmConfigBrief(13L, "row-b", "deepseek",
                "deepseek-vision", "sk-b", "https://b.test/v1", "default", null, null, 3, null, null);
        ProjectLlmRouter router = new ProjectLlmRouter(
                visualCatalogueGateway(java.util.List.of(blankName, usable)), new LlmProperties());
        assertEquals("deepseek-vision", router.visualModelName(10L));
    }

    @Test
    void visualRouteDegradesToNullWhenCoreFails() {
        CoreGateway broken = new CoreGateway("http://localhost:1") {
            @Override
            public java.util.List<LlmConfigBrief> listEnabledVisualConfigs() {
                throw new RuntimeException("core unreachable");
            }
        };
        ProjectLlmRouter router = new ProjectLlmRouter(broken, new LlmProperties());
        assertEquals(null, router.visualRoute(10L), "a degraded read must not fabricate a model row");
    }

    @Test
    void visualRowGuidanceNamesCatalogPageAndCreateAction() {
        ProjectLlmRouter router = new ProjectLlmRouter(stubGateway(null), new LlmProperties());
        String guidance = router.missingVisualRowGuidance();
        assertTrue(guidance.contains("系统管理"), guidance); // no-cjk-keep: pins the user-facing refusal path literals (R63 three elements)
        assertTrue(guidance.contains("大模型配置"), guidance); // no-cjk-keep: catalogue page name as shown in the menu
        assertTrue(guidance.contains("新建"), guidance); // no-cjk-keep: the create action named in the refusal
    }
}
