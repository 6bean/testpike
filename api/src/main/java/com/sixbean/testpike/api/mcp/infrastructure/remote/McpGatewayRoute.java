package com.sixbean.testpike.api.mcp.infrastructure.remote;

import java.util.Map;

/**
 * One legacy gateway tool route: the argument bag plus the authenticated caller in, the core
 * response JSON out. A named type instead of an inner class, so the route table inside
 * {@link RestMcpToolGateway} stays the single home of which tool names this face runs itself.
 */
@FunctionalInterface
public interface McpGatewayRoute {

    String run(Map<String, Object> arguments, McpCaller caller);
}
