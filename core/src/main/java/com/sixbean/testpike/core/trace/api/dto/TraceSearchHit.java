package com.sixbean.testpike.core.trace.api.dto;

/**
 * One bounded preview row of a process record. The preview is deliberately
 * short (first 400 characters): full bodies stay behind the reference and the
 * page anchor so the dialog never has to render a raw protocol dump inline.
 *
 * @param source    {@code exec} or {@code chat}
 * @param refId     row id in its own table
 * @param parentId  owning task id (exec) or session id (chat)
 * @param reference stable citation such as {@code exec-task:41:step:3}
 * @param label     human readable pointer shown to the model
 * @param preview   first {@code 400} characters of the matched body
 * @param anchor    page path that reaches the record on screen
 * @param createdAt row timestamp (ISO local date-time)
 */
public record TraceSearchHit(String source, long refId, long parentId, String reference,
                             String label, String preview, String anchor, String createdAt) {
}
