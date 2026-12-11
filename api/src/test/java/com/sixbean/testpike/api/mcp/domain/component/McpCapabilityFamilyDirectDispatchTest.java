package com.sixbean.testpike.api.mcp.domain.component;

import com.sixbean.testpike.api.mcp.infrastructure.remote.McpCapabilityInvokeClient;
import com.sixbean.testpike.api.mcp.infrastructure.remote.McpCapabilityInvokeClient.Invocation;
import com.sixbean.testpike.api.mcp.infrastructure.remote.ToolInvocationRecordClient;
import com.sixbean.testpike.common.idempotent.IdempotentGuard;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Direct-name calls of registry-backed capability rows.
 *
 * <p>Every row the internal tool face advertises must also be callable by that name: a name the
 * agent was shown is not allowed to land on an unknown-tool dead end (the reported gap). Registry
 * rows the legacy route table does not name ride core's single key-addressed invoke door, so a read
 * performed by name behaves exactly like one performed through invoke_capability, and a
 * data-changing name is refused with the channel that actually settles it instead of being pointed
 * back at the call that just arrived.
 */
class McpCapabilityFamilyDirectDispatchTest {

    private static final String READ_SCHEMA =
            "{\"type\":\"object\",\"properties\":{\"caseId\":{\"type\":\"integer\"}},"
                    + "\"required\":[\"caseId\"]}";

    private final StubDoor door = new StubDoor();
    private final McpHandlerTestSupport.FaceGateway gateway = new McpHandlerTestSupport.FaceGateway();
    private final StringRedisTemplate redis = McpHandlerTestSupport.newRedis();
    private final McpServerHandler handler = newHandler();

    private static final class StubDoor implements McpCapabilityInvokeClient {

        private String lastKey;
        private Map<String, Object> lastArguments;
        private List<String> lastScopes;
        private Long lastProjectId;
        private Invocation next = new Invocation("case.get", Invocation.ACTION_REFUSE,
                "not registered", null, false, null, null);

        @Override
        public Invocation invoke(String capabilityKey, Map<String, Object> arguments,
                                 List<String> scopes, Long callerProjectId, Long operatorId,
                                 Long taskId) {
            this.lastKey = capabilityKey;
            this.lastArguments = arguments;
            this.lastScopes = scopes;
            this.lastProjectId = callerProjectId;
            return next;
        }
    }

    private static McpToolDefinition row(String name, boolean write) {
        return new McpToolDefinition(name, "seeded " + name, write, "mcp.read", READ_SCHEMA);
    }

    private McpServerHandler newHandler() {
        McpToolCatalog catalog = new McpToolCatalog(
                () -> List.of(row("case.get", false), row("case.edit", true), row("get_cases", false)),
                () -> 300L);
        ToolInvocationRecordClient records = invocations -> {
        };
        return new McpServerHandler(catalog, new McpToolVisibilityFilter(catalog),
                new McpPassThroughToolRegistry(gateway, McpHandlerTestSupport.stubConfigClient()),
                McpJsonDefaults.getMapper(), McpJsonDefaults.getSchemaValidator(),
                () -> false, gateway, new IdempotentGuard(redis), records,
                (key, args, scopes) -> {
                    throw new UnsupportedOperationException("discovery family is not under test here");
                }, door);
    }

    private McpSchema.CallToolResult callTool(String name, Map<String, Object> arguments) {
        Map<String, Object> map = new HashMap<>();
        map.put(McpContextKeys.PRINCIPAL, new McpPrincipal(9L, null, List.of("mcp.read"), List.of()));
        Map<String, Object> params = new HashMap<>();
        params.put("name", name);
        params.put("arguments", arguments);
        McpSchema.JSONRPCResponse response = handler.handleRequest(McpTransportContext.create(map),
                new McpSchema.JSONRPCRequest(McpSchema.JSONRPC_VERSION,
                        McpSchema.METHOD_TOOLS_CALL, 1L, params)).block();
        assertNotNull(response);
        assertNull(response.error(), "expected a tool result, got: " + response.error());
        return McpJsonDefaults.getMapper().convertValue(response.result(), McpSchema.CallToolResult.class);
    }

    private static String textOf(McpSchema.CallToolResult result) {
        return ((McpSchema.TextContent) result.content().get(0)).text();
    }

    @Test
    void directNamedFamilyReadRunsThroughTheSingleDoor() {
        gateway.unrouted = List.of("case.get", "case.edit");
        door.next = new Invocation("case.get", Invocation.ACTION_READ, "", "ep_case_get",
                true, null, "{\"caseId\":777,\"status\":\"pending\"}");

        McpSchema.CallToolResult result = callTool("case.get", Map.of("caseId", 7));

        assertEquals(0, gateway.toolCalls,
                "a registry row the route table does not name must not reach the legacy gateway");
        assertFalse(result.isError());
        assertTrue(textOf(result).contains("777"), textOf(result));
        assertEquals("case.get", door.lastKey);
        assertEquals(Map.of("caseId", 7), door.lastArguments);
        assertEquals(List.of("mcp.read"), door.lastScopes);
    }

    @Test
    void directNamedFamilyReadBlockedStillPointsAtTheDiscoveryCalls() {
        gateway.unrouted = List.of("case.get", "case.edit");
        door.next = new Invocation("case.get", Invocation.ACTION_READ, "", "ep_case_get",
                false, "read access is switched off for this project", null);

        McpSchema.CallToolResult result = callTool("case.get", Map.of("caseId", 7));

        assertEquals(0, gateway.toolCalls);
        assertTrue(result.isError());
        String text = textOf(result);
        assertTrue(text.contains("case.get"), text);
        assertTrue(text.contains("read access is switched off for this project"), text);
        assertTrue(text.contains("describe_capability"), text);
    }

    @Test
    void directNamedFamilyWriteIsRefusedWithTheLandingPathAndNeverRecurses() {
        gateway.unrouted = List.of("case.get", "case.edit");
        door.next = new Invocation("case.edit", Invocation.ACTION_TOOL_NAME,
                "Capability 'case.edit' changes data, so it is not executed through key addressing:"
                        + " call the tool named 'case.edit' instead, sending an idempotency key and"
                        + " the confirmation step that tool declares (mcp.review.confirm for drafts).",
                null, false, null, null);

        McpSchema.CallToolResult result = callTool("case.edit", Map.of("caseId", 7));

        assertEquals(0, gateway.toolCalls,
                "the write must not fall through to the legacy gateway switch");
        assertTrue(result.isError());
        String text = textOf(result);
        assertTrue(text.contains("case.edit"), text);
        assertTrue(text.contains("changes data"), text);
        assertFalse(text.contains("call the tool named 'case.edit'"),
                "pointing a by-name call back at the same name is a dead end: " + text);
        assertTrue(text.contains("mcp.review.confirm"),
                "the refusal must name the channel that settles writes: " + text);
    }

    @Test
    void legacyRoutedToolsKeepTheirOwnBranchAndNeverTouchTheDoor() {
        door.next = new Invocation("get_cases", Invocation.ACTION_REFUSE,
                "the door must not be consulted for a routed tool", null, false, null, null);

        McpSchema.CallToolResult result = callTool("get_cases", Map.of("caseId", 7));

        assertEquals(1, gateway.toolCalls);
        assertEquals("get_cases", gateway.lastTool);
        assertNull(door.lastKey);
        assertFalse(result.isError());
    }

    @Test
    void doorRefusalKeepsCoresReasonForTheNamedCall() {
        gateway.unrouted = List.of("case.get", "case.edit");
        door.next = new Invocation("case.get", Invocation.ACTION_REFUSE,
                "Capability 'case.get' is outside the scopes this token carries; see"
                        + " list_capabilities for the keys this token may address.",
                null, false, null, null);

        McpSchema.CallToolResult result = callTool("case.get", Map.of("caseId", 7));

        assertTrue(result.isError());
        assertTrue(textOf(result).contains("list_capabilities"), textOf(result));
        assertEquals(0, gateway.toolCalls);
    }
}
