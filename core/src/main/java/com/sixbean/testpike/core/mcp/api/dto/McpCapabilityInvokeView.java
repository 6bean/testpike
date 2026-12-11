package com.sixbean.testpike.core.mcp.api.dto;

import com.sixbean.testpike.core.apiaccess.api.dto.ApiAccessReadResult;

/**
 * Answer of the key-addressed invoke door for one call.
 *
 * <p>{@code action} mirrors the verdict vocabulary of the resolve face: {@code read} means the
 * capability was executed through the endpoint pass-through channel and {@code readResult} carries
 * what that channel returned; {@code tool_name} means the capability changes data and must travel
 * through the tool named after its key, which carries its own idempotency and confirmation
 * obligations; {@code refuse} means this token may not address the capability at all and
 * {@code message} says why and where to look.
 *
 * @param capabilityKey stable key the caller addressed
 * @param action        read / tool_name / refuse
 * @param message       plain-language text for the caller; empty when a read was performed
 * @param writeFlag     true when the addressed capability changes data
 * @param endpointKey   catalog key the read channel executed; null unless {@code action} is
 *                      {@code read}
 * @param readResult    outcome of the executed read; null for every action but {@code read}
 */
public record McpCapabilityInvokeView(String capabilityKey, String action, String message,
                                      boolean writeFlag, String endpointKey,
                                      ApiAccessReadResult readResult) {
}
