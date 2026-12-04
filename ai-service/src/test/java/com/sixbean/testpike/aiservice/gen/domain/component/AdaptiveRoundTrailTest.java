package com.sixbean.testpike.aiservice.gen.domain.component;

import com.sixbean.testpike.aiservice.taskstream.domain.component.TaskProcessEventStore;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * The adaptive trail lands every frame through the shared event door with the
 * reader's exact keys, names the terminal reason on the closing frame, and
 * stays a no-op when the door is absent (legacy wiring).
 */
class AdaptiveRoundTrailTest {

    private static final long TASK_ID = 901L;

    @Test
    void framesLandThroughTheSharedDoorWithReaderKeys() {
        // The reader door of the AI generate page reads the frozen steps-gen
        // face; adaptive frames must land on that same kind (one reader, no
        // second mapping), otherwise the tail can never replay them.
        assertEquals("steps-gen", AdaptiveRoundTrail.JOB_KIND,
                "adaptive frames ride the reader's job kind");
        TaskProcessEventStore store = mock(TaskProcessEventStore.class);
        AdaptiveRoundTrail trail = new AdaptiveRoundTrail(store);
        AdaptiveRoundOutcome outcome = new AdaptiveRoundOutcome(
                AdaptiveRoundStopReason.FLAT, 1,
                List.of(new AdaptiveRoundEvent(1, "proposal-1", "answer-1", "success", 2,
                        List.of("order_list"))));

        trail.batchOpened(TASK_ID, "api", 3);
        trail.roundLanded(TASK_ID, outcome.events().get(0));
        trail.batchClosed(TASK_ID, outcome);

        ArgumentCaptor<String> summary = ArgumentCaptor.forClass(String.class);
        verify(store, times(3)).record(eq(AdaptiveRoundTrail.JOB_KIND),
                eq(String.valueOf(TASK_ID)), eq(String.valueOf(TASK_ID)), eq("step"),
                summary.capture(), any());
        assertTrue(summary.getAllValues().get(0).contains("target=api"));
        assertTrue(summary.getAllValues().get(1).contains("covered=2"));
        assertTrue(summary.getAllValues().get(2).contains("reason=FLAT"));
    }

    @Test
    void absentDoorIsASilentNoOp() {
        AdaptiveRoundTrail trail = new AdaptiveRoundTrail(null);
        trail.batchOpened(TASK_ID, "api", 3);
        trail.roundLanded(TASK_ID, new AdaptiveRoundEvent(1, "p", "a", "success", 0, List.of()));
        trail.batchClosed(TASK_ID, new AdaptiveRoundOutcome(AdaptiveRoundStopReason.MAX_ROUNDS, 0,
                List.of()));
        assertEquals(0, 0, "no-door wiring must not throw");
    }
}
