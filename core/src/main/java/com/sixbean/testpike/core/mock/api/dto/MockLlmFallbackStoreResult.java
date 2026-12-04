package com.sixbean.testpike.core.mock.api.dto;

import java.util.List;

/**
 * A-3 cache write outcome .
 * <p>{@code stored=false} is never silent: {@code reason} says in plain words
 * why nothing was written (budget overrun, blank body, space gone), mirroring
 * the read side's honest-miss posture. The cacheKey echoes the fingerprint so
 * the generation leg can pin its cassette against the exact row it produced.
 * <p>{@code reasonKey} plus {@code reasonParams} mirror the refusal as a
 * stable dictionary key and its positional values so the api layer can render
 * it in the caller's language; both stay null when nothing was refused.
 *
 * @param stored whether a cache row now stands behind this key
 * @param cacheKey fingerprint key written (or refused) — same scheme as reads
 * @param reason plain words when nothing was stored (null when stored)
 * @param expiresAt freshness horizon stamped on the row (null when unserved)
 * @param reasonKey dictionary key mirroring the refusal sentence (null when stored)
 * @param reasonParams positional values the keyed sentence interpolates
 */
public record MockLlmFallbackStoreResult(
        boolean stored,
        String cacheKey,
        String reason,
        java.time.LocalDateTime expiresAt,
        String reasonKey,
        List<Object> reasonParams) {

    /** Honest refusal — the only unserved shape allowed on the write side. */
    public static MockLlmFallbackStoreResult refused(String cacheKey, String reason) {
        return new MockLlmFallbackStoreResult(false, cacheKey, reason, null, null, null);
    }

    /** Honest refusal carrying both the plain sentence and its dictionary key. */
    public static MockLlmFallbackStoreResult refused(String cacheKey, MockRefusalReason reason) {
        return new MockLlmFallbackStoreResult(false, cacheKey, reason.message(), null,
                reason.messageKey(), reason.params());
    }
}
