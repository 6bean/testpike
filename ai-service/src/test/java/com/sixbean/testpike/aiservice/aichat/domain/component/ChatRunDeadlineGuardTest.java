package com.sixbean.testpike.aiservice.aichat.domain.component;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmTimeoutResolver;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmProperties;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bounded-terminal guard for one dialog run.
 *
 * Evidence behind these cases: a dialog turn whose upstream provider keeps a
 * socket alive with silent drip frames ran ~2h past every existing per-hop
 * bound (a stalled session row stayed open with no terminal frame, no error
 * log). Per-line idle guards cannot cap that shape, so the whole turn needs a
 * wall-clock deadline that fires from its OWN thread — honest terminal state
 * even while the run thread is blocked.
 *
 * Two directions are pinned (cap-branch bidirectional self-test):
 *  1. deadline exceeded -> the honest terminal action runs exactly once and
 *     the guard reports the breach so the caller seals nothing else over it;
 *  2. normal completion -> closing the guard cancels the timer and the
 *     terminal action never fires (a healthy turn is never disturbed).
 *
 * The hot-key resolution is pinned too: the R56 floor (>= 800s per hop) can
 * never be unlocked by a small typed value, and garbage values degrade to the
 * factory caps with a warn, never to "guard off".
 */
class ChatRunDeadlineGuardTest {

    private static CoreGateway gatewayWith(String key, String value) {
        CoreGateway gateway = mock(CoreGateway.class);
        when(gateway.getSysConfig(key)).thenReturn(value);
        return gateway;
    }

    private static LlmTimeoutResolver resolver(CoreGateway gateway) {
        return new LlmTimeoutResolver(gateway, new LlmProperties());
    }

    @Test
    void exceededDeadlineFiresTerminalActionOnceAndMarksBreach() throws Exception {
        AtomicInteger fired = new AtomicInteger();
        ChatRunDeadlineGuard guard = ChatRunDeadlineGuard.arm(Duration.ofMillis(60), fired::incrementAndGet);
        assertFalse(guard.exceeded(), "a fresh guard must not report a breach");
        Thread.sleep(260);
        assertTrue(guard.exceeded(), "the deadline breach must be visible to the run thread");
        assertEquals(1, fired.get(), "the honest terminal action fires exactly once per turn");
        guard.close();
        assertEquals(1, fired.get(), "closing after the breach must not replay the terminal action");
    }

    @Test
    void normalCompletionCancelsTheTimerAndNeverFires() throws Exception {
        AtomicInteger fired = new AtomicInteger();
        ChatRunDeadlineGuard guard = ChatRunDeadlineGuard.arm(Duration.ofMillis(80), fired::incrementAndGet);
        guard.close();
        assertTrue(guard.cancelled(), "the caller sees the guard it cancelled (a completed turn)");
        Thread.sleep(260);
        assertEquals(0, fired.get(), "a completed turn must never receive a deadline breach");
    }

    @Test
    void hopFloorKeepsTheR56MinimumEvenForASmallTypedValue() {
        LlmTimeoutResolver resolver =
                resolver(gatewayWith(LlmTimeoutResolver.CHAT_RUN_HOP_KEY, "30"));
        assertEquals(Duration.ofSeconds(LlmTimeoutResolver.CHAT_RUN_HOP_FLOOR_SECONDS),
                resolver.resolveChatRunHop(),
                "a below-floor hop value clamps to the R56 floor, it never shortens the hop");
    }

    @Test
    void hopValueAboveFloorIsRespectedAndGarbageFallsBackToFactory() {
        assertEquals(Duration.ofSeconds(1200),
                resolver(gatewayWith(LlmTimeoutResolver.CHAT_RUN_HOP_KEY, "1200")).resolveChatRunHop(),
                "an operator-raised hop ceiling is honored as typed");
        assertEquals(Duration.ofSeconds(LlmTimeoutResolver.CHAT_RUN_HOP_FLOOR_SECONDS),
                resolver(gatewayWith(LlmTimeoutResolver.CHAT_RUN_HOP_KEY, "abc")).resolveChatRunHop(),
                "garbage in the box degrades to the factory cap, never to an off guard");
    }

    @Test
    void totalDeadlineRespectsWindowAndClampsOutOfRangeInsteadOfTurningOff() {
        assertEquals(Duration.ofSeconds(LlmTimeoutResolver.CHAT_RUN_DEADLINE_DEFAULT_SECONDS),
                resolver(gatewayWith(LlmTimeoutResolver.CHAT_RUN_DEADLINE_KEY, null)).resolveChatRunTotal(),
                "an absent key keeps the factory total deadline");
        assertEquals(Duration.ofSeconds(LlmTimeoutResolver.CHAT_RUN_DEADLINE_MIN_SECONDS),
                resolver(gatewayWith(LlmTimeoutResolver.CHAT_RUN_DEADLINE_KEY, "5")).resolveChatRunTotal(),
                "a too-small total deadline clamps to the window floor (the cap must stay on)");
        assertEquals(Duration.ofSeconds(LlmTimeoutResolver.CHAT_RUN_DEADLINE_MAX_SECONDS),
                resolver(gatewayWith(LlmTimeoutResolver.CHAT_RUN_DEADLINE_KEY, "999999")).resolveChatRunTotal(),
                "a too-large total deadline clamps to the window ceiling");
    }

    @Test
    void capKeysMatchTheSeededConfigRowsVerbatim() {
        // Guards the key identity itself: the V881 rows are registered under
        // these literals, so a drifted constant (e.g. an editing tool writing
        // back an elided string) must fail here instead of silently falling
        // back to the factory default and making the hot-update door dead.
        assertEquals("ai.chat.run.hop-read-timeout-seconds",
                LlmTimeoutResolver.CHAT_RUN_HOP_KEY);
        assertEquals("ai.chat.run.total-deadline-seconds",
                LlmTimeoutResolver.CHAT_RUN_DEADLINE_KEY);
    }
}
