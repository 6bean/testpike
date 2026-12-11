package com.sixbean.testpike.core.mcp.api.dto;

/**
 * One tool as the external MCP face renders it on the wire.
 *
 * <p>Every field comes from the tool row (description, request schema, endpoint) joined with the
 * capability row that grants it (scope, confirmation mode, idempotency requirement). The wire text
 * therefore has a single home an operator can edit, instead of a second copy compiled into the api
 * module.
 *
 * @param capabilityKey      stable tool name the agent channel addresses
 * @param description        prose handed to the agent in tools/list
 * @param inputSchemaJson    declared request schema, JSON text
 * @param writeTool          true when the bound endpoint changes data
 * @param requiredScope      token scope that must be granted to see or call the tool
 * @param confirmMode        none / draft / confirm: how a write settles before landing
 * @param idempotentRequired true when a write call must carry an idempotency key
 */
public record McpToolRuntimeDefinitionView(String capabilityKey, String description,
                                           String inputSchemaJson, boolean writeTool,
                                           String requiredScope, String confirmMode,
                                           boolean idempotentRequired) {
}
