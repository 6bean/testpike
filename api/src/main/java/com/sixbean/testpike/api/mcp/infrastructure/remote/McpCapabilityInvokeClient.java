package com.sixbean.testpike.api.mcp.infrastructure.remote;

import java.util.List;
import java.util.Map;

/**
 * Calls core's single key-addressed invoke door.
 *
 * <p>One call carries the key, the declared arguments, the token's scopes and project pin and the
 * acting identity; the answer says what happened. {@code read} with {@code served} true carries the
 * payload the endpoint returned; {@code read} with {@code served} false carries the reason nothing
 * ran; {@code tool_name} means the capability changes data and must travel through the tool named
 * after its key, which owns the idempotency and confirmation obligations; {@code refuse} means this
 * token may not address the key. The external face keeps no second registry and composes no route
 * of its own.
 */
public interface McpCapabilityInvokeClient {

    /** Answer of one key-addressed call, as core renders it. */
    record Invocation(String capabilityKey, String action, String message, String endpointKey,
                      boolean served, String reason, String dataJson,
                      com.sixbean.testpike.common.exception.RefusalKey refusal) {

        /** A call whose answer carries no keyed refusal (every plain-text shape). */
        public Invocation(String capabilityKey, String action, String message, String endpointKey,
                          boolean served, String reason, String dataJson) {
            this(capabilityKey, action, message, endpointKey, served, reason, dataJson, null);
        }

        /** The capability ran (or was blocked) through the endpoint pass-through channel. */
        public static final String ACTION_READ = "read";
        /** Call the capability through its stable tool name; nothing runs on this face. */
        public static final String ACTION_TOOL_NAME = "tool_name";
        /** This token may not address the capability; the message says why and where to look. */
        public static final String ACTION_REFUSE = "refuse";
    }

    /**
     * Address one registered capability.
     *
     * @param capabilityKey   stable key the caller addressed
     * @param arguments       declared parameters for a read capability, keyed by field name
     * @param scopes          scopes the token carries; core intersects on them
     * @param callerProjectId project the call is pinned to, or null when the token is unrestricted
     * @param operatorId      acting user the trusted chain stamped for this call
     * @param taskId          dialog or agent task the call belongs to, null when outside one
     */
    Invocation invoke(String capabilityKey, Map<String, Object> arguments, List<String> scopes,
                      Long callerProjectId, Long operatorId, Long taskId);
}
