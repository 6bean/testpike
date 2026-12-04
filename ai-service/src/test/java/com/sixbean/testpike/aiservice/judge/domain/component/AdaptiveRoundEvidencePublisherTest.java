package com.sixbean.testpike.aiservice.judge.domain.component;

import com.sixbean.testpike.aiservice.gen.domain.component.AdaptiveRoundEvent;
import com.sixbean.testpike.aiservice.gen.domain.component.AdaptiveRoundOutcome;
import com.sixbean.testpike.aiservice.gen.domain.component.AdaptiveRoundStopReason;
import com.sixbean.testpike.aiservice.judge.infrastructure.remote.JudgeCoreGateway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * Contract of the eval-set evidence door for adaptive rounds: exactly one
 * conversation sample per batch, carrying the full turn transcript, and no
 * publication at all when the batch produced no usable turn.
 */
class AdaptiveRoundEvidencePublisherTest {

    private JudgeCoreGateway core;

    private AdaptiveRoundEvidencePublisher publisher;

    @BeforeEach
    void setUp() {
        core = mock(JudgeCoreGateway.class);
        publisher = new AdaptiveRoundEvidencePublisher(core);
    }

    @Test
    void publishesOneConversationSampleCarryingTheTurnTranscript() {
        AdaptiveRoundOutcome outcome = new AdaptiveRoundOutcome(AdaptiveRoundStopReason.FLAT, 1,
                List.of(new AdaptiveRoundEvent(1, "list the first page", "200 with three rows",
                                "SUCCESS", 2, List.of("page size boundary")),
                        new AdaptiveRoundEvent(2, "ask for a page beyond the end",
                                "empty page with an honest hint", "BUSINESS_REJECT", 2,
                                List.of("page size boundary"))));

        assertTrue(publisher.publish(42L, outcome,
                "page returns rows or an honest empty page"));

        ArgumentCaptor<List<Map<String, Object>>> captor = ArgumentCaptor.forClass(List.class);
        verify(core).publishSamples(eq(AdaptiveRoundEvidencePublisher.SET_NAME), captor.capture(),
                isNull());
        List<Map<String, Object>> samples = captor.getValue();
        assertEquals(1, samples.size());
        Map<String, Object> row = samples.get(0);
        assertEquals(outcome.transcript(), row.get("input"));
        assertEquals("page returns rows or an honest empty page", row.get("expected"));
        assertEquals(AdaptiveRoundEvidencePublisher.SOURCE, row.get("source"));
        assertEquals("adaptive-round:42", row.get("genBatch"));
        assertEquals(0, row.get("sensitive"));
        assertEquals(List.of(), row.get("referenceDocs"));
    }

    @Test
    void skipsPublicationWhenNoRoundRan() {
        AdaptiveRoundOutcome outcome = new AdaptiveRoundOutcome(
                AdaptiveRoundStopReason.BUDGET_EXHAUSTED, 0, List.of());

        assertFalse(publisher.publish(42L, outcome, "criteria"));

        verify(core, never()).publishSamples(anyString(), any(), any());
    }

    @Test
    void refusesToPublishWhenEveryTurnCameOutBlank() {
        AdaptiveRoundOutcome outcome = new AdaptiveRoundOutcome(AdaptiveRoundStopReason.MAX_ROUNDS,
                0, List.of(new AdaptiveRoundEvent(1, "  ", "  ", "SUCCESS", 0, List.of())));

        assertFalse(publisher.publish(42L, outcome, "criteria"));

        verify(core, never()).publishSamples(anyString(), any(), any());
    }
}
