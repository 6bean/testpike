package com.sixbean.testpike.aiservice.llm.api.dto;

/**
 * Receipt of one draft-config probe of the config-test face. Exactly one of the two halves is
 * filled: the success half carries the reply sample, usage and stage timings;
 * the failure half carries an error token the front-end maps to a localized
 * fix hint (R63 three-element guidance, W6: no internal wording here).
 *
 * @param ok               whether the provider answered the probe call
 * @param errorType        machine token: connect_refused / timeout / auth_failed / account_blocked /
 *                         model_not_found / rate_limited / provider_error /
 *                         invalid_config / dim_mismatch; null when ok
 * @param errorDetail      provider-side reason (status kept in the text);
 *                         never contains credentials
 * @param headersMs        elapsed until response headers (connect + first hop);
 *                         null when the call never got that far
 * @param firstByteMs      elapsed until the first streamed delta; null when the
 *                         face has no delta stage (embeddings) or the call failed
 * @param completeMs       elapsed until the call finished; null when it never did
 * @param sample           truncated reply sample or vector-shape summary; null on failure
 * @param promptTokens     usage reported by the provider (0 = none reported)
 * @param completionTokens usage reported by the provider (0 for embeddings)
 */
public record LlmProbeResult(boolean ok, String errorType, String errorDetail,
                             Long headersMs, Long firstByteMs, Long completeMs,
                             String sample, int promptTokens, int completionTokens) {

    public static LlmProbeResult refused(String errorType, String detail) {
        return new LlmProbeResult(false, errorType, detail, null, null, null, null, 0, 0);
    }
}
