package com.sixbean.testpike.core.apitest.api.dto;

/**
 * Frozen payload of a drafted api.request_save write (MCP tool-write channel). The
 * draft door assembles it once with the initiator baked in; the landing handler
 * re-reads it verbatim and replays exactly this shape through the single request
 * create service, so no field can drift between promise and write.
 */
public record ApiRequestDraftPayload(Long collectionId, String name, String method,
                                     String urlPath, String headersJson, String bodyText,
                                     String authJson, String assertionsJson,
                                     String preconditionJson, String loopJson,
                                     String protocol, Long operatorId) {
}
