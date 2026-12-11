package com.sixbean.testpike.aiservice.gen.domain.service.impl;

import com.sixbean.testpike.aiservice.gen.domain.component.PromptTemplateResolver;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatCompletionRequest;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackNotice;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import com.sixbean.testpike.common.mq.AiGenMessage;
import com.sixbean.testpike.common.util.StepVariableContract;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/**
 * Template-key shape clause rides every generation prompt (both stages, both
 * the built-in assembly and the published-template branch). Diagnosis: the
 * real model emits pool keys written with CJK glyphs, which no
 * save guard or executor resolver can ever register; the guard rejects them at
 * save time, and this clause states the same identifier shape the guard
 * enforces, so the model converges instead of being refused. Single source:
 * the bytes come from {@link StepVariableContract#PROMPT_KEY_CLAUSE}, the
 * same class that owns the buildable-key pattern.
 */
class GenTemplateKeyShapePromptTest {

    private static final long TASK_ID = 7562L;
    private static final long PROJECT_ID = 3L;
    private static final long OPERATOR_ID = 11L;
    private static final long REQUIREMENT_ID = 67L;
    private static final long NEW_CASE_ID = 904L;

    /** Stage-1 draft accepted by the parser on the shared harness shape. */
    private static final String STAGE1_JSON =
            "{\"title\":\"订单导出\",\"precondition\":\"订单模块可用\"," // no-cjk-keep: CJK requirement fixture
            + "\"steps\":[{\"stepNo\":1,\"description\":\"打开 http://app.test/#/orders 页面\",\"isAssert\":0}," // no-cjk-keep: CJK requirement fixture
            + "{\"stepNo\":2,\"description\":\"点击导出按钮\",\"isAssert\":0}," // no-cjk-keep: CJK requirement fixture
            + "{\"stepNo\":3,\"description\":\"断言导出成功提示\",\"isAssert\":1}]," // no-cjk-keep: CJK requirement fixture
            + "\"expectedResult\":\"导出成功\",\"priority\":0,\"confidence\":1,\"endType\":\"web\"}"; // no-cjk-keep: CJK requirement fixture

    private final CoreGateway coreGateway = GenWiringHarness.mockCoreGateway();
    private final LlmFallbackChain chain = GenWiringHarness.mockLlmChain();
    private final ProjectLlmRouter router = GenWiringHarness.mockLlmRouter();
    private final List<String> stage1Prompts = new ArrayList<>();
    private final List<String> stage2Prompts = new ArrayList<>();

    /** Records both stage prompt bodies on the shared routing shape. */
    private void stubFlow() {
        when(router.route(PROJECT_ID)).thenReturn(GenWiringHarness.ENDPOINT);
        when(coreGateway.getProject(PROJECT_ID)).thenReturn(
                new CoreGateway.ProjectBrief(PROJECT_ID, "tpl", "zh-CN", 0));
        when(coreGateway.createCase(eq(OPERATOR_ID), any())).thenReturn(
                java.util.Map.of("id", NEW_CASE_ID, "caseNo", "TC-keyshape-904"));
        when(coreGateway.getTaskTemplatePin(anyLong())).thenReturn(null);
        when(chain.chatHandle(any(), eq(PROJECT_ID), any(LlmFallbackNotice.class)))
                .thenAnswer(inv -> {
                    ChatCompletionRequest r = inv.getArgument(0);
                    if (r.messages().get(0).content().contains("STAGE1_CASE_JSON")) {
                        stage1Prompts.add(r.messages().get(1).content());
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

    private static int occurrences(String text, String needle) {
        int count = 0;
        for (int i = text.indexOf(needle); i >= 0; i = text.indexOf(needle, i + needle.length())) {
            count++;
        }
        return count;
    }

    private void stubFullTemplate(String name, String content) {
        when(coreGateway.getSysConfig(PromptTemplateResolver.TRAFFIC_PCT_KEY)).thenReturn("0");
        when(coreGateway.promptTemplateLatestByStatus(
                eq(name), eq(PromptTemplateResolver.TEMPLATE_DOMAIN), eq(2)))
                .thenReturn(new CoreGateway.PromptTemplateBrief(2L, name,
                        PromptTemplateResolver.TEMPLATE_DOMAIN, 1, content, 2));
    }

    @Test
    void builtInStage1PromptCarriesKeyShapeClauseExactlyOnce() {
        stubFlow();

        GenWiringHarness.assembleWithPromptAdoption(coreGateway, chain, router)
                .generate(message());

        assertEquals(1, occurrences(stage1Prompts.get(0),
                        StepVariableContract.PROMPT_KEY_CLAUSE),
                "built-in stage-1 prompt must carry the key-shape clause once:\n"
                        + stage1Prompts.get(0));
    }

    @Test
    void builtInStage2PromptCarriesKeyShapeClauseExactlyOnce() {
        stubFlow();

        GenWiringHarness.assembleWithPromptAdoption(coreGateway, chain, router)
                .generate(message());

        assertEquals(1, occurrences(stage2Prompts.get(0),
                        StepVariableContract.PROMPT_KEY_CLAUSE),
                "built-in stage-2 prompt must carry the key-shape clause once:\n"
                        + stage2Prompts.get(0));
    }

    @Test
    void stage1TemplateRowWithoutClauseGetsItAppendedOnce() {
        stubFlow();
        stubFullTemplate(PromptTemplateResolver.STAGE1_TEMPLATE_NAME,
                "S1 custom skeleton\n{{requirement}}\n{{feedback}}");

        GenWiringHarness.assembleWithPromptAdoption(coreGateway, chain, router)
                .generate(message());

        assertEquals(1, occurrences(stage1Prompts.get(0),
                        StepVariableContract.PROMPT_KEY_CLAUSE),
                "template branch must still ride the clause for every run:\n"
                        + stage1Prompts.get(0));
    }

    @Test
    void stage2TemplateRowAlreadyCarryingClauseIsNotDoubled() {
        stubFlow();
        stubFullTemplate(PromptTemplateResolver.STAGE2_TEMPLATE_NAME,
                "S2 custom skeleton\n{{caseBlock}}\n{{feedback}}\n"
                        + StepVariableContract.PROMPT_KEY_CLAUSE);

        GenWiringHarness.assembleWithPromptAdoption(coreGateway, chain, router)
                .generate(message());

        assertEquals(1, occurrences(stage2Prompts.get(0),
                        StepVariableContract.PROMPT_KEY_CLAUSE),
                "a row that already spliced the clause must not receive a second copy:\n"
                        + stage2Prompts.get(0));
    }
}
