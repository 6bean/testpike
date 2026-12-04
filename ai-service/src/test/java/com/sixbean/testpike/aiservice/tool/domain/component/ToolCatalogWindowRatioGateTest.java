package com.sixbean.testpike.aiservice.tool.domain.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.ToolFcAssemblyRemoteItem;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatToolDef;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatToolFunction;
import com.sixbean.testpike.aiservice.llm.domain.component.Cl100kTokenEstimator;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmEndpointConfig;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import com.sixbean.testpike.aiservice.llm.domain.component.TokenCounter;
import com.sixbean.testpike.aiservice.llm.domain.component.ToolDefinitionTokenMeter;
import com.sixbean.testpike.aiservice.tool.domain.FcPlan;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Catalog trigger gate across both tiers: the shipped tool-count tier and the
 * definition-share tier (measured definition tokens against the routed context
 * window). Either tier opens the door — whichever is reached first — and with
 * no window in hand the count tier alone governs, byte-identical to the shape
 * that predates the share tier.
 * <p>Both remote faces are stand-ins at the infrastructure boundary (config
 * values and the assembly read), so the suites here stay pure decision tests;
 * the call chain itself is exercised by the assembly suites.
 */
class ToolCatalogWindowRatioGateTest {

    private static final int FAT_DESC_LENGTH = 400;
    private static final long PROJECT_WITH_TOOLS = 3L;

    /** Shipped default share is 3% of the window: 3000 of 100000, strictly-greater. */
    @Test
    void shippedDefaultShareSitsAtThreePercent() {
        FcToolCatalog catalog = catalogWith("");
        assertEquals(3, catalog.windowRatioPercent());
        assertFalse(catalog.decide(3, 3000, 100000).active());
        assertTrue(catalog.decide(3, 3001, 100000).active());
    }

    /** A handful of fat definitions trips the share tier while the count stays low. */
    @Test
    void shareTierOpensBelowTheCountThreshold() {
        FcToolCatalog.CatalogGate gate = catalogWith("").decide(3, 4000, 100000);
        assertTrue(gate.active());
        assertTrue(gate.ratioTier());
        assertFalse(gate.countTier());
        assertEquals(4000, gate.definitionTokens());
        assertEquals(100000, gate.contextWindowTokens());
    }

    /** No window in hand (route silent) leaves the count tier in charge. */
    @Test
    void countTierGovernsWithoutAWindow() {
        FcToolCatalog catalog = catalogWith("");
        FcToolCatalog.CatalogGate over = catalog.decide(25, 0, null);
        assertTrue(over.active());
        assertTrue(over.countTier());
        assertFalse(over.ratioTier());
        assertNull(over.contextWindowTokens());
        assertFalse(catalog.decide(3, 0, null).active());
    }

    /** Both tiers over: the gate is still one door, and the verdict names both. */
    @Test
    void bothTiersReachTheSameDoor() {
        FcToolCatalog.CatalogGate gate = catalogWith("").decide(25, 4000, 100000);
        assertTrue(gate.active());
        assertTrue(gate.countTier());
        assertTrue(gate.ratioTier());
    }

    /** Configured 0 turns the share tier off; the count tier still works. */
    @Test
    void explicitZeroDisablesTheShareTier() {
        FcToolCatalog catalog = catalogWith("0");
        assertEquals(0, catalog.windowRatioPercent());
        assertFalse(catalog.decide(3, 900000, 1000).active());
        assertTrue(catalog.decide(25, 0, null).active());
    }

    /** Out-of-band and unparseable values fall back to the shipped 3%, never steer silently. */
    @Test
    void outOfBandShareFallsBackToTheShippedDefault() {
        assertEquals(3, catalogWith("9").windowRatioPercent());
        assertEquals(3, catalogWith("wide").windowRatioPercent());
    }

    /** The meter counts name, description and parameter JSON; empty input costs nothing. */
    @Test
    void meterMeasuresTheWholeDefinition() {
        Cl100kTokenEstimator estimator = new Cl100kTokenEstimator(new TokenCounter());
        assertEquals(0, ToolDefinitionTokenMeter.measure(estimator, List.of()));
        assertEquals(0, ToolDefinitionTokenMeter.measure(estimator, null));
        ChatToolDef thin = def("thin", "short");
        ChatToolDef fat = def("fat", "x".repeat(FAT_DESC_LENGTH));
        int one = ToolDefinitionTokenMeter.measure(estimator, List.of(thin));
        int two = ToolDefinitionTokenMeter.measure(estimator, List.of(thin, fat));
        assertTrue(one > 0);
        assertTrue(two > one);
    }

    /** Assembly measures then defers; without a router the count tier keeps every tool resident. */
    @Test
    void assemblyMeasuresThenDefers() {
        CoreGateway gateway = gatewayWithAssembly();
        ProjectLlmRouter router = mock(ProjectLlmRouter.class);
        when(router.route(PROJECT_WITH_TOOLS)).thenReturn(endpoint(1000));
        LlmFunctionCalling withRouter = new LlmFunctionCalling(gateway, new ObjectMapper(),
                catalogWith(""), null, router);
        FcPlan deferredPlan = withRouter.assemblePlan(PROJECT_WITH_TOOLS, null);
        assertEquals(3, deferredPlan.deferred().size());
        assertTrue(deferredPlan.tools().stream()
                .anyMatch(d -> FcToolCatalog.isSearchCall(d.function().name())));

        LlmFunctionCalling withoutRouter = new LlmFunctionCalling(gateway,
                new ObjectMapper(), catalogWith(""));
        FcPlan legacyPlan = withoutRouter.assemblePlan(PROJECT_WITH_TOOLS, null);
        assertEquals(3, legacyPlan.tools().size());
        assertTrue(legacyPlan.deferred().isEmpty());
    }

    /** A route that cannot answer leaves the count tier in charge instead of failing assembly. */
    @Test
    void failedRouteFallsBackToTheCountTier() {
        CoreGateway gateway = gatewayWithAssembly();
        ProjectLlmRouter router = mock(ProjectLlmRouter.class);
        when(router.route(anyLong())).thenThrow(new IllegalStateException("no endpoint"));
        LlmFunctionCalling calling = new LlmFunctionCalling(gateway, new ObjectMapper(),
                catalogWith(""), null, router);
        FcPlan plan = calling.assemblePlan(PROJECT_WITH_TOOLS, null);
        assertEquals(3, plan.tools().size());
        assertTrue(plan.deferred().isEmpty());
    }

    private static FcToolCatalog catalogWith(String ratioAnswer) {
        CoreGateway gateway = mock(CoreGateway.class);
        when(gateway.getSysConfig(eq(FcToolCatalog.KEY_WINDOW_RATIO))).thenReturn(ratioAnswer);
        when(gateway.getSysConfig(eq(FcToolCatalog.KEY_THRESHOLD))).thenReturn("20");
        when(gateway.getSysConfig(eq(FcToolCatalog.KEY_CORE_TOOLS))).thenReturn("");
        when(gateway.getSysConfig(eq(FcToolCatalog.KEY_EXPAND_MAX))).thenReturn("8");
        return new FcToolCatalog(gateway, new ObjectMapper());
    }

    private static CoreGateway gatewayWithAssembly() {
        CoreGateway gateway = mock(CoreGateway.class);
        when(gateway.getSysConfig(eq(FcToolCatalog.KEY_WINDOW_RATIO))).thenReturn("");
        when(gateway.getSysConfig(eq(FcToolCatalog.KEY_THRESHOLD))).thenReturn("20");
        when(gateway.getSysConfig(eq(FcToolCatalog.KEY_CORE_TOOLS))).thenReturn("");
        when(gateway.getSysConfig(eq(FcToolCatalog.KEY_EXPAND_MAX))).thenReturn("8");
        when(gateway.getProjectFcAssembly(eq(PROJECT_WITH_TOOLS), any()))
                .thenReturn(fatTools(3));
        return gateway;
    }

    private static LlmEndpointConfig endpoint(int windowTokens) {
        return new LlmEndpointConfig("openai", "gpt-4o", "k", "http://127.0.0.1:1",
                LlmEndpointConfig.SOURCE_DEFAULT, windowTokens, 1L, "cl100k", null, null);
    }

    private static List<ToolFcAssemblyRemoteItem> fatTools(int count) {
        String desc = "x".repeat(FAT_DESC_LENGTH);
        return IntStream.range(0, count)
                .mapToObj(i -> ToolCatalogFixtures.item(200 + i, String.format("tool_%02d", i),
                        desc, null, desc))
                .toList();
    }

    private static ChatToolDef def(String name, String description) {
        try {
            return new ChatToolDef(new ChatToolFunction(name, description,
                    new ObjectMapper().readTree("{\"type\":\"object\",\"properties\":{}}")));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
