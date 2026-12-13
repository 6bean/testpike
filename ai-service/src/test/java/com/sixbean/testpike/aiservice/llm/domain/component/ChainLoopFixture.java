package com.sixbean.testpike.aiservice.llm.domain.component;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;

import static org.mockito.Mockito.mock;

/**
 * Single-source L2 fixture for fallback-chain loop tests (R40): the provider
 * factory, router, gateway and timeout resolver stubs plus the plain endpoint
 * shape appeared verbatim in a second test class, so the block lives here once
 * and every loop test composes it. Mocked infra only — the chain loop, retry
 * policy and clamp seams always run real code.
 */
final class ChainLoopFixture {

    final LlmProviderFactory factory = mock(LlmProviderFactory.class);
    final ProjectLlmRouter router = mock(ProjectLlmRouter.class);
    final CoreGateway coreGateway = mock(CoreGateway.class);
    final LlmTimeoutResolver timeoutResolver = mock(LlmTimeoutResolver.class);

    /** Real-mode endpoint on the config source with a stable base url. */
    static LlmEndpointConfig endpoint(String provider) {
        return new LlmEndpointConfig(provider, "model-" + provider, "dummy-key",
                "http://localhost:4000/v1", LlmEndpointConfig.SOURCE_CONFIG);
    }
}
