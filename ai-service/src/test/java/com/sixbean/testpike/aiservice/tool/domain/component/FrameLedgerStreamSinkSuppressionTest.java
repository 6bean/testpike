package com.sixbean.testpike.aiservice.tool.domain.component;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Suppression bit of the ledger sink: once the whole-turn deadline guard has
 * sealed the ledger, every late write from the still-blocked run thread must
 * become a no-op (delta, reason, trace brackets, injected lines) — otherwise
 * a breached turn appends frames AFTER its honest error terminal and the
 * replayable ledger contradicts what the user was told.
 */
class FrameLedgerStreamSinkSuppressionTest {

    private final CoreGateway gateway = mock(CoreGateway.class);
    private final FrameLedgerStreamSink sink = new FrameLedgerStreamSink(gateway, 9L, 42L);

    @Test
    void everyLateWriteIsDroppedOnceSuppressed() {
        sink.onDelta("early");
        verify(gateway, times(1)).appendChatFrame(9L, 42L, "delta", "early", null);
        assertFalse(sink.suppressed());

        sink.suppress();
        assertTrue(sink.suppressed());

        sink.onDelta("late");
        sink.onReason("late-reason");
        sink.onToolStart("tool.x");
        sink.onToolDone("tool.x", true, "ok");
        sink.onUserInject("inject", 3);
        verify(gateway, never()).appendChatFrame(anyLong(), anyLong(), any(), eq("late"), any());
        verify(gateway, never()).appendChatFrame(anyLong(), anyLong(), eq("reason"),
                any(), any());
        verify(gateway, never()).appendChatFrame(anyLong(), anyLong(), eq("trace"),
                any(), any());
        // The pre-suppression write is the only frame this sink ever landed.
        verify(gateway, times(1)).appendChatFrame(anyLong(), anyLong(), any(), any(), any());
    }
}
