package com.sixbean.testpike.core.document.api.dto;

/**
 * Internal image parse-result write-back body. The generation token paired
 * with the document id gates idempotency: only the run whose token still owns
 * the row may land its outcome.
 */
public record ImageParseResultRequest(String parseToken, boolean success,
                                      String markdown, String errorMsg,
                                      String sourceType) {

    /** Four-arg shape kept for writers that carry no provenance yet. */
    public ImageParseResultRequest(String parseToken, boolean success,
                                   String markdown, String errorMsg) {
        this(parseToken, success, markdown, errorMsg, null);
    }
}
