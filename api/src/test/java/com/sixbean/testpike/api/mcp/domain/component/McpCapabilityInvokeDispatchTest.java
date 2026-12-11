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
 * Key addressing: one registered route calls any capability by its stable key.
 *
 * <p>Contracts: every call travels through the single invoke door of core (the external face keeps
 * no second registry and runs no read of its own); a served read renders the payload the door
 * returned with the inner argument bag; a read the door blocked answers with the key, the route, the
 * reason and the calls that show what the key exposes; a data-changing capability answers with the
 * tool name and runs nothing here; a refusal keeps core's reason; a door failure is recoverable.
 */
class McpCapabilityInvokeDispatchTest {

    private static final String TOOL = "invoke_capability";

    private static final class StubDoor implements McpCapabilityInvokeClient {

        private String lastKey;
        private Map<String, Object> lastArguments;
        private List<String> lastScopes;
        private Long lastProjectId;
        private Long lastOperatorId;
        private Invocation next = new Invocation("case.get", Invocation.ACTION_REFUSE,
                "Capability 'case.get' is not registered", null, false, null, null);
        private RuntimeException failure;

        @Override
        public Invocation invoke(String capabilityKey, Map<String, Object> arguments,
                                 List<String> scopes, Long callerProjectId, Long operatorId,
                                 Long taskId) {
            this.lastKey = capabilityKey;
            this.lastArguments = arguments;
            this.lastScopes = scopes;
            this.lastProjectId = callerProjectId;
            this.lastOperatorId = operatorId;
            if (failure != null) {
                throw failure;
            }
            return next;
        }
    }

    private final StubDoor door = new StubDoor();
    private final McpHandlerTestSupport.FaceGateway gateway = new McpHandlerTestSupport.FaceGateway();
    private final StringRedisTemplate redis = McpHandlerTestSupport.newRedis();
    private final McpServerHandler handler = newHandler();

    private McpServerHandler newHandler() {
        McpToolCatalog catalog = McpToolSeedFixture.catalog();
        ToolInvocationRecordClient records = invocations -> {
        };
        return new McpServerHandler(catalog, new McpToolVisibilityFilter(catalog),
                new McpPassThroughToolRegistry(gateway, McpHandlerTestSupport.stubConfigClient()),
                McpJsonDefaults.getMapper(), McpJsonDefaults.getSchemaValidator(),
                () -> false, gateway, new IdempotentGuard(redis), records, (key, args, scopes) -> {
                    throw new UnsupportedOperationException("discovery family is not under test here");
                }, door);
    }

    private static McpTransportContext context(List<String> scopes, List<String> projectScope) {
        Map<String, Object> map = new HashMap<>();
        map.put(McpContextKeys.PRINCIPAL, new McpPrincipal(9L, null, scopes, projectScope));
        return McpTransportContext.create(map);
    }

    private McpSchema.JSONRPCResponse rawCall(List<String> scopes, List<String> projectScope,
                                              Map<String, Object> arguments) {
        Map<String, Object> params = new HashMap<>();
        params.put("name", TOOL);
        params.put("arguments", arguments);
        return handler.handleRequest(context(scopes, projectScope),
                new McpSchema.JSONRPCRequest(McpSchema.JSONRPC_VERSION,
                        McpSchema.METHOD_TOOLS_CALL, 1L, params)).block();
    }

    private McpSchema.CallToolResult callTool(List<String> scopes, List<String> projectScope,
                                              Map<String, Object> arguments) {
        McpSchema.JSONRPCResponse response = rawCall(scopes, projectScope, arguments);
        assertNotNull(response);
        assertNull(response.error(), "expected a tool result, got: " + response.error());
        return McpJsonDefaults.getMapper().convertValue(response.result(), McpSchema.CallToolResult.class);
    }

    private String textOf(McpSchema.CallToolResult result) {
        return ((McpSchema.TextContent) result.content().get(0)).text();
    }

    @Test
    void servedReadRendersTheDoorPayloadAndRunsNoSecondRead() {
        door.next = new Invocation("case.get", Invocation.ACTION_READ, "", "ep_case_get",
                true, null, "{\"caseId\":777,\"status\":\"pending\"}");

        McpSchema.CallToolResult result = callTool(List.of("mcp.read"), List.of(),
                Map.of("capability_key", "case.get", "arguments", Map.of("caseId", 7)));

        assertEquals(0, gateway.passThroughCalls,
                "the external face must not compose a read of its own");
        assertFalse(result.isError());
        assertTrue(textOf(result).contains("777"));
        assertEquals("case.get", door.lastKey);
        assertEquals(Map.of("caseId", 7), door.lastArguments);
        assertEquals(List.of("mcp.read"), door.lastScopes);
        assertEquals(9L, door.lastOperatorId);
    }

    @Test
    void theDoorIsCalledWithTheTokenProjectPin() {
        door.next = new Invocation("case.get", Invocation.ACTION_READ, "", "ep_case_get",
                true, null, "{}");

        callTool(List.of("mcp.read"), List.of("42"), Map.of("capability_key", "case.get"));

        assertEquals(42L, door.lastProjectId);
    }

    @Test
    void blockedReadNamesTheKeyTheRouteTheReasonAndTheRecoveryCalls() {
        door.next = new Invocation("case.get", Invocation.ACTION_READ, "", "ep_case_get",
                false, "read access is switched off for this project", null);

        McpSchema.CallToolResult result = callTool(List.of("mcp.read"), List.of(),
                Map.of("capability_key", "case.get"));

        assertEquals(0, gateway.passThroughCalls);
        assertTrue(result.isError());
        String text = textOf(result);
        assertTrue(text.contains("case.get"), text);
        assertTrue(text.contains("ep_case_get"), text);
        assertTrue(text.contains("read access is switched off for this project"), text);
        assertTrue(text.contains("describe_capability"), text);
        assertTrue(text.contains("list_capabilities"), text);
    }

    @Test
    void keyedRefusalWithoutPlainTextRendersThePreviewAndKeepsRecoveryCalls() {
        door.next = new Invocation("case.get", Invocation.ACTION_READ, "", "ep_case_get",
                false, null, null,
                com.sixbean.testpike.common.exception.RefusalKey.of("apiAccess.read.non_json",
                        502, "<html><body>502 Bad Gateway</body></html>"));

        McpSchema.CallToolResult result = callTool(List.of("mcp.read"), List.of(),
                Map.of("capability_key", "case.get"));

        assertTrue(result.isError());
        String text = textOf(result);
        assertTrue(text.contains("502 Bad Gateway"),
                "the keyed refusal must render the target's leading text for the caller: " + text);
        assertTrue(text.contains("did not answer with a JSON envelope"), text);
        assertTrue(text.contains("describe_capability"), text);
        assertFalse(text.contains("gave no reason"),
                "a keyed refusal must never degrade to the no-reason wording: " + text);
    }

    @Test
    void dataChangingAnswerRunsThroughTheNamedToolSoTheDraftComesBack() {
        door.next = new Invocation("create_case", Invocation.ACTION_TOOL_NAME,
                "Capability 'create_case' changes data: call the tool named 'create_case' instead,"
                        + " sending an idempotency key and the confirmation step it declares.",
                null, false, null, null);
        gateway.toolResponse = "{\"confirm_ref\":\"cf-777\",\"status\":\"draft\"}";
        String idempotencyKey = "idem-key-" + System.nanoTime();
        Map<String, Object> inner = Map.of("project_id", 1, "title", "t", "steps", "s", "expected", "e");
        try {
            McpSchema.CallToolResult result = callTool(List.of("mcp.case"), List.of("1"),
                    Map.of("capability_key", "create_case", "arguments", inner,
                            "idempotency_key", idempotencyKey));

            assertEquals(0, gateway.passThroughCalls);
            assertEquals(1, gateway.toolCalls,
                    "a key-addressed write must reach the named tool instead of stopping at its name");
            assertEquals("create_case", gateway.lastTool);
            assertEquals(inner, gateway.lastArguments,
                    "only the inner argument bag travels; the addressing keys stay on this face");
            assertFalse(result.isError());
            assertTrue(textOf(result).contains("cf-777"),
                    "the draft ticket the tool issued must come back so the caller can confirm it");
        } finally {
            redis.delete("idempotent:" + McpServerHandler.idempotentKeyForTest("create_case", idempotencyKey));
        }
    }

    @Test
    void dataChangingAnswerWithoutIdempotencyKeyRunsNothingAndSaysWhatIsMissing() {
        door.next = new Invocation("create_case", Invocation.ACTION_TOOL_NAME,
                "Capability 'create_case' changes data: call the tool named 'create_case' instead.",
                null, false, null, null);

        McpSchema.JSONRPCResponse response = rawCall(List.of("mcp.case"), List.of("1"),
                Map.of("capability_key", "create_case",
                        "arguments", Map.of("project_id", 1, "title", "t", "steps", "s", "expected", "e")));

        assertEquals(0, gateway.toolCalls, "a write without an idempotency key must not reach the tool");
        assertNotNull(response);
        assertNotNull(response.error(), "a keyless write must be refused before the tool runs");
        String message = response.error().message();
        assertTrue(message.toLowerCase().contains("idempotency"), message);
    }

    @Test
    void dataChangingAnswerForAnUnreachableToolKeepsTheRouteCoreGave() {
        door.next = new Invocation("ghost_capability", Invocation.ACTION_TOOL_NAME,
                "Capability 'ghost_capability' changes data, so it is not executed through key"
                        + " addressing: call the tool named 'ghost_capability' instead.",
                null, false, null, null);

        McpSchema.CallToolResult result = callTool(List.of("mcp.case"), List.of("1"),
                Map.of("capability_key", "ghost_capability", "idempotency_key", "idem-ghost"));

        assertEquals(0, gateway.toolCalls);
        assertTrue(result.isError());
        assertTrue(textOf(result).contains("ghost_capability"), textOf(result));
        assertTrue(textOf(result).contains("call the tool named"), textOf(result));
    }

    @Test
    void theAddressingRouteItselfIsNeverReentered() {
        door.next = new Invocation("invoke_capability", Invocation.ACTION_TOOL_NAME,
                "Capability 'invoke_capability' changes data: call the tool named 'invoke_capability'.",
                null, false, null, null);

        McpSchema.CallToolResult result = callTool(List.of("mcp.case"), List.of("1"),
                Map.of("capability_key", "invoke_capability", "idempotency_key", "idem-self"));

        assertEquals(0, gateway.toolCalls, "the addressing route must not call itself again");
        assertTrue(result.isError());
        assertTrue(textOf(result).contains("invoke_capability"), textOf(result));
    }

    @Test
    void refusalKeepsTheReasonCoreGave() {
        door.next = new Invocation("case.get", Invocation.ACTION_REFUSE,
                "Capability 'case.get' is not registered: no active registry row carries that key.",
                null, false, null, null);

        McpSchema.CallToolResult result = callTool(List.of("mcp.read"), List.of(),
                Map.of("capability_key", "case.get"));

        assertEquals(0, gateway.passThroughCalls);
        assertTrue(result.isError());
        assertTrue(textOf(result).contains("case.get"));
        assertTrue(textOf(result).contains("not registered"));
    }

    @Test
    void aDoorFailureIsRecoverable() {
        door.failure = new IllegalStateException("connection refused");

        McpSchema.CallToolResult result = callTool(List.of("mcp.read"), List.of(),
                Map.of("capability_key", "case.get"));

        assertEquals(0, gateway.passThroughCalls);
        assertTrue(result.isError());
        assertTrue(textOf(result).contains("case.get"));
        assertTrue(textOf(result).contains("list_capabilities"));
    }
}
