package com.sixbean.testpike.core.perf.api.dto;

/**
 * Frozen payload of a drafted perf.run_start write (MCP tool-write channel): the
 * scenario to launch plus the optional launch-time environment override, with the
 * draft initiator baked in at issuance time. The load gate itself decides at landing
 * whether the run starts directly or waits for a human approval — the channel never
 * bypasses that door.
 */
public record PerfRunStartDraftPayload(Long projectId, Long scenarioId, Long envId,
                                       Long operatorId) {
}
