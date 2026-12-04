package com.sixbean.testpike.aiservice.llm.infrastructure.client;

/**
 * Typed probe failure for the config-test face. Classification lives in
 * the client (the taxonomy's shared home): callers read {@link #errorType()}
 * instead of parsing exception text, so a provider wording change can never
 * silently re-map a verdict. Detail strings are receipt material for the
 * user — they carry the provider hint and the HTTP status, never the key.
 */
public class LlmProbeFailureException extends RuntimeException {

    public static final String CONNECT_REFUSED = "connect_refused";
    public static final String TIMEOUT = "timeout";
    public static final String AUTH_FAILED = "auth_failed";
    public static final String MODEL_NOT_FOUND = "model_not_found";
    public static final String RATE_LIMITED = "rate_limited";
    public static final String PROVIDER_ERROR = "provider_error";
    public static final String INVALID_CONFIG = "invalid_config";

    private final String errorType;

    public LlmProbeFailureException(String errorType, String detail) {
        super(detail);
        this.errorType = errorType;
    }

    public String errorType() {
        return errorType;
    }

    /** HTTP-status classification (401/403 credential, 404 model, 429 throttle). */
    static LlmProbeFailureException forStatus(int status, String detail) {
        String type = switch (status) {
            case 401, 403 -> AUTH_FAILED;
            case 404 -> MODEL_NOT_FOUND;
            case 429 -> RATE_LIMITED;
            default -> PROVIDER_ERROR;
        };
        return new LlmProbeFailureException(type, detail);
    }

    /** Transport classification: timeout cause shapes vs outright unreachability. */
    static LlmProbeFailureException forIo(boolean timeoutShaped, String detail) {
        return new LlmProbeFailureException(
                timeoutShaped ? TIMEOUT : CONNECT_REFUSED, detail);
    }
}
