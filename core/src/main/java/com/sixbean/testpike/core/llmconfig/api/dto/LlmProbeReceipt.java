package com.sixbean.testpike.core.llmconfig.api.dto;

/**
 * Core-side mirror of the ai-service probe receipt (draft-config trial run). Field names and
 * the errorType token set are byte-aligned with the ai-service record —
 * one contract, two modules, no second vocabulary. The draft key never
 * appears in any field; errorDetail is provider-side text with the status
 * kept in the prose and no credentials.
 *
 * @param ok               whether the provider answered the probe call
 * @param errorType        connect_refused / timeout / auth_failed / account_blocked / model_not_found /
 *                         rate_limited / provider_error / invalid_config / dim_mismatch; null when ok
 * @param errorDetail      provider-side reason text; never contains credentials
 * @param headersMs        elapsed until response headers; null when absent
 * @param firstByteMs      elapsed until the first streamed delta; null when absent
 * @param completeMs       elapsed until the call finished; null when it never did
 * @param sample           truncated reply sample or vector-shape summary
 * @param promptTokens     usage reported by the provider
 * @param completionTokens usage reported by the provider
 */
public record LlmProbeReceipt(boolean ok, String errorType, String errorDetail,
                              Long headersMs, Long firstByteMs, Long completeMs,
                              String sample, int promptTokens, int completionTokens) {
}
