package com.sixbean.testpike.admin.webelement.api.dto;

/**
 * Bridge mirror of the core answer that filed one locate-test run (field names
 * follow the core record verbatim — the wire contract, never an invented
 * alias). {@code projectId} is resolved server-side from the element row and
 * consumed only by the manage gate before the answer reaches the browser;
 * {@code runToken} names the process tail the dialog follows to watch the
 * per-anchor outcome.
 */
public record LocateRunBridgeResult(Long projectId, long elementId, long execTaskId, String runToken,
                                    String pageUrl, int anchorsTried, int anchorsDropped) {
}
