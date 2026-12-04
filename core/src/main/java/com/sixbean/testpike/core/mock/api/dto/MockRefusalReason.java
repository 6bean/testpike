package com.sixbean.testpike.core.mock.api.dto;

import java.util.List;

/**
 * A refusal sentence carried both as plain words and as a stable dictionary
 * key with positional values.
 * <p>Payload refusals (honest-miss answers, refused stores) never travel as
 * exceptions, so they cannot borrow {@code ServiceException.withMessageKey}.
 * They carry the pair instead: {@code message} stays the readable fallback,
 * {@code messageKey} lets the api layer render the sentence in the caller's
 * language, and {@code params} fills the {@code {0}}, {@code {1}} placeholders
 * in order.
 *
 * @param message plain-word sentence (fallback when the dictionary lacks the key)
 * @param messageKey stable dictionary key shaped domain.action.shape
 * @param params positional interpolation values (never null, may be empty)
 */
public record MockRefusalReason(String message, String messageKey, List<Object> params) {

    public MockRefusalReason {
        params = params == null ? List.of() : List.copyOf(params);
    }

    /** Keyed reason without interpolation values. */
    public MockRefusalReason(String message, String messageKey) {
        this(message, messageKey, List.of());
    }
}
