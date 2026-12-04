package com.sixbean.testpike.aiservice.trace.infrastructure.remote;

/**
 * One bounded process-record preview returned by the core trace search door.
 *
 * @param source    {@code exec} or {@code chat}
 * @param refId     row id in its own table
 * @param parentId  owning task id (exec) or session id (chat)
 * @param reference stable citation such as {@code exec-task:41:step:3}
 * @param label     human readable pointer
 * @param preview   first characters of the matched body (core caps the length)
 * @param anchor    page path that reaches the record on screen
 * @param createdAt row timestamp
 */
public record TraceSearchHitView(String source, long refId, long parentId, String reference,
                                 String label, String preview, String anchor, String createdAt) {
}
