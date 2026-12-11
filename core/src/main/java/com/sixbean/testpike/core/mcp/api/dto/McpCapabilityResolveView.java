package com.sixbean.testpike.core.mcp.api.dto;

/**
 * Verdict of the key-addressed invoke face for one registry capability.
 *
 * <p>{@code action} is the wire contract the agent channel dispatches on: {@code read} hands the
 * capability to the endpoint pass-through channel, {@code tool_name} means the capability changes
 * data and must be called through the stable tool name that carries its own idempotency and
 * confirmation obligations, and {@code refuse} means this token may not address it at all.
 *
 * @param capabilityKey stable key the caller addressed
 * @param action        read / tool_name / refuse
 * @param message       plain-language text for the caller; empty when the call may proceed
 * @param writeFlag     true when the addressed capability changes data
 * @param endpointKey   catalog key the read channel executes, derived from the bound tool row;
 *                      null unless {@code action} is {@code read}, because no other action runs here
 */
public record McpCapabilityResolveView(String capabilityKey, String action, String message,
                                       boolean writeFlag, String endpointKey) {
}
