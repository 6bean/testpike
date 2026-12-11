package com.sixbean.testpike.api.mcp.domain.component;

import com.sixbean.testpike.api.mcp.infrastructure.remote.McpCapabilityDiscoveryClient;
import com.sixbean.testpike.api.mcp.infrastructure.remote.McpCaller;
import com.sixbean.testpike.api.mcp.infrastructure.remote.McpPassThroughRemoteTool;
import com.sixbean.testpike.api.mcp.infrastructure.remote.McpToolGateway;
import com.sixbean.testpike.api.mcp.infrastructure.remote.RestCoreConfigClient;
import com.sixbean.testpike.api.mcp.infrastructure.remote.ToolInvocationRecordClient;
import com.sixbean.testpike.common.idempotent.IdempotentGuard;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The discovery family answers "what may this token address" before any tool is called.
 *
 * <p>Contracts: any token carrying an mcp scope sees the three discovery tools; every answer comes
 * from core's doors (never the local snapshot, which has no domain or page anchor); a refused key
 * comes back with the key named and the two calls that produce a working one; a token outside the
 * mcp scope family still sees nothing and still cannot call.
 */
class McpCapabilityDiscoveryDispatchTest {

    private static final Set<String> DISCOVERY_TOOLS =
            Set.of("list_capabilities", "search_capabilities", "describe_capability");

    private static final class RecordingDiscovery implements McpCapabilityDiscoveryClient {
        private String lastKey;
        private Map<String, Object> lastArguments;
        private List<String> lastScopes;
        private String payload = "{\"total\":1,\"rows\":[{\"capabilityKey\":\"create_case\"}]}";
        private RuntimeException failure;

        @Override
        public String serve(String capabilityKey, Map<String, Object> arguments, List<String> scopes) {
            lastKey = capabilityKey;
            lastArguments = arguments;
            lastScopes = scopes;
            if (failure != null) {
                throw failure;
            }
            return payload;
        }
    }

        private final RecordingDiscovery discovery = new RecordingDiscovery();
    private final StringRedisTemplate redis = McpHandlerTestSupport.newRedis();
    private final McpServerHandler handler = newHandler();

            private McpServerHandler newHandler() {
        McpToolCatalog catalog = McpToolSeedFixture.catalog();
        McpHandlerTestSupport.FaceGateway gateway = new McpHandlerTestSupport.FaceGateway();
        ToolInvocationRecordClient records = invocations -> {
        };
        return new McpServerHandler(catalog, new McpToolVisibilityFilter(catalog),
                new McpPassThroughToolRegistry(gateway, McpHandlerTestSupport.stubConfigClient()),
                McpJsonDefaults.getMapper(), McpJsonDefaults.getSchemaValidator(),
                () -> false, gateway, new IdempotentGuard(redis), records, discovery,
                (key, args, scopes, projectPin, operatorId, taskId) -> {
                    throw new UnsupportedOperationException("key-addressed face is not under test here");
                });
    }

    private static McpTransportContext context(List<String> scopes) {
        Map<String, Object> map = new HashMap<>();
        map.put(McpContextKeys.PRINCIPAL, new McpPrincipal(9L, scopes));
        return McpTransportContext.create(map);
    }

    private McpSchema.JSONRPCResponse call(McpTransportContext ctx, String method, Object params) {
        return handler.handleRequest(ctx,
                new McpSchema.JSONRPCRequest(McpSchema.JSONRPC_VERSION, method, 1L, params)).block();
    }

    private McpSchema.ListToolsResult listTools(McpTransportContext ctx) {
        McpSchema.JSONRPCResponse response = call(ctx, McpSchema.METHOD_TOOLS_LIST, Map.of());
        assertNull(response.error(), String.valueOf(response.error()));
        return McpJsonDefaults.getMapper().convertValue(response.result(), McpSchema.ListToolsResult.class);
    }

    private McpSchema.CallToolResult callTool(McpSchema.JSONRPCResponse response) {
        assertNull(response.error(), "expected a tool result, got: " + response.error());
        return McpJsonDefaults.getMapper().convertValue(response.result(), McpSchema.CallToolResult.class);
    }

    @Test
    void everyMcpTokenSeesTheDiscoveryFamilyAndTheAnswerComesFromTheCoreDoor() {
        List<String> scopes = List.of("mcp.case");
        Set<String> names = listTools(context(scopes)).tools().stream()
                .map(McpSchema.Tool::name).collect(Collectors.toSet());
        assertTrue(names.containsAll(DISCOVERY_TOOLS), "discovery tools missing for " + scopes);

        McpSchema.CallToolResult listed = callTool(call(context(scopes), McpSchema.METHOD_TOOLS_CALL,
                new McpSchema.CallToolRequest("list_capabilities", Map.of("domain", "case", "page", 2))));
        assertEquals("list_capabilities", discovery.lastKey);
        assertEquals(List.of("mcp.case"), discovery.lastScopes, "the token's own scopes travel to core");
        assertEquals(2, discovery.lastArguments.get("page"));
        assertTrue(listed.content().get(0).toString().contains("create_case"),
                "the core payload must reach the agent unchanged");
    }

    @Test
    void describeAnswersCarryTheRegistryShapeIncludingThePageAnchor() {
        discovery.payload = "{\"capabilityKey\":\"create_case\",\"domain\":\"case\","
                + "\"pageAnchor\":\"/cases?tab=list\",\"writeFlag\":true}";
        McpSchema.CallToolResult result = callTool(call(context(List.of("mcp.case")),
                McpSchema.METHOD_TOOLS_CALL,
                new McpSchema.CallToolRequest("describe_capability",
                        Map.of("capabilityKey", "create_case"))));
        assertEquals("describe_capability", discovery.lastKey);
        assertEquals("create_case", discovery.lastArguments.get("capabilityKey"));
        String text = result.content().get(0).toString();
        assertTrue(text.contains("pageAnchor"), "describe must carry the page anchor: " + text);
        assertTrue(text.contains("writeFlag"), "describe must carry the write class: " + text);
    }

    @Test
    void unknownCapabilityKeyNamesTheKeyAndTheTwoCallsThatRecover() {
        discovery.failure = new IllegalStateException("capability not found or not granted");
        McpSchema.CallToolResult result = callTool(call(context(List.of("mcp.read")),
                McpSchema.METHOD_TOOLS_CALL,
                new McpSchema.CallToolRequest("describe_capability",
                        Map.of("capabilityKey", "no_such_capability"))));
        assertTrue(result.isError(), "a refused key must come back as a tool error");
        String text = result.content().get(0).toString();
        assertTrue(text.contains("no_such_capability"), "reason must name the key asked for: " + text);
        assertTrue(text.contains("search_capabilities") && text.contains("list_capabilities"),
                "recovery path must name both discovery calls: " + text);
    }

    @Test
    void tokenOutsideTheMcpScopeFamilySeesNothingAndCannotCall() {
        List<String> scopes = List.of("project.read");
        assertTrue(listTools(context(scopes)).tools().isEmpty(),
                "a token with no mcp scope must see no tool at all");
        McpSchema.JSONRPCResponse response = call(context(scopes), McpSchema.METHOD_TOOLS_CALL,
                new McpSchema.CallToolRequest("list_capabilities", Map.of()));
        assertNotNull(response.error(), "calling a hidden tool must be refused");
        assertEquals(McpSchema.ErrorCodes.METHOD_NOT_FOUND, response.error().code());
        assertNull(discovery.lastKey, "a refused call must never reach the discovery door");
    }
}
