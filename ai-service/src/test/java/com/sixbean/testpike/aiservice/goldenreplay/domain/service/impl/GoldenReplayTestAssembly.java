package com.sixbean.testpike.aiservice.goldenreplay.domain.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.gen.domain.component.SemanticMatcher;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.judge.infrastructure.remote.JudgeCoreGateway;
import com.sixbean.testpike.aiservice.llm.domain.component.EmbeddingFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.EmbeddingProperties;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import com.sixbean.testpike.aiservice.tool.domain.component.LlmFunctionCalling;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Shared collaborator assembly for the golden-replay executor tests: builds
 * the four mocked gateways plus the service under test at one point so the
 * drift-comparison and pipeline replay axes stub the same wiring without a
 * second copy of the construction (single-source test fixture). The function
 * caller is the real component over the mocked core gateway — the tool
 * assembly it reads is infrastructure, never the unit under test.
 */
final class GoldenReplayTestAssembly {

    private final CoreGateway coreGateway;
    private final JudgeCoreGateway judgeCoreGateway;
    private final LlmFallbackChain llmFallbackChain;
    private final ProjectLlmRouter router;
    private final LlmFunctionCalling llmFunctionCalling;
    private final GoldenReplayServiceImpl service;

    GoldenReplayTestAssembly() {
        this(new SemanticMatcher(embeddingChainFailingClosed(), embeddingProperties()));
    }

    /**
     * Semantic branch over the given matcher: the pipeline axis embeds titles
     * through it, so a test that wants a real semantic reading passes a
     * matcher over a stubbed embedding chain (infrastructure boundary only).
     */
    GoldenReplayTestAssembly(SemanticMatcher matcher) {
        coreGateway = mock(CoreGateway.class);
        judgeCoreGateway = mock(JudgeCoreGateway.class);
        llmFallbackChain = mock(LlmFallbackChain.class);
        router = mock(ProjectLlmRouter.class);
        var mapper = new ObjectMapper();
        llmFunctionCalling = new LlmFunctionCalling(coreGateway, mapper);
        service = new GoldenReplayServiceImpl(coreGateway, judgeCoreGateway,
                llmFallbackChain, router, llmFunctionCalling, mapper, matcher);
    }

    /** Default chain: an unconfigured embedding route, which must degrade, never fabricate a vector. */
    private static EmbeddingFallbackChain embeddingChainFailingClosed() {
        EmbeddingFallbackChain chain = mock(EmbeddingFallbackChain.class);
        when(chain.embed(any(), anyLong())).thenThrow(new ServiceException(
                "no embedding model row configured for this project", BizErrorCode.AI_PROVIDER_ERROR));
        return chain;
    }

    private static EmbeddingProperties embeddingProperties() {
        EmbeddingProperties properties = new EmbeddingProperties();
        properties.setModel("test-embed");
        return properties;
    }

    LlmFunctionCalling llmFunctionCalling() {
        return llmFunctionCalling;
    }

    CoreGateway coreGateway() {
        return coreGateway;
    }

    JudgeCoreGateway judgeCoreGateway() {
        return judgeCoreGateway;
    }

    LlmFallbackChain llmFallbackChain() {
        return llmFallbackChain;
    }

    ProjectLlmRouter router() {
        return router;
    }

    GoldenReplayServiceImpl service() {
        return service;
    }
}
