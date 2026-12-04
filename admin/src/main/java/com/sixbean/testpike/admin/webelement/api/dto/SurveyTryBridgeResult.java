package com.sixbean.testpike.admin.webelement.api.dto;

/**
 * Bridge mirror of the core pre-dispatch test acknowledgement (field names
 * follow the core record verbatim). {@code runToken} addresses the process
 * window the console follows; {@code projectId} is consumed only by the
 * membership gate before the answer reaches the browser.
 */
public record SurveyTryBridgeResult(String runToken, Long projectId, String method, String url) {
}
