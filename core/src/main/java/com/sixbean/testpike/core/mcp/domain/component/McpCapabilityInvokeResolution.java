package com.sixbean.testpike.core.mcp.domain.component;

import com.sixbean.testpike.core.mcp.api.dto.McpCapabilityResolveView;

import java.util.Collection;

/**
 * Turns one registry row plus the caller context into the wire verdict of the key-addressed
 * invoke face, through the single authority gate.
 *
 * <p>Read capabilities execute through the endpoint pass-through channel. Capabilities that
 * change data are not executed on this face yet: their verdict hands back the stable tool name
 * that carries the same operation together with its idempotency and confirmation obligations, so
 * the answer stays a step forward instead of a dead end.
 */
public final class McpCapabilityInvokeResolution {

    /** Execute through the endpoint pass-through channel. */
    public static final String ACTION_READ = "read";
    /** Call the capability through its stable tool name; this face does not execute writes. */
    public static final String ACTION_TOOL_NAME = "tool_name";
    /** This token may not address the capability; the message says why and where to look. */
    public static final String ACTION_REFUSE = "refuse";

    private static final String DISCOVERY_POINTER =
            "call search_capabilities or list_capabilities to see the capabilities this token may address";

    private McpCapabilityInvokeResolution() {
    }

    /** The registry facts the decision needs, as the read face already resolves them. */
    public record Facts(String capabilityKey, String requiredScope, boolean exposed,
                        boolean writeClass, boolean idempotentRequired, Long projectId,
                        String endpointKey) {
    }

    /**
     * Ask the gate what this token may do with the addressed capability.
     *
     * <p>The idempotency obligation is answered as satisfied on purpose: a keyed write is never
     * executed on this face, the key travels with the tool-name call that executes it, and asking
     * here would surface the key refusal instead of the authority answer the caller needs.
     *
     * <p>A read verdict carries the catalog endpoint key derived from the bound tool row, so the
     * channel that executes it never composes a route of its own: the row stays the single source
     * of which endpoint a key addresses.
     */
    public static McpCapabilityResolveView resolve(Facts facts, McpCapabilityInvokeGate gate,
                                                   Collection<String> grantedScopes,
                                                   Long callerProjectId) {
        McpCapabilityInvokeGate.Decision decision = gate.decide(new McpCapabilityInvokeGate.Request(
                facts.capabilityKey(), facts.requiredScope(), facts.exposed(), facts.writeClass(),
                facts.idempotentRequired(), facts.projectId(), callerProjectId, grantedScopes,
                false, true));
        return switch (decision.action()) {
            case REFUSE -> new McpCapabilityResolveView(facts.capabilityKey(), ACTION_REFUSE,
                    decision.message(), facts.writeClass(), null);
            case EXECUTE_READ -> new McpCapabilityResolveView(facts.capabilityKey(), ACTION_READ,
                    "", false, facts.endpointKey());
            default -> new McpCapabilityResolveView(facts.capabilityKey(), ACTION_TOOL_NAME,
                    writeRouteMessage(facts), true, null);
        };
    }

    /** The addressed key is unknown or not bound to a published tool row. */
    public static McpCapabilityResolveView unknown(String capabilityKey) {
        String key = capabilityKey == null || capabilityKey.isBlank() ? "(empty)" : capabilityKey.trim();
        return new McpCapabilityResolveView(key, ACTION_REFUSE,
                "Capability '" + key + "' is not registered: no active registry row carries that key; "
                        + DISCOVERY_POINTER + ".", false, null);
    }

    private static String writeRouteMessage(Facts facts) {
        return "Capability '" + facts.capabilityKey() + "' changes data, so it is not executed through"
                + " key addressing: call the tool named '" + facts.capabilityKey() + "' instead, sending"
                + (facts.idempotentRequired() ? " an idempotency key and" : "")
                + " the confirmation step that tool declares (mcp.review.confirm for drafts).";
    }
}
