package com.sixbean.testpike.aiservice.llm.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Drift guard between the two embedding availability refusals and the
 * consumer that classifies them as an expected installation state.
 *
 * The classification is a text match, so a reworded producer sentence without
 * a matching mark silently turns a one-time notice back into a per-turn
 * warning. Both branches of the match list get a hit case here, plus the
 * negative control that keeps a genuine fault classified as a fault.
 */
class EmbeddingAvailabilityRefusalsTest {

    @Test
    void mockModeSentenceIsRecognisedAsConfiguredState() {
        assertTrue(EmbeddingAvailabilityRefusals.isConfigState(EmbeddingAvailabilityRefusals.MOCK_MODE),
                "the shipped mock-mode sentence must stay recognised by the grounding fold");
    }

    @Test
    void noProviderSentenceIsRecognisedAsConfiguredState() {
        assertTrue(EmbeddingAvailabilityRefusals.isConfigState(EmbeddingAvailabilityRefusals.NO_PROVIDER),
                "the shipped no-provider sentence must stay recognised by the grounding fold");
    }

    @Test
    void providerModelNotFoundReplyIsRecognisedAsConfiguredState() {
        assertTrue(EmbeddingAvailabilityRefusals.isConfigState(
                        "AI provider call failed: Model not exist. (HTTP 404)"),
                "a model missing on the endpoint is deterministic configuration state, not a transient fault");
    }

    @Test
    void genuineFaultStaysAFault() {
        assertFalse(EmbeddingAvailabilityRefusals.isConfigState(
                "Embedding endpoint refused the connection (503 from gateway)"));
        assertFalse(EmbeddingAvailabilityRefusals.isConfigState(null));
        assertFalse(EmbeddingAvailabilityRefusals.isConfigState(""));
    }

    @Test
    void refusalsCarryTheProviderErrorCodeAndALocaleKey() {
        ServiceException mock = EmbeddingAvailabilityRefusals.mockMode();
        assertEquals(BizErrorCode.AI_PROVIDER_ERROR, mock.getCode());
        assertEquals(EmbeddingAvailabilityRefusals.KEY_MOCK_MODE, mock.getMessageKey());
        assertNotNull(mock.getMessage());

        ServiceException none = EmbeddingAvailabilityRefusals.noProvider();
        assertEquals(BizErrorCode.AI_PROVIDER_ERROR, none.getCode());
        assertEquals(EmbeddingAvailabilityRefusals.KEY_NO_PROVIDER, none.getMessageKey());
    }

    @Test
    void sentencesNameTheFixDoorAndTheTouchedConfigKeys() {
        assertTrue(EmbeddingAvailabilityRefusals.MOCK_MODE.contains("llm.mock-enabled"),
                "the refusal must name the switch the operator has to flip");
        assertTrue(EmbeddingAvailabilityRefusals.MOCK_MODE.contains("runs in mock mode"));
        assertTrue(EmbeddingAvailabilityRefusals.NO_PROVIDER.contains("llm.embedding.base-url"),
                "the refusal must name the alternative configuration key");
    }
}
