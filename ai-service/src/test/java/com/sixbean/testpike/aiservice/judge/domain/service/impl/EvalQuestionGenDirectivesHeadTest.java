package com.sixbean.testpike.aiservice.judge.domain.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import com.sixbean.testpike.aiservice.llm.pipeline.BehaviorKernelHeadProbe;
import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.mock;

/**
 * Behaviour-kernel wiring proof for the evaluation question-generation leg
 * after the governance key was retired (R87-B): the system head comes from
 * the shared L0 always-on assembly single source, keeping the parser-facing
 * marker and output schema on the built-in contract side, with zero
 * governance reads. Assertion bodies live in BehaviorKernelHeadProbe
 * (R40 — the retired-key contract is proven once, consumed per leg).
 */
class EvalQuestionGenDirectivesHeadTest {

    private static final String BUILTIN_HEAD_PREFIX = "你是评测集造题器";

    private final CoreGateway coreGateway = mock(CoreGateway.class);
    private final EvalQuestionGenServiceImpl service = new EvalQuestionGenServiceImpl(
            coreGateway, mock(LlmFallbackChain.class), mock(ProjectLlmRouter.class),
            new ObjectMapper(), null, null);

    @Test
    void publishedTemplateRowHeadsThePromptWithZeroConfigReads() {
        BehaviorKernelHeadProbe.alwaysOnPublishedRowBecomesHeadAndClauseAppearsOnce(
                coreGateway, EvalQuestionGenServiceImpl.TEMPLATE_NAME,
                EvalQuestionGenServiceImpl.TEMPLATE_DOMAIN,
                service::behaviorDirectivesHead, BUILTIN_HEAD_PREFIX);
    }

    @Test
    void templateReadFailureDegradesToBuiltinContractWithoutBreaking() {
        BehaviorKernelHeadProbe.alwaysOnFailingReadDegradesToContractWithoutBreaking(
                coreGateway, EvalQuestionGenServiceImpl.TEMPLATE_NAME,
                EvalQuestionGenServiceImpl.TEMPLATE_DOMAIN,
                service::behaviorDirectivesHead, BUILTIN_HEAD_PREFIX);
    }
}
