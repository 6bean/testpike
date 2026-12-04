package com.sixbean.testpike.core.apitest.api.dto;

/**
 * Draft run input: dispatch the editor's current form content without writing the
 * request definition first.
 *
 * @param requestId the request being edited (the run keeps this anchor so the
 *                  per-request history still lists it; the definition row itself is
 *                  never rewritten)
 * @param envId     environment to run against (null = honest "not dispatched" row)
 * @param draftJson editor payload as JSON: method / urlPath / headers / body /
 *                  auth / assertions / precondition / loop / protocol / contractEndpointKey
 */
public record DraftRunCreateInput(Long requestId, Long envId, String draftJson) {
}
