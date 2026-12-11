package com.sixbean.testpike.core.apitest.api.dto;

/**
 * Frozen payload of a drafted api.run_rejudge write (MCP tool-write channel): the
 * finished run to re-judge offline plus optional assertion rows (absent = stored
 * rules), with the draft initiator baked in at issuance time.
 */
public record ApiRejudgeDraftPayload(Long runId, String assertionsJson, Long operatorId) {
}
