package com.sixbean.testpike.api.mcp.infrastructure.remote;

import java.util.List;
import java.util.Map;

/**
 * Port the discovery-family tools are served through.
 *
 * <p>The family exists so an agent can ask which capabilities its token may address before it
 * calls any of them. Answers always come from the platform registry behind core's discovery
 * doors - never from a copy kept in this module - because a locally cached answer would lack the
 * domain and page anchor these tools are asked for, and would go stale without notice.
 */
public interface McpCapabilityDiscoveryClient {

    /**
     * Serve one discovery call.
     *
     * @param capabilityKey the registry key of the discovery tool that was called
     * @param arguments     schema-checked arguments (domain, keyword, page, capabilityKey)
     * @param scopes        scopes the presented token carries; every answer narrows to them
     * @return the payload JSON of the matching core door
     */
    String serve(String capabilityKey, Map<String, Object> arguments, List<String> scopes);
}
