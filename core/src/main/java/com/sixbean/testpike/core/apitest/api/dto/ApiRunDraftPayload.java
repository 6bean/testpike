package com.sixbean.testpike.core.apitest.api.dto;

/**
 * Frozen payload of a drafted api.run_now write (MCP tool-write channel): the saved
 * request to test plus an optional environment choice, with the draft initiator
 * baked in at issuance time.
 */
public record ApiRunDraftPayload(Long requestId, Long envId, Long operatorId) {
}
