package com.sixbean.testpike.aiservice.llm.domain.component;

import com.sixbean.testpike.aiservice.doc.domain.component.ExtractDeadline;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatCompletionRequest;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Task-level deadline hard stop across the whole retry loop, sibling of the
 * segment that clamped only per endpoint.
 * <p>Pinned here: every retry attempt re-reads the remaining window so the
 * per-attempt timeout is min(resolved timeout key, remaining); once the window
 * is spent the retry policy aborts immediately through the attempt gate
 * (no backoff burn, no further provider call, no degradation attempt);
 * a null clamp keeps the legacy loop byte-for-byte (other callers zero drift);
 * the fake clock proves the retry wall never exceeds the deadline.
 * <p>Infra (factory/router/gateway) is mocked per L2 rules; the chain loop,
 * retry policy and deadline component all run real code.
 */
class LlmFallbackChainDeadlineHardStopTest {

    private static final long PROJECT_ID = 3L;

    private final LlmProviderFactory factory = mock(LlmProviderFactory.class);
    private final ProjectLlmRouter router = mock(ProjectLlmRouter.class);
    private final CoreGateway coreGateway = mock(CoreGateway.class);
    private final LlmTimeoutResolver timeoutResolver = mock(LlmTimeoutResolver.class);

    private static LlmEndpointConfig endpoint(String provider) {
        return new LlmEndpointConfig(provider, "model-" + provider, "dummy-key",
                "http://localhost:4000/v1", LlmEndpointConfig.SOURCE_CONFIG);
    }

    private LlmFallbackChain chain(LlmRetryPolicy policy) {
        return new LlmFallbackChain(factory, router, coreGateway, policy,
                timeoutResolver, null, null, null);
    }

    @BeforeEach
    void routeSingleRealModeChain() {
        when(factory.isMock()).thenReturn(false);
        when(timeoutResolver.resolve()).thenReturn(Duration.ofSeconds(300));
    }

    /** Streaming-side stalling provider: records granted timeouts and
     * burns the fake clock, then fails retryably; pins that the shared fallback
     * loop applies the same per-retry clamp and hard stop to the streaming
     * entry as to blocking chat (one loop, one implementation source). */
    private List<Duration> stallingStreamProvider(AtomicLong now) {
        List<Duration> granted = new ArrayList<>();
        when(factory.chatStreamFor(any(), any(), any(Duration.class),
                any(Duration.class), any())).thenAnswer(invocation -> {
            Duration timeout = invocation.getArgument(2);
            granted.add(timeout);
            now.addAndGet(Math.min(120_000L, timeout.toMillis()));
            throw new ServiceException("provider connection failed", BizErrorCode.AI_PROVIDER_ERROR);
        });
        return granted;
    }

    @Test
    void streamingEntryRetriesClampToRemainingWindowThenHardStop() {
        when(router.routeChain(PROJECT_ID)).thenReturn(List.of(endpoint("a")));
        when(timeoutResolver.resolveStreamIdle()).thenReturn(Duration.ofSeconds(90));
        AtomicLong now = new AtomicLong();
        ExtractDeadline deadline = new ExtractDeadline(400_000L, now::get);
        List<Duration> granted = stallingStreamProvider(now);

        ServiceException ex = assertThrows(ServiceException.class,
                () -> chain(new LlmRetryPolicy(5, 1, 2)).chatStreamHandle(
                        ChatCompletionRequest.of("m", List.of()), PROJECT_ID, null,
                        event -> { }, deadline::clamp));

        assertEquals(List.of(Duration.ofSeconds(300), Duration.ofSeconds(280),
                        Duration.ofSeconds(160), Duration.ofSeconds(40)), granted,
                "streaming retry timeout must be min(300s key, remaining window); stop once the window is spent");
        assertEquals(BizErrorCode.AI_TIMEOUT, ex.getCode(),
                "streaming hard-stop code must be AI_TIMEOUT, never masquerading as a provider error");
        assertTrue(now.get() <= deadline.deadlineEpochMillis(),
                "streaming wall clock must stay within the task deadline (fake clock: " + now.get() + "ms)");
    }

    @Test
    void streamingEntryExhaustedAtWindowStartThrowsAiTimeoutWithZeroCalls() {
        when(router.routeChain(PROJECT_ID)).thenReturn(List.of(endpoint("a")));
        ExtractDeadline spent = new ExtractDeadline(0L, () -> 1_000L);

        ServiceException ex = assertThrows(ServiceException.class,
                () -> chain(new LlmRetryPolicy(3, 1, 2)).chatStreamHandle(
                        ChatCompletionRequest.of("m", List.of()), PROJECT_ID, null,
                        event -> { }, spent::clamp));

        verify(factory, never()).chatStreamFor(any(), any(), any(Duration.class),
                any(Duration.class), any());
        assertEquals(BizErrorCode.AI_TIMEOUT, ex.getCode());
    }

    /** Stalling provider: consumes min(120s, granted timeout) of the fake clock, then fails retryably. */
    private List<Duration> stallingProvider(AtomicLong now) {
        List<Duration> granted = new ArrayList<>();
        when(factory.chatFor(any(), any(), any(Duration.class))).thenAnswer(invocation -> {
            Duration timeout = invocation.getArgument(2);
            granted.add(timeout);
            now.addAndGet(Math.min(120_000L, timeout.toMillis()));
            throw new ServiceException("provider connection failed", BizErrorCode.AI_PROVIDER_ERROR);
        });
        return granted;
    }

    @Test
    void retriesClampToRemainingWindowAndHardStopWithoutFurtherCallsAfterExhaustion() {
        when(router.routeChain(PROJECT_ID)).thenReturn(List.of(endpoint("a")));
        AtomicLong now = new AtomicLong();
        ExtractDeadline deadline = new ExtractDeadline(400_000L, now::get);
        List<Duration> granted = stallingProvider(now);
        LlmRetryPolicy policy = new LlmRetryPolicy(5, 1, 2);

        ServiceException ex = assertThrows(ServiceException.class,
                () -> chain(policy).chat(ChatCompletionRequest.of("m", List.of()),
                        PROJECT_ID, null, false, deadline::clamp));

        assertEquals(List.of(Duration.ofSeconds(300), Duration.ofSeconds(280),
                        Duration.ofSeconds(160), Duration.ofSeconds(40)), granted,
                "every retry timeout must be min(300s key, remaining window); stop once the window is spent");
        verify(factory, times(4)).chatFor(any(), any(), any(Duration.class));
        assertEquals(BizErrorCode.AI_TIMEOUT, ex.getCode(),
                "hard-stop code must be AI_TIMEOUT, never masquerading as a provider error");
        // no-cjk-keep: pins the production ExtractDeadline rejection literal until that component family is translated
        assertTrue(ex.getMessage().contains("时长上限"),
                "the deadline message must name the time budget, actual=" + ex.getMessage());
        assertTrue(now.get() <= deadline.deadlineEpochMillis(),
                "total wall clock must stay within the task deadline (fake clock: "
                        + now.get() + "ms vs "
                        + deadline.deadlineEpochMillis() + "ms)");
    }

    @Test
    void exhaustedAtWindowStartThrowsAiTimeoutWithZeroCalls() {
        when(router.routeChain(PROJECT_ID)).thenReturn(List.of(endpoint("a")));
        ExtractDeadline spent = new ExtractDeadline(0L, () -> 1_000L);

        ServiceException ex = assertThrows(ServiceException.class,
                () -> chain(new LlmRetryPolicy(5, 1, 2)).chat(
                        ChatCompletionRequest.of("m", List.of()),
                        PROJECT_ID, null, false, spent::clamp));

        verify(factory, never()).chatFor(any(), any(), any(Duration.class));
        assertEquals(BizErrorCode.AI_TIMEOUT, ex.getCode());
    }

    @Test
    void exhaustedDeadlineSkipsRemainingFallbackEndpoints() {
        when(router.routeChain(PROJECT_ID)).thenReturn(List.of(endpoint("a"), endpoint("b")));
        ExtractDeadline spent = new ExtractDeadline(0L, () -> 1_000L);

        ServiceException ex = assertThrows(ServiceException.class,
                () -> chain(new LlmRetryPolicy(3, 1, 2)).chat(
                        ChatCompletionRequest.of("m", List.of()),
                        PROJECT_ID, null, false, spent::clamp));

        verify(factory, never()).chatFor(any(), any(), any(Duration.class));
        assertEquals(BizErrorCode.AI_TIMEOUT, ex.getCode(),
                "chain-exhaustion aggregate keeps AI_TIMEOUT, must not drift into a provider error");
    }

    @Test
    void callersWithoutClampKeepLegacyRetrySemanticsZeroDrift() {
        when(router.routeChain(PROJECT_ID)).thenReturn(List.of(endpoint("a")));
        AtomicLong now = new AtomicLong();
        List<Duration> granted = stallingProvider(now);

        ServiceException ex = assertThrows(ServiceException.class,
                () -> chain(new LlmRetryPolicy(3, 1, 2)).chat(
                        ChatCompletionRequest.of("m", List.of()), PROJECT_ID, null, false));

        assertEquals(3, granted.size(), "legacy chain still burns all 3 attempts (old semantics)");
        assertTrue(granted.stream().allMatch(t -> t.equals(Duration.ofSeconds(300))),
                "without a task window each attempt uses the resolved key timeout as-is");
        assertEquals(BizErrorCode.AI_PROVIDER_ERROR, ex.getCode());
    }
}
