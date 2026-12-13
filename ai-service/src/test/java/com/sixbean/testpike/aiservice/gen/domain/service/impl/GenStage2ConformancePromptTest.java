package com.sixbean.testpike.aiservice.gen.domain.service.impl;

import com.sixbean.testpike.aiservice.gen.domain.component.PrototypeConformanceBridge;
import com.sixbean.testpike.aiservice.gen.domain.component.PromptTemplateResolver;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatCompletionRequest;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackNotice;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import com.sixbean.testpike.common.mq.AiGenMessage;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Stage-2 conformance wiring contracts (dual shape): a present conformance bridge with the
 * gate open rides its raw-material segment on every stage-2 prompt — the
 * built-in tail and the template {{conformanceBlock}} slot carry the same
 * bytes — while a null bridge or a closed gate injects zero bytes and never
 * touches a read door (legacy prompt shape holds byte for byte).
 */
class GenStage2ConformancePromptTest {

    private static final long TASK_ID = 7561L;
    private static final long PROJECT_ID = 3L;
    private static final long OPERATOR_ID = 11L;
    private static final long REQUIREMENT_ID = 66L;
    private static final long NEW_CASE_ID = 903L;
    private static final String GOTO_URL = "http://app.test/#/orders";
    private static final String SEGMENT =
            PrototypeConformanceBridge.SEGMENT_ANCHOR + "\n页：orders 差异：仅原型控件「导出」"; // no-cjk-keep: prompt corpus

    /** Stage-1 draft whose step plan visits one page url — the bridge input. */
    private static final String STAGE1_JSON =
            "{\"title\":\"订单导出\",\"precondition\":\"订单模块可用\"," // no-cjk-keep: CJK requirement fixture
            + "\"steps\":[{\"stepNo\":1,\"description\":\"打开 http://app.test/#/orders 页面\",\"isAssert\":0}," // no-cjk-keep: CJK requirement fixture
            + "{\"stepNo\":2,\"description\":\"点击导出按钮\",\"isAssert\":0}," // no-cjk-keep: CJK requirement fixture
            + "{\"stepNo\":3,\"description\":\"断言导出成功提示\",\"isAssert\":1}]," // no-cjk-keep: CJK requirement fixture
            + "\"expectedResult\":\"导出成功\",\"priority\":0,\"confidence\":1,\"endType\":\"web\"}"; // no-cjk-keep: CJK requirement fixture

    private final CoreGateway coreGateway = GenWiringHarness.mockCoreGateway();
    private final LlmFallbackChain chain = GenWiringHarness.mockLlmChain();
    private final ProjectLlmRouter router = GenWiringHarness.mockLlmRouter();
    private final List<String> stage2Prompts = new ArrayList<>();

    private void stubFlow() {
        when(router.route(PROJECT_ID)).thenReturn(GenWiringHarness.ENDPOINT);
        when(coreGateway.getProject(PROJECT_ID)).thenReturn(
                new CoreGateway.ProjectBrief(PROJECT_ID, "tpl", "zh-CN", 0));
        when(coreGateway.createCase(eq(OPERATOR_ID), any())).thenReturn(
                Map.of("id", NEW_CASE_ID, "caseNo", "TC-conf-903"));
        when(coreGateway.getTaskTemplatePin(anyLong())).thenReturn(null);
        when(chain.chatHandle(any(), eq(PROJECT_ID), any(LlmFallbackNotice.class)))
                .thenAnswer(inv -> {
                    ChatCompletionRequest r = inv.getArgument(0);
                    if (r.messages().get(0).content().contains("STAGE1_CASE_JSON")) {
                        return GenWiringHarness.handle(STAGE1_JSON);
                    }
                    stage2Prompts.add(r.messages().get(1).content());
                    return GenWiringHarness.handle(GenWiringHarness.STAGE2_CLEAN);
                });
    }

    private static AiGenMessage message() {
        return new AiGenMessage(TASK_ID, PROJECT_ID, OPERATOR_ID, 1, "订单导出需求", // no-cjk-keep: CJK requirement fixture
                REQUIREMENT_ID, null);
    }

    @Test
    void bridgeWithOpenGateRidesConformanceSegmentOnBuiltInStage2Tail() {
        stubFlow();
        PrototypeConformanceBridge bridge = mock(PrototypeConformanceBridge.class);
        when(bridge.conformanceSegment(eq(PROJECT_ID), eq(REQUIREMENT_ID), anyList(),
                eq(TASK_ID))).thenReturn(SEGMENT);

        GenWiringHarness.assembleWithConformance(coreGateway, chain, router, bridge)
                .generate(message());

        ArgumentCaptor<List<String>> pages = ArgumentCaptor.forClass(List.class);
        verify(bridge).conformanceSegment(eq(PROJECT_ID), eq(REQUIREMENT_ID),
                pages.capture(), eq(TASK_ID));
        assertTrue(pages.getValue().contains(GOTO_URL),
                "step plan goto pages must reach the bridge: " + pages.getValue());
        String stage2 = stage2Prompts.get(0);
        assertTrue(stage2.contains(SEGMENT),
                "built-in tail must carry the conformance segment bytes:\n" + stage2);
    }

    @Test
    void nullBridgeKeepsLegacyStage2BytesWithoutSegment() {
        stubFlow();

        GenWiringHarness.assembleWithConformance(coreGateway, chain, router, null)
                .generate(message());

        String stage2 = stage2Prompts.get(0);
        assertFalse(stage2.contains(PrototypeConformanceBridge.SEGMENT_ANCHOR),
                "null bridge = zero injection:\n" + stage2);
        assertFalse(stage2.contains(PrototypeConformanceBridge.GUIDANCE_ANCHOR),
                "null bridge must not leak the guidance shape either:\n" + stage2);
    }

    @Test
    void emptyCardDigestInjectsNothingAndSkipsTheLedgerDoor() {
        stubFlow();
        when(coreGateway.requirementImageDigests(anyLong(), anyInt())).thenReturn(List.of());

        GenWiringHarness.assembleWithConformance(coreGateway, chain, router,
                new PrototypeConformanceBridge(coreGateway)).generate(message());

        String stage2 = stage2Prompts.get(0);
        assertFalse(stage2.contains(PrototypeConformanceBridge.SEGMENT_ANCHOR),
                "no linked card = zero injection:\n" + stage2);
        assertFalse(stage2.contains(PrototypeConformanceBridge.GUIDANCE_ANCHOR),
                "no linked card never leaks the guidance shape:\n" + stage2);
        verify(coreGateway, never()).getLedgerPromptSummary(anyLong(), any(), anyInt(), anyInt());
    }

    @Test
    void templateBranchRendersConformanceBlockSlotWithSameBytes() {
        stubFlow();
        AtomicReference<CoreGateway.PromptTemplateBrief> current = new AtomicReference<>(
                new CoreGateway.PromptTemplateBrief(2L,
                        PromptTemplateResolver.STAGE2_TEMPLATE_NAME,
                        PromptTemplateResolver.TEMPLATE_DOMAIN, 1,
                        "S2 custom skeleton\n{{caseBlock}}\n{{conformanceBlock}}\n{{feedback}}",
                        2));
        when(coreGateway.getSysConfig(PromptTemplateResolver.TRAFFIC_PCT_KEY)).thenReturn("0");
        when(coreGateway.promptTemplateLatestByStatus(
                eq(PromptTemplateResolver.STAGE2_TEMPLATE_NAME),
                eq(PromptTemplateResolver.TEMPLATE_DOMAIN), eq(2)))
                .thenAnswer(inv -> current.get());
        when(coreGateway.getTaskTemplatePin(anyLong())).thenReturn(null);
        PrototypeConformanceBridge bridge = mock(PrototypeConformanceBridge.class);
        when(bridge.conformanceSegment(eq(PROJECT_ID), eq(REQUIREMENT_ID), anyList(),
                eq(TASK_ID))).thenReturn(SEGMENT);

        GenWiringHarness.assembleWithConformance(coreGateway, chain, router, bridge,
                new PromptTemplateResolver(coreGateway)).generate(message());

        String stage2 = stage2Prompts.get(0);
        assertTrue(stage2.contains(SEGMENT),
                "template branch must render {{conformanceBlock}} like the built-in tail:\n"
                        + stage2);
        assertFalse(stage2.contains("{{conformanceBlock}}"),
                "declared placeholder must not survive rendering:\n" + stage2);
    }
}
