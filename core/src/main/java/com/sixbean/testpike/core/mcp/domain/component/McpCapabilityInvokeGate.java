package com.sixbean.testpike.core.mcp.domain.component;

import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Single decision point for addressing a registry capability by key.
 *
 * <p>Agents address capabilities by their stable key rather than by one tool name per endpoint.
 * This gate answers, before anything executes, whether the presented token may address the
 * capability at all and which of the two existing channels it takes: the read pass-through or
 * the one-time confirmation path for capabilities that change data. Keeping the answer here means
 * the read face, the write face and any later door share one authority check instead of three.
 *
 * <p>Every refusal names the capability, the fact that blocked it and the entry that lists what
 * the token may address, so an agent can recover without guessing.
 */
@Component
public class McpCapabilityInvokeGate {

    /** What the caller may do next with the addressed capability. */
    public enum Action {
        /** Read capability: hand it to the endpoint pass-through channel. */
        EXECUTE_READ,
        /** Write capability without a confirmation reference: issue one and stop here. */
        AWAIT_CONFIRMATION,
        /** Write capability holding a confirmation reference: consume the reference and execute. */
        EXECUTE_WRITE,
        /** Not addressable from this call; the message says why and where to look. */
        REFUSE
    }

    /** Everything the decision needs, all of it already resolved by the read face. */
    public record Request(
            String capabilityKey,
            String requiredScope,
            boolean exposed,
            boolean writeClass,
            boolean idempotentRequired,
            Long capabilityProjectId,
            Long callerProjectId,
            Collection<String> grantedScopes,
            boolean confirmRefSupplied,
            boolean idempotencyKeySupplied) {
    }

    /** The verdict plus the text to show the caller; the text is empty for an allowed call. */
    public record Decision(Action action, String message) {

        public boolean allowed() {
            return action != Action.REFUSE;
        }
    }

    private static final String DISCOVERY_POINTER =
            "call search_capabilities or list_capabilities to see the capabilities this token may address";

    public Decision decide(Request request) {
        if (request == null || isBlank(request.capabilityKey())) {
            return refuse("No capability key was supplied; " + DISCOVERY_POINTER + ".");
        }
        String key = request.capabilityKey().trim();
        if (!request.exposed()) {
            return refuse("Capability '" + key + "' is not open for agent calls; " + DISCOVERY_POINTER + ".");
        }
        if (!scopeGranted(request.requiredScope(), request.grantedScopes())) {
            return refuse("Capability '" + key + "' needs scope '" + request.requiredScope()
                    + "', which this token was not granted; " + DISCOVERY_POINTER + ".");
        }
        if (!projectReachable(request.capabilityProjectId(), request.callerProjectId())) {
            return refuse("Capability '" + key + "' is restricted to project " + request.capabilityProjectId()
                    + ", while this call is scoped to project " + request.callerProjectId()
                    + "; present a token bound to that project.");
        }
        if (!request.writeClass()) {
            return new Decision(Action.EXECUTE_READ, "");
        }
        if (request.idempotentRequired() && !request.idempotencyKeySupplied()) {
            return refuse("Capability '" + key + "' changes data and requires an idempotency key:"
                    + " pass idempotency_key as an argument or send the Idempotency-Key header.");
        }
        if (!request.confirmRefSupplied()) {
            return new Decision(Action.AWAIT_CONFIRMATION,
                    "Capability '" + key + "' changes data. A one-time confirmation reference was issued;"
                            + " call mcp.review.confirm with that reference to execute it.");
        }
        return new Decision(Action.EXECUTE_WRITE, "");
    }

    /** Exact scope, the global wildcard, or a family wildcard such as {@code mcp.case.*}. */
    static boolean scopeGranted(String requiredScope, Collection<String> grantedScopes) {
        if (isBlank(requiredScope) || grantedScopes == null) {
            return false;
        }
        String required = requiredScope.trim();
        Set<String> granted = clean(grantedScopes);
        if (granted.contains(required) || granted.contains("mcp.*") || granted.contains("*")) {
            return true;
        }
        for (String scope : granted) {
            if (scope.endsWith(".*") && required.startsWith(scope.substring(0, scope.length() - 1))) {
                return true;
            }
        }
        return false;
    }

    /**
     * A capability without a project belongs to the system bucket and stays reachable; a project
     * bound capability needs the caller to sit in that same project. An unscoped caller may not
     * reach a project bound capability.
     */
    private static boolean projectReachable(Long capabilityProjectId, Long callerProjectId) {
        if (capabilityProjectId == null) {
            return true;
        }
        return capabilityProjectId.equals(callerProjectId);
    }

    private static Set<String> clean(Collection<String> scopes) {
        Set<String> cleaned = new LinkedHashSet<>();
        for (String scope : scopes) {
            if (!isBlank(scope)) {
                cleaned.add(scope.trim());
            }
        }
        return cleaned;
    }

    private static Decision refuse(String message) {
        return new Decision(Action.REFUSE, message);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
