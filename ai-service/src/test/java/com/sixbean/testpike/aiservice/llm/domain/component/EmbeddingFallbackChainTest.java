package com.sixbean.testpike.aiservice.llm.domain.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatCompletionRequest;
import com.sixbean.testpike.aiservice.llm.api.dto.EmbeddingCompletionRequest;
import com.sixbean.testpike.aiservice.llm.domain.LlmChatResult;
import com.sixbean.testpike.aiservice.llm.domain.LlmEmbeddingResult;
import com.sixbean.testpike.aiservice.llm.domain.service.impl.MockLlmProvider;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;


class EmbeddingFallbackChainTest {

    private final EmbeddingDimensionGuard guard = new EmbeddingDimensionGuard();

    private EmbeddingEndpointConfig endpoint(long id, String baseUrl, int dimension) {
        return new EmbeddingEndpointConfig("dashscope-compatible", "emb-" + id, "sk-" + id,
                baseUrl, EmbeddingEndpointConfig.SOURCE_PROJECT, dimension, id);
    }

    private LlmEmbeddingResult vectors(int dimension) {
        return new LlmEmbeddingResult(List.of(new float[dimension]), "dashscope-compatible",
                "text-embedding-v3", 5, 10L);
    }
    
    private EmbeddingRouter stubRouter(List<EmbeddingEndpointConfig> chain) {
        return new EmbeddingRouter(new CoreGateway("http://localhost:8083"), new EmbeddingProperties()) {
            @Override
            public List<EmbeddingEndpointConfig> routeChain(long projectId) {
                return chain;
            }

            @Override
            public EmbeddingEndpointConfig route(long projectId) {
                return chain.isEmpty() ? null : chain.get(0);
            }
        };
    }

    private EmbeddingFallbackChain chain(LlmProviderFactory factory, List<EmbeddingEndpointConfig> endpoints,
                                         LlmRetryPolicy retryPolicy) {
        return new EmbeddingFallbackChain(factory, stubRouter(endpoints), retryPolicy,
                new LlmTimeoutResolver(null, new LlmProperties()), guard);
    }

    @Test
    void emptyRouteChainFailsClosedAndNamesEmbeddingProvider() {
        LlmProviderFactory factory = new LlmProviderFactory(
                new MockLlmProvider("m"), new LlmProperties(), new ObjectMapper()) {
            @Override
            public boolean isMock() {
                return false;
            }
        };
        ServiceException ex = assertThrows(ServiceException.class, () -> chain(factory, List.of(),
                new LlmRetryPolicy(1, 1, 2))
                .embed(EmbeddingCompletionRequest.of("text-embedding-v3", List.of("文本")), 1L)); // no-cjk-keep: chinese embedding payload is the business-content corpus fixture
        assertEquals(BizErrorCode.AI_PROVIDER_ERROR, ex.getCode());
        assertTrue(ex.getMessage().contains("embedding"), "refusal must name embedding: " + ex.getMessage());
    }
    
    @Test
    void firstCandidateModelNameAnchorsRoutedEndpointNotCallerDefault() {
        List<String> sentModels = new ArrayList<>();
        List<Integer> sentDimensions = new ArrayList<>();
        LlmProviderFactory factory = new LlmProviderFactory(
                new MockLlmProvider("m"), new LlmProperties(), new ObjectMapper()) {
            @Override
            public boolean isMock() {
                return false;
            }

            @Override
            public LlmEmbeddingResult embedFor(EmbeddingCompletionRequest request,
                                               EmbeddingEndpointConfig endpoint, Duration timeout) {
                sentModels.add(request.model());
                sentDimensions.add(request.dimensions());
                return "text-embedding-v4".equals(request.model())
                        ? vectors(endpoint.dimension()) : vectors(1024);
            }
        };
        LlmEmbeddingResult result = chain(factory,
                List.of(new EmbeddingEndpointConfig("openai-compatible", "text-embedding-v4",
                        "sk-x", "http://localhost:4000/v1",
                        EmbeddingEndpointConfig.SOURCE_DEFAULT_EMB, 1536, 1196L)),
                new LlmRetryPolicy(1, 1, 2))
                .embed(EmbeddingCompletionRequest.of("text-embedding-v3", List.of("文本")), 0L); // no-cjk-keep: chinese embedding payload is the business-content corpus fixture
        assertEquals(List.of("text-embedding-v4"), sentModels,
                "the routed request must carry the endpoint's own model name (catalog authority), never the caller default v3");
        assertEquals(1536, result.embeddings().get(0).length, "guard passes the routed dimension so persisting stays feasible");
        assertEquals(List.of(1536), sentDimensions,
                "the routed endpoint width must travel in the embedding request (non-default provider widths are only honored via dimensions)");
    }

    @Test
    void firstCandidateFailureFallsBackToSecondCandidate() {
        AtomicInteger calls = new AtomicInteger();
        LlmProviderFactory factory = new LlmProviderFactory(
                new MockLlmProvider("m"), new LlmProperties(), new ObjectMapper()) {
            @Override
            public boolean isMock() {
                return false;
            }

            @Override
            public LlmEmbeddingResult embedFor(EmbeddingCompletionRequest request,
                                               EmbeddingEndpointConfig endpoint, Duration timeout) {
                if (calls.incrementAndGet() == 1) {
                    throw new ServiceException("AI provider call failed: 503", BizErrorCode.AI_PROVIDER_ERROR);
                }
                return vectors(endpoint.dimension());
            }
        };
        LlmEmbeddingResult result = chain(factory,
                List.of(endpoint(1L, "https://a/v1", 3), endpoint(2L, "https://b/v1", 3)),
                new LlmRetryPolicy(1, 1, 2)).embed(
                        EmbeddingCompletionRequest.of("emb-1", List.of("文本")), 1L); // no-cjk-keep: chinese embedding payload is the business-content corpus fixture
        assertEquals(2, calls.get(), "first candidate once + second candidate once (retry=1, no re-roll)");
        assertEquals(3, result.embeddings().get(0).length);
    }

    @Test
    void retryExhaustionWalksEveryEndpointWithinBackoffBudget() {
        AtomicInteger calls = new AtomicInteger();
        LlmProviderFactory factory = new LlmProviderFactory(
                new MockLlmProvider("m"), new LlmProperties(), new ObjectMapper()) {
            @Override
            public boolean isMock() {
                return false;
            }

            @Override
            public LlmEmbeddingResult embedFor(EmbeddingCompletionRequest request,
                                               EmbeddingEndpointConfig endpoint, Duration timeout) {
                calls.incrementAndGet();
                throw new ServiceException("model call timeout", BizErrorCode.AI_TIMEOUT);
            }
        };
        ServiceException ex = assertThrows(ServiceException.class, () -> chain(factory,
                List.of(endpoint(1L, "https://a/v1", 3), endpoint(2L, "https://b/v1", 3)),
                new LlmRetryPolicy(2, 1, 2)).embed(
                        EmbeddingCompletionRequest.of("emb-1", List.of("文本")), 1L)); // no-cjk-keep: chinese embedding payload is the business-content corpus fixture
        assertEquals(4, calls.get(), "each endpoint exhausts its retries before falling back (small-number replay of IT-EMB-05 backoff<=3 semantics)");
        assertEquals(BizErrorCode.AI_TIMEOUT, ex.getCode(), "the last error code is preserved");
    }

    @Test
    void mockModeThrowsPlainRefusalWithoutFakeVectors() {
        AtomicInteger calls = new AtomicInteger();
        LlmProviderFactory mockFactory = new LlmProviderFactory(
                new MockLlmProvider("m"), new LlmProperties(), new ObjectMapper()) {
            @Override
            public LlmEmbeddingResult embedFor(EmbeddingCompletionRequest request,
                                               EmbeddingEndpointConfig endpoint, Duration timeout) {
                calls.incrementAndGet();
                throw new ServiceException("embedding service unavailable: running in mock provider mode, "
                        + "configure a real embedding provider (llm.mock-enabled=false)",
                        BizErrorCode.AI_PROVIDER_ERROR);
            }
        };
        assertTrue(mockFactory.isMock());
        ServiceException ex = assertThrows(ServiceException.class, () -> chain(mockFactory,
                List.of(endpoint(1L, "https://a/v1", 3)), new LlmRetryPolicy(3, 1, 2))
                .embed(EmbeddingCompletionRequest.of("emb", List.of("文本")), 1L)); // no-cjk-keep: chinese embedding payload is the business-content corpus fixture
        assertEquals(BizErrorCode.AI_PROVIDER_ERROR, ex.getCode());
        assertTrue(ex.getMessage().contains("mock"), "refusal must name the mock provider mode: " + ex.getMessage());
        assertEquals(0, calls.get(), "mock throws before the retry/fallback chain (no fake vectors, no wasted retries)");
    }

    @Test
    void dimensionMismatchIsBlockedByGuardBeforePersist() {
        LlmProviderFactory factory = new LlmProviderFactory(
                new MockLlmProvider("m"), new LlmProperties(), new ObjectMapper()) {
            @Override
            public boolean isMock() {
                return false;
            }

            @Override
            public LlmEmbeddingResult embedFor(EmbeddingCompletionRequest request,
                                               EmbeddingEndpointConfig endpoint, Duration timeout) {
                return vectors(8);
            }
        };
        ServiceException ex = assertThrows(ServiceException.class, () -> chain(factory,
                List.of(endpoint(1L, "https://a/v1", 3)), new LlmRetryPolicy(1, 1, 2))
                .embed(EmbeddingCompletionRequest.of("emb", List.of("文本")), 1L)); // no-cjk-keep: chinese embedding payload is the business-content corpus fixture
        assertEquals(BizErrorCode.VALIDATION_ERROR, ex.getCode(),
                "dimension fail-fast is anchored at the fallback chain exit (IT-VEC-01)");
        assertTrue(ex.getMessage().contains("vector dimension"));
    }
}
