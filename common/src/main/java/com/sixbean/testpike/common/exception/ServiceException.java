package com.sixbean.testpike.common.exception;

public class ServiceException extends RuntimeException {

    private final Integer code;
    private final Object[] args;

    /**
     * Stable machine-readable error key (domain.action.shape) surfaced to the
     * client as {@code message_key} so the UI can render the localized
     * sentence while {@code message} stays the readable fallback. Optional:
     * null keeps the legacy two-field error contract untouched.
     */
    private RefusalKey refusalKey;

    /**
     * Retry eligibility carried on the exception itself: a deterministic
     * provider rejection (HTTP 4xx other than 408/429) must fail fast instead
     * of burning the retry budget on the same answer. Default true keeps every
     * existing error on the historical retry path.
     */
    private boolean retryable = true;

    public ServiceException(String message) {
        this(message, null);
    }

    public ServiceException(String message, Integer code) {
        this(message, code, (Object[]) null);
    }

    public ServiceException(String message, Integer code, Object... args) {
        super(message);
        this.code = code;
        this.args = args;
    }

    public ServiceException withMessageKey(String messageKey) {
        this.refusalKey = RefusalKey.of(messageKey);
        return this;
    }

    /**
     * Attach the stable key together with the positional values the locale
     * sentence interpolates ({0}, {1}, ... in order).
     */
    public ServiceException withMessageKey(String messageKey, Object... params) {
        this.refusalKey = RefusalKey.of(messageKey, params);
        return this;
    }

    public String getMessageKey() {
        return refusalKey == null ? null : refusalKey.key();
    }

    public Object[] getParams() {
        return refusalKey == null ? null : refusalKey.params();
    }

    public Integer getCode() {
        return code;
    }

    /** Mark this failure as deterministic (not worth retrying). */
    public ServiceException nonRetryable() {
        this.retryable = false;
        return this;
    }

    public boolean retryable() {
        return retryable;
    }

    public Object[] getArgs() {
        return args;
    }

    
    @Override
    public String getMessage() {
        String raw = super.getMessage();
        if (raw == null || args == null || args.length == 0) {
            return raw;
        }
        try {
            return String.format(raw, args);
        } catch (Exception e) {
            return raw;
        }
    }
}
