package com.sixbean.testpike.core.mcp.api.dto;

import java.util.List;

/**
 * Result of presenting a confirmation reference with a decision (accept or reject).
 * <p>The settlement result never travels as an exception, so it cannot borrow
 * {@code ServiceException.withMessageKey}. It carries the pair instead:
 * {@code message} stays the readable fallback and {@code messageKey} plus
 * {@code params} let the api layer render the headline in the request language
 * (same carrier shape as the mock payload refusals).
 *
 * @param domain     landing domain the grant was bound to (e.g. script.writeback)
 * @param decision   normalized decision word, accept or reject
 * @param landed     true = the drafted write executed; false = rejected, zero writes
 * @param message    human-readable headline safe to relay into the conversation
 * @param messageKey stable dictionary key for the headline, null when unkeyed
 * @param params     positional interpolation values (never null, may be empty)
 */
public record McpConfirmOutcome(String domain, String decision, boolean landed,
                                String message, String messageKey, List<Object> params) {

    /** Keyed headline: the draft was executed as written. */
    public static final String KEY_EXECUTED = "errors.mcp.confirm.executed";

    /** Keyed headline: the draft was rejected and nothing changed. */
    public static final String KEY_REJECTED = "errors.mcp.confirm.rejected";

    public McpConfirmOutcome {
        params = params == null ? List.of() : List.copyOf(params);
    }

    /** Unkeyed outcome, kept for callers that only relay the plain sentence. */
    public McpConfirmOutcome(String domain, String decision, boolean landed, String message) {
        this(domain, decision, landed, message, null, List.of());
    }
}
