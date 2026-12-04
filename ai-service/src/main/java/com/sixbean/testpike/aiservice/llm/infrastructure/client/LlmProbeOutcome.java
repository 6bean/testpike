package com.sixbean.testpike.aiservice.llm.infrastructure.client;

/**
 * Raw timings and material of one successful probe exchange; the -1 stage
 * markers mean "this face has no such stage" and become null in the receipt.
 *
 * @param headersMs        elapsed until response headers
 * @param firstByteMs      elapsed until the first streamed delta (-1 = none)
 * @param completeMs       elapsed until the exchange finished
 * @param sample           reply text or vector-shape summary (untruncated here)
 * @param promptTokens     usage reported by the provider
 * @param completionTokens usage reported by the provider
 */
public record LlmProbeOutcome(long headersMs, long firstByteMs, long completeMs,
                              String sample, int promptTokens, int completionTokens) {
}
