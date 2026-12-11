package com.sixbean.testpike.api.mcp.infrastructure.remote;

/**
 * Contract mirror of core's runtime tool definition (03 GET /internal/mcp-tools/definitions;
 * field names aligned one by one with core {@code McpToolRuntimeDefinitionView} - the api module
 * must not depend on the core module, same basis as {@code McpPassThroughRemoteTool}).
 *
 * @param capabilityKey      stable tool name the agent channel addresses
 * @param description        prose handed to the agent in tools/list
 * @param inputSchemaJson    declared request schema, JSON text
 * @param writeTool          true when the bound endpoint changes data
 * @param requiredScope      token scope that must be granted to see or call the tool
 * @param confirmMode        none / draft / confirm: how a write settles before landing
 * @param idempotentRequired true when a write call must carry an idempotency key
 */
public record McpToolDefinitionRemote(String capabilityKey, String description,
                                      String inputSchemaJson, boolean writeTool,
                                      String requiredScope, String confirmMode,
                                      boolean idempotentRequired) {
}
