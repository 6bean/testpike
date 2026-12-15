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
    /** Vendor account posture refusal: overdue balance, suspended, service
     *  not activated. Distinct from AUTH_FAILED (wrong credential in hand):
     *  re-entering the key never fixes this class, only the vendor console does. */
    public static final String ACCOUNT_BLOCKED = "account_blocked";
    public static final String MODEL_NOT_FOUND = "model_not_found";
    public static final String RATE_LIMITED = "rate_limited";
    public static final String PROVIDER_ERROR = "provider_error";
    public static final String INVALID_CONFIG = "invalid_config";
    /** Embedding face: the width the provider returned differs from the width the
     *  draft declares. The production chain sends the declared width and the ingest
     *  guard rejects the other shape, so a green trial with a foreign width would be
     *  a false pass — it fails the trial instead, naming both numbers. */
    public static final String DIM_MISMATCH = "dim_mismatch";

    /**
     * Body signatures the providers use for account-posture refusals inside
     * otherwise-generic 4xx codes (Aliyun DashScope wraps overdue-payment in
     * HTTP 400; the status alone would misroute the operator to Base URL
     * checks). Matched case-insensitively against the extracted provider
     * error text.
     */
    private static final java.util.regex.Pattern ACCOUNT_SIGNATURE =
            java.util.regex.Pattern.compile(
                    "(?i)(overdue|arrear|good standing|account.{0,40}(disabled|suspended|blocked)"
                    + "|insufficient (balance|credit)|billing|activation.{0,30}(required|failed)"
                    + "|service not (activated|enabled))");
    /** Credential-in-hand signatures inside 400 bodies (LiteLLM auth_error,
     *  "invalid api key", "no api key passed in"). */
    private static final java.util.regex.Pattern CREDENTIAL_SIGNATURE =
            java.util.regex.Pattern.compile(
                    "(?i)(invalid api[ -]?key|no api key|api key (expired|invalid)"
                    + "|incorrect api key|authentication error)");

    private final String errorType;

    public LlmProbeFailureException(String errorType, String detail) {
        super(detail);
        this.errorType = errorType;
    }

    public String errorType() {
        return errorType;
    }

    /**
     * Classification: provider error-body signatures win over the bare HTTP
     * status (a 400 carrying "overdue ... good standing" is the account class,
     * a 400 carrying "invalid api key" is the credential class); the status
     * taxonomy (401/403 credential, 404 model, 429 throttle) applies only
     * when the body names nothing sharper.
     */
    static LlmProbeFailureException forStatus(int status, String detail) {
        String body = detail == null ? "" : detail;
        String type;
        if (ACCOUNT_SIGNATURE.matcher(body).find()) {
            type = ACCOUNT_BLOCKED;
        } else if (CREDENTIAL_SIGNATURE.matcher(body).find() || status == 401 || status == 403) {
            type = AUTH_FAILED;
        } else {
            type = switch (status) {
                case 404 -> MODEL_NOT_FOUND;
                case 429 -> RATE_LIMITED;
                default -> PROVIDER_ERROR;
            };
        }
        return new LlmProbeFailureException(type, body);
    }

    /** Transport classification: timeout cause shapes vs outright unreachability. */
    static LlmProbeFailureException forIo(boolean timeoutShaped, String detail) {
        return new LlmProbeFailureException(
                timeoutShaped ? TIMEOUT : CONNECT_REFUSED, detail);
    }
}
