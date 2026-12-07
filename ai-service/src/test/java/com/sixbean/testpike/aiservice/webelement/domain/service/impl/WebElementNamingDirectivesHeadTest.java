package com.sixbean.testpike.aiservice.webelement.domain.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.domain.component.AiCallLogWriter;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.pipeline.BehaviorKernelHeadProbe;
import com.sixbean.testpike.aiservice.taskstream.domain.component.TaskProcessEventStore;
import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.mock;

/**
 * Behaviour-kernel wiring proof for the survey candidate-naming head. The
 * naming leg keeps its own published template family as the domain content
 * and now delegates the gate/read/degrade sequence to the shared L0 assembly,
 * so the contract is proven through the shared probe instead of a per-leg
 * copy: a published family row becomes the head content, an explicitly closed
 * gate performs zero template reads, and a failing read degrades to the
 * built-in contract without taking the naming round down. The kernel
 * invariant rides exactly once on every path.
 */
class WebElementNamingDirectivesHeadTest {

    /** Built-in contract prefix used by the probe's three-path assertions. */
    private static final String BUILTIN_PREFIX = "你是页面元素命名员";

    private final CoreGateway gateway = mock(CoreGateway.class);
    private final WebElementNamingServiceImpl service = new WebElementNamingServiceImpl(
            gateway, mock(LlmFallbackChain.class),
            mock(com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter.class),
            mock(AiCallLogWriter.class),
            mock(TaskProcessEventStore.class), new ObjectMapper());

    @Test
    void publishedTemplateRowBecomesHeadAndKernelClauseAppearsOnce() {
        BehaviorKernelHeadProbe.publishedRowBecomesHeadAndClauseAppearsOnce(
                gateway,
                WebElementNamingServiceImpl.KEY_ENABLED,
                WebElementNamingServiceImpl.TEMPLATE_NAME,
                WebElementNamingServiceImpl.TEMPLATE_DOMAIN,
                service::templateHead,
                BUILTIN_PREFIX);
    }

    @Test
    void closedGateSkipsTemplateReadAndKeepsBuiltinContract() {
        BehaviorKernelHeadProbe.closedGateSkipsTemplateReadAndKeepsContract(
                gateway,
                WebElementNamingServiceImpl.KEY_ENABLED,
                service::templateHead,
                BUILTIN_PREFIX);
    }

    @Test
    void failingTemplateReadDegradesToBuiltinContractWithoutBreaking() {
        BehaviorKernelHeadProbe.failingReadDegradesToContractWithoutBreaking(
                gateway,
                WebElementNamingServiceImpl.KEY_ENABLED,
                service::templateHead,
                BUILTIN_PREFIX);
    }
}
