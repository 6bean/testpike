package com.sixbean.testpike.core.mcp.domain.service;

import com.sixbean.testpike.core.mcp.api.dto.McpCapabilityInvokeView;

import java.util.Collection;
import java.util.Map;

/**
 * Key-addressed invoke door: one verb that takes a capability key and either performs it or
 * answers with the step that would.
 *
 * <p>Agents address capabilities by their stable key. This door resolves the key through the
 * existing registry face, then routes by the verdict it receives: a read capability runs through
 * the endpoint pass-through channel that already serves reads elsewhere, and a capability that
 * changes data is answered with the tool that carries its confirmation obligations rather than
 * executed here. No route, scope rule or project boundary is recomputed on this face — the registry
 * row and the authority gate stay the single source of both.
 */
public interface McpCapabilityInvokeService {

    /**
     * Address one registered capability.
     *
     * @param capabilityKey      stable key of the registry row to address
     * @param arguments          declared parameters for a read capability, keyed by field name
     * @param grantedScopes      scopes carried by the calling token
     * @param callerProjectId    project boundary of the calling token, null when unscoped
     * @param operatorId         acting user stamped by the trusted chain
     * @param taskId             dialog/agent task the call belongs to, used as the budget bucket
     * @return the executed read, the write route, or a refusal that names the capability and the
     *         discovery entry to call next
     */
    McpCapabilityInvokeView invoke(String capabilityKey, Map<String, Object> arguments,
                                   Collection<String> grantedScopes, Long callerProjectId,
                                   Long operatorId, Long taskId);
}
