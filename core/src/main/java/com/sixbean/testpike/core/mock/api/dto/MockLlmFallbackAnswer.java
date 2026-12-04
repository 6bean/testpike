package com.sixbean.testpike.core.mock.api.dto;

import java.util.List;
import java.util.Map;

/**
 * A-3 LLM fallback answer envelope .
 * <p>{@code served=false} is never dressed up: {@code missReason} carries the
 * plain-word explanation the traffic plane may surface in its 404 trace, and
 * a cache hit reports {@code cacheHit=true} with {@code tokensSpent=0} — the
 * honesty invariant of the whole cache table is that reads re-pay nothing.
 * <p>{@code missReasonKey} plus {@code missReasonParams} mirror the same
 * explanation as a stable dictionary key and its positional values, so the
 * api layer renders it in the caller's language; both stay null when the
 * plain sentence is the only form available.
 *
 * @param served whether an answer stands behind this envelope
 * @param cacheHit whether the answer came from the generated-answer cache
 * @param status HTTP status of the cached generation (0 when unserved)
 * @param headers response headers recorded with the generation
 * @param body generated response body as text (null when unserved)
 * @param tokensSpent token cost paid for THIS request (cache reads pay zero)
 * @param missReason plain words for why nothing was served (null when served)
 * @param cacheKey fingerprint key looked up (echoed so writers and readers
 * can prove they speak the same scheme)
 * @param missReasonKey dictionary key mirroring the miss sentence (null when served)
 * @param missReasonParams positional values the keyed sentence interpolates
 */
public record MockLlmFallbackAnswer(
        boolean served,
        boolean cacheHit,
        int status,
        Map<String, String> headers,
        String body,
        int tokensSpent,
        String missReason,
        String cacheKey,
        String missReasonKey,
        List<Object> missReasonParams) {

    /** Honest miss with an explanation — the only unserved shape allowed. */
    public static MockLlmFallbackAnswer miss(String cacheKey, String reason) {
        return new MockLlmFallbackAnswer(false, false, 0, Map.of(), null, 0, reason, cacheKey,
                null, null);
    }

    /** Honest miss carrying both the plain sentence and its dictionary key. */
    public static MockLlmFallbackAnswer miss(String cacheKey, MockRefusalReason reason) {
        return new MockLlmFallbackAnswer(false, false, 0, Map.of(), null, 0,
                reason.message(), cacheKey, reason.messageKey(), reason.params());
    }
}
