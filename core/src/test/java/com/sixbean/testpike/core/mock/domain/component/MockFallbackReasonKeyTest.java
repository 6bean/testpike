package com.sixbean.testpike.core.mock.domain.component;

import com.sixbean.testpike.core.mock.api.dto.MockLlmFallbackAnswer;
import com.sixbean.testpike.core.mock.api.dto.MockLlmFallbackStoreResult;
import com.sixbean.testpike.core.mock.api.dto.MockRefusalReason;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Payload refusals travel on the answer/store envelopes instead of exceptions,
 * so their dictionary key must ride the envelope itself. These assertions pin
 * every fallback refusal's key and positional values, plus both envelope
 * factories, so a key rename or a lost param set fails here rather than
 * surfacing as untranslated text on the traffic plane.
 */
class MockFallbackReasonKeyTest {

    @Test
    void everyFallbackRefusalCarriesItsStableKeyAndParams() {
        MockRefusalReason budgetZero = MockRuntimeRefusals.fallbackBudgetZero("ai.mock.llm-budget");
        assertEquals("mock.runtime.fallback_budget_zero", budgetZero.messageKey());
        assertEquals(List.of("ai.mock.llm-budget"), budgetZero.params());
        assertNotNull(budgetZero.message(), "the plain sentence stays the fallback");

        MockRefusalReason unparsable = MockRuntimeRefusals.fallbackCacheRowUnparsable();
        assertEquals("mock.runtime.fallback_cache_unparsable", unparsable.messageKey());
        assertTrue(unparsable.params().isEmpty());

        MockRefusalReason overBudget = MockRuntimeRefusals.fallbackOverBudget(
                501L, 500, "ai.mock.llm-budget");
        assertEquals("mock.runtime.fallback_over_budget", overBudget.messageKey());
        assertEquals(List.of(501L, 500, "ai.mock.llm-budget"), overBudget.params());

        MockRefusalReason noRoute = MockRuntimeRefusals.fallbackNoProjectRoute();
        assertEquals("mock.runtime.fallback_no_project_route", noRoute.messageKey());

        MockRefusalReason channelDown = MockRuntimeRefusals.fallbackChannelUnavailable(
                "IllegalStateException");
        assertEquals("mock.runtime.fallback_channel_unavailable", channelDown.messageKey());
        assertEquals(List.of("IllegalStateException"), channelDown.params());

        MockRefusalReason incomplete = MockRuntimeRefusals.fallbackArtifactIncomplete();
        assertEquals("mock.runtime.fallback_artifact_incomplete", incomplete.messageKey());
    }

    @Test
    void missAndRefusedEnvelopesMirrorTheKeyedReason() {
        MockRefusalReason reason = MockRuntimeRefusals.fallbackOverBudget(9L, 5, "k.key");

        MockLlmFallbackAnswer miss = MockLlmFallbackAnswer.miss("cache-key", reason);
        assertEquals(false, miss.served());
        assertEquals(reason.message(), miss.missReason());
        assertEquals(reason.messageKey(), miss.missReasonKey());
        assertEquals(reason.params(), miss.missReasonParams());

        MockLlmFallbackStoreResult refused = MockLlmFallbackStoreResult.refused("cache-key", reason);
        assertEquals(false, refused.stored());
        assertEquals(reason.message(), refused.reason());
        assertEquals(reason.messageKey(), refused.reasonKey());
        assertEquals(reason.params(), refused.reasonParams());
    }

    @Test
    void servedShapesKeepBothKeyedFieldsEmpty() {
        MockLlmFallbackAnswer served = new MockLlmFallbackAnswer(true, true, 200,
                java.util.Map.of(), "{}", 0, null, "cache-key", null, null);
        assertNull(served.missReasonKey());
        assertNull(served.missReasonParams());

        MockLlmFallbackStoreResult stored = new MockLlmFallbackStoreResult(true, "cache-key",
                null, null, null, null);
        assertNull(stored.reasonKey());
        assertNull(stored.reasonParams());
    }
}
