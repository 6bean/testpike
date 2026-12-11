package com.sixbean.testpike.core.apitest.api.dto;

/**
 * Frozen payload of a drafted api.runset_closure_run write (MCP tool-write channel):
 * the whole dependency-closure launch shape mirroring the page door's input, with the
 * draft initiator baked in at issuance time.
 */
public record ApiClosureRunDraftPayload(Long collectionId, Long envId, String name,
                                        String interruptionMode, Long requestId,
                                        Long operatorId) {
}
