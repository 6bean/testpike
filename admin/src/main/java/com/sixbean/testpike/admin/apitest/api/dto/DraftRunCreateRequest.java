package com.sixbean.testpike.admin.apitest.api.dto;


/**
 * Draft run request from the API test page: dispatch the editor's current form
 * content without saving the request definition first.
 *
 * @param requestId the request being edited (history anchor; definition untouched)
 * @param envId     chosen environment, null = honest "not dispatched" record
 * @param draftJson current form content (method / urlPath / headers / body /
 *                  auth / assertions / precondition / loop / protocol)
 */
public record DraftRunCreateRequest(Long requestId, Long envId, String draftJson) {
}
