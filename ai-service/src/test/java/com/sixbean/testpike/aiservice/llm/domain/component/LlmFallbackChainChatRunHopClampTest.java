package com.sixbean.testpike.aiservice.llm.domain.component;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatCompletionRequest;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * Chat-run per-hop read bound on the dialog streaming entry. The dialog plane
 * calls the 4-argument {@code chatStreamHandle} which used to run unclamped,
 * so one provider round could hold a socket read forever once the upstream
 * went silent after its last frame (observed live: a dialog turn stayed
 * status=0 for about two hours with zero frames after the last event).
 * <p>Pinned here: every attempt's granted read bound is
 * min(resolved hop ceiling, provider timeout), the hop re-reads per attempt so
 * a saved K8 value takes effect on the next call, the bound only shortens and
 * never lengthens, and an absent ceiling keeps the legacy grant byte-identical
 * (fixtures that never stub the hop see zero drift).
 * <p>Infra (factory/router/gateway/timeout resolver) is mocked per L2 rules;
 * the fallback loop and the shared clamp seam run real code.
 */
class LlmFallbackChainChatRunHopClampTest {

    private static final long PROJECT_ID = 3L;

    private final ChainLoopFixture fixture = new ChainLoopFixture();
    private final LlmProviderFactory factory = fixture.factory;
    private final ProjectLlmRouter router = fixture.router;
    private final CoreGateway coreGateway = fixture.coreGateway;
    private final LlmTimeoutResolver timeoutResolver = fixture.timeoutResolver;

    private LlmFallbackChain chain() {
        return new LlmFallbackChain(factory, router, coreGateway, new LlmRetryPolicy(3, 1, 2),
                timeoutResolver, null, null, null);
    }

    @BeforeEach
    void routeSingleRealModeChain() {
        when(factory.isMock()).thenReturn(false);
        when(router.routeChain(PROJECT_ID)).thenReturn(List.of(ChainLoopFixture.endpoint("a")));
        when(timeoutResolver.resolveStreamIdle()).thenReturn(Duration.ofSeconds(90));
    }

    /** Streaming provider that records the granted per-attempt timeout, then
     * fails retryably so the loop keeps taking attempts through the same seam. */
    private List<Duration> recordingStallingProvider() {
        List<Duration> granted = new ArrayList<>();
        when(factory.chatStreamFor(any(), any(), any(Duration.class),
                any(Duration.class), any())).thenAnswer(invocation -> {
            granted.add(invocation.getArgument(2));
            throw new ServiceException("provider connection failed", BizErrorCode.AI_PROVIDER_ERROR);
        });
        return granted;
    }

    @Test
    void streamingEntryCapsEveryAttemptUnderTheChatRunHop() {
        when(timeoutResolver.resolve()).thenReturn(Duration.ofSeconds(1200));
        when(timeoutResolver.resolveChatRunHop()).thenReturn(Duration.ofSeconds(800));
        List<Duration> granted = recordingStallingProvider();

        assertThrows(ServiceException.class, () -> chain().chatStreamHandle(
                ChatCompletionRequest.of("m", List.of()), PROJECT_ID, null, event -> { }));

        assertEquals(List.of(Duration.ofSeconds(800), Duration.ofSeconds(800),
                        Duration.ofSeconds(800)), granted,
                "every dialog streaming attempt must read with min(provider timeout, chat-run hop)");
    }

    @Test
    void hopBoundOnlyShortensNeverLengthens() {
        when(timeoutResolver.resolve()).thenReturn(Duration.ofSeconds(300));
        when(timeoutResolver.resolveChatRunHop()).thenReturn(Duration.ofSeconds(800));
        List<Duration> granted = recordingStallingProvider();

        assertThrows(ServiceException.class, () -> chain().chatStreamHandle(
                ChatCompletionRequest.of("m", List.of()), PROJECT_ID, null, event -> { }));

        assertEquals(List.of(Duration.ofSeconds(300), Duration.ofSeconds(300),
                        Duration.ofSeconds(300)), granted,
                "a hop above the resolved timeout must leave the grant untouched");
    }

    @Test
    void hopIsReReadPerAttemptSoSavedValueAppliesNextCall() {
        when(timeoutResolver.resolve()).thenReturn(Duration.ofSeconds(1200));
        when(timeoutResolver.resolveChatRunHop())
                .thenReturn(Duration.ofSeconds(800), Duration.ofSeconds(500),
                        Duration.ofSeconds(400));
        List<Duration> granted = recordingStallingProvider();

        assertThrows(ServiceException.class, () -> chain().chatStreamHandle(
                ChatCompletionRequest.of("m", List.of()), PROJECT_ID, null, event -> { }));

        assertEquals(List.of(Duration.ofSeconds(800), Duration.ofSeconds(500),
                        Duration.ofSeconds(400)), granted,
                "the hop key is asked per attempt (K8 hot update), not frozen at call start");
    }

    @Test
    void absentHopKeepsTheLegacyGrantByteIdentical() {
        when(timeoutResolver.resolve()).thenReturn(Duration.ofSeconds(1200));
        when(timeoutResolver.resolveChatRunHop()).thenReturn(null);
        List<Duration> granted = recordingStallingProvider();

        assertThrows(ServiceException.class, () -> chain().chatStreamHandle(
                ChatCompletionRequest.of("m", List.of()), PROJECT_ID, null, event -> { }));

        assertEquals(List.of(Duration.ofSeconds(1200), Duration.ofSeconds(1200),
                        Duration.ofSeconds(1200)), granted,
                "an unresolved hop (legacy fixtures) must not change the granted timeout");
    }
}
