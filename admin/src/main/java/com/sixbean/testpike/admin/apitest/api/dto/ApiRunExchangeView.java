package com.sixbean.testpike.admin.apitest.api.dto;

/**
 * Admin mirror of one run's recorded request/response exchange, read back from
 * the step-1 protocol snapshot the executor stores. The field set stays
 * identical to the core read model — this is the contract shared by the run
 * console's detail drawer and the "what will be sent" preview, so a rename on
 * either side fails at compile time instead of silently dropping values.
 *
 * <p>Payloads arrive as stored JSON text already passed through the write-time
 * sanitizer; sensitive header values are masked and must never be unmasked in
 * this layer.
 */
public record ApiRunExchangeView(long taskId,
                                 String request,
                                 String response,
                                 String assertions,
                                 boolean truncated,
                                 long rawBytes) {
}
