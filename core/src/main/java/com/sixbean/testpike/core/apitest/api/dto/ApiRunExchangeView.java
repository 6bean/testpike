package com.sixbean.testpike.core.apitest.api.dto;

/**
 * Exchange detail of one API run, read back from the step-1 protocol snapshot
 * the executor already records. Field set is the single contract shared by the
 * run console's detail panel and the upcoming "what will be sent" preview:
 * request (method, final url, headers, body), response (status, url, headers,
 * body), the assertion rows, a truncation flag and the original payload size.
 *
 * <p>Payloads are returned as the stored JSON text, already passed through the
 * write-time sanitizer; sensitive header values are therefore masked and must
 * never be unmasked here.
 */
public record ApiRunExchangeView(long taskId,
                                 String request,
                                 String response,
                                 String assertions,
                                 boolean truncated,
                                 long rawBytes) {
}
