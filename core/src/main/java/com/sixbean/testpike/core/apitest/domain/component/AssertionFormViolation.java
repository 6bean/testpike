package com.sixbean.testpike.core.apitest.domain.component;

/**
 * Row-check verdict of the assertion form gate: the legacy human-readable
 * message (kept byte-identical for every existing caller) plus an optional
 * stable localization key with positional params. Rows rejected before any
 * keyed vocabulary exists carry a null key and render the message verbatim.
 */
public record AssertionFormViolation(String messageKey, String message, Object[] params) {

    /** Wrap a legacy plain message (no localization key attached). */
    public static AssertionFormViolation ofPlain(String message) {
        return message == null ? null : new AssertionFormViolation(null, message, null);
    }

    /** Keyed rejection: the UI resolves messageKey against its locale errors
     *  namespace and interpolates params; message stays the English fallback. */
    public static AssertionFormViolation of(String messageKey, String message, Object... params) {
        return new AssertionFormViolation(messageKey, message, params);
    }
}
