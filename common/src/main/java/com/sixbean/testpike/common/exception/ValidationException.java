package com.sixbean.testpike.common.exception;

public class ValidationException extends RuntimeException {

    /**
     * Stable machine-readable error key (domain.action.shape) surfaced to the
     * client as {@code message_key} so the UI can render the localized
     * sentence while {@code message} stays the readable fallback. Optional:
     * null keeps the legacy single-field contract untouched.
     */
    private RefusalKey refusalKey;

    public ValidationException(String message) {
        super(message);
    }

    public ValidationException withMessageKey(String messageKey) {
        this.refusalKey = RefusalKey.of(messageKey);
        return this;
    }

    /**
     * Attach the stable key together with the positional values the locale
     * sentence interpolates ({0}, {1}, ... in order).
     */
    public ValidationException withMessageKey(String messageKey, Object... params) {
        this.refusalKey = RefusalKey.of(messageKey, params);
        return this;
    }

    /**
     * The keyed-refusal transport shared with the other exception families;
     * null for the legacy message-only refusal.
     */
    public RefusalKey refusalKey() {
        return refusalKey;
    }
}
