package com.sixbean.testpike.api.mcp.domain.component;

import com.sixbean.testpike.api.mcp.infrastructure.remote.McpInvocationRemoteInput;
import com.sixbean.testpike.api.mcp.infrastructure.remote.McpCaller;
import com.sixbean.testpike.api.mcp.infrastructure.remote.McpToolGateway;
import com.sixbean.testpike.api.mcp.infrastructure.remote.ToolInvocationRecordClient;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.idempotent.IdempotentGuard;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.json.McpJsonMapper;
import io.modelcontextprotocol.json.schema.JsonSchemaValidator;
import io.modelcontextprotocol.server.McpStatelessServerHandler;
import io.modelcontextprotocol.spec.McpSchema;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;


public class McpServerHandler implements McpStatelessServerHandler {

    private static final Logger log = LoggerFactory.getLogger(McpServerHandler.class);

    
    private static final String JOB_PREFIX = "mcp:";

 
    private static final String TOOL_NOT_FOUND = "Tool not found, or access forbidden for the presented API token";

    private final McpToolCatalog catalog;
    private final McpToolVisibilityFilter visibilityFilter;
    private final McpPassThroughToolRegistry passThroughRegistry;
    private final McpJsonMapper jsonMapper;
    private final JsonSchemaValidator schemaValidator;
    private final BooleanSupplier readonlySupplier;
    private final McpToolGateway gateway;
    private final IdempotentGuard idempotentGuard;
    private final ToolInvocationRecordClient recordClient;

    public McpServerHandler(McpToolCatalog catalog, McpToolVisibilityFilter visibilityFilter,
                            McpPassThroughToolRegistry passThroughRegistry,
                            McpJsonMapper jsonMapper, JsonSchemaValidator schemaValidator,
                            BooleanSupplier readonlySupplier, McpToolGateway gateway,
                            IdempotentGuard idempotentGuard,
                            ToolInvocationRecordClient recordClient) {
        this.catalog = catalog;
        this.visibilityFilter = visibilityFilter;
        this.passThroughRegistry = passThroughRegistry;
        this.jsonMapper = jsonMapper;
        this.schemaValidator = schemaValidator;
        this.readonlySupplier = readonlySupplier;
        this.gateway = gateway;
        this.idempotentGuard = idempotentGuard;
        this.recordClient = recordClient;
    }

    @Override
    public Mono<McpSchema.JSONRPCResponse> handleRequest(McpTransportContext transportContext,
                                                         McpSchema.JSONRPCRequest request) {
        return switch (request.method()) {
            case McpSchema.METHOD_INITIALIZE -> Mono.just(success(request, initializeResult()));
            case McpSchema.METHOD_PING -> Mono.just(success(request, Map.of()));
            case McpSchema.METHOD_TOOLS_LIST -> handleToolsList(request, transportContext);
            case McpSchema.METHOD_TOOLS_CALL -> handleToolCall(request, transportContext);
            default -> Mono.just(error(request, McpSchema.ErrorCodes.METHOD_NOT_FOUND,
                    "Unsupported method: " + request.method()));
        };
    }

    @Override
    public Mono<Void> handleNotification(McpTransportContext transportContext,
                                         McpSchema.JSONRPCNotification notification) {
        return Mono.empty();
    }

    // ===== initialize =====

    private McpSchema.InitializeResult initializeResult() {
        return new McpSchema.InitializeResult(
                McpSchema.LATEST_PROTOCOL_VERSION,
                McpSchema.ServerCapabilities.builder().tools(true).build(),
                new McpSchema.Implementation("testpike", "1.0.0"),
                "testPike MCP server: create cases (landing in review), delete (through the approval ticket), tag,"
                        + " plus read-only queries over requirements/cases/scripts/executions and a Mock self-service"
                        + " face (inspect spaces and hits read-only; creating rules or publishing spaces needs"
                        + " mcp.mock). Every call is scoped by the API token project RBAC; write calls must carry an"
                        + " idempotency key — the tool argument idempotency_key, or the HTTP header Idempotency-Key.");
    }


    private Mono<McpSchema.JSONRPCResponse> handleToolsList(McpSchema.JSONRPCRequest request,
                                                            McpTransportContext ctx) {
        Optional<McpPrincipal> principal = principalOf(ctx);
        if (principal.isEmpty()) {
            return Mono.just(unauthenticated(request));
        }
        List<McpSchema.Tool> tools = visibleDefinitions(principal.get()).stream()
                .map(this::toSchemaTool)
                .toList();
        return Mono.just(success(request, new McpSchema.ListToolsResult(tools, null)));
    }

    private List<McpToolDefinition> visibleDefinitions(McpPrincipal principal) {
        // Static registry plus the catalog-derived family, both through the same filter: a scope that
        // cannot see reads sees neither, and a read-only token sees no writes in either list.
        List<McpToolDefinition> dynamic = passThroughRegistry.tools().stream()
                .map(McpPassThroughToolRegistry.PassThroughTool::definition)
                .toList();
        return visibilityFilter.visibleFor(principal.scopes(), readonlySupplier.getAsBoolean(), dynamic);
    }

    /** Name resolution across both sources (the registry first: its names are generated). */
    private Optional<McpToolDefinition> resolveDefinition(String name) {
        return passThroughRegistry.byName(name)
                .map(McpPassThroughToolRegistry.PassThroughTool::definition)
                .or(() -> catalog.byName(name));
    }

    private McpSchema.Tool toSchemaTool(McpToolDefinition definition) {
        return McpSchema.Tool.builder()
                .name(definition.name())
                .description(definition.description())
                .inputSchema(jsonMapper, advertiseIdempotencyArgument(definition))
                .build();
    }

    /**
     * Write tools publish the argument channel for their idempotency key next to the header channel:
     * a client must be able to satisfy the guard from the schema it was handed, otherwise the tools
     * it cannot set headers for get a refusal it cannot act on. Read tools are left untouched.
     */
    @SuppressWarnings("unchecked")
    private String advertiseIdempotencyArgument(McpToolDefinition definition) {
        if (!definition.writeTool()) {
            return definition.inputSchemaJson();
        }
        try {
            Map<String, Object> schema = jsonMapper.readValue(definition.inputSchemaJson(), Map.class);
            if (!(schema.get("properties") instanceof Map<?, ?>)) {
                return definition.inputSchemaJson();
            }
            Map<String, Object> properties = (Map<String, Object>) schema.get("properties");
            properties.putIfAbsent(McpIdempotencyKey.ARGUMENT, Map.of(
                    "type", "string",
                    "description", "Idempotency key of a write call: one value per operation (a random string works);"
                            + " repeating the same key returns the first result instead of running again. Clients that"
                            + " cannot set request headers use this argument."));
            return jsonMapper.writeValueAsString(schema);
        } catch (IOException | RuntimeException ex) {
            // A malformed catalog schema must not take the whole tool list down with it.
            log.warn("MCP idempotency argument injection failed tool={} err={}", definition.name(), ex.getMessage());
            return definition.inputSchemaJson();
        }
    }


    private Mono<McpSchema.JSONRPCResponse> handleToolCall(McpSchema.JSONRPCRequest request,
                                                           McpTransportContext ctx) {
        Optional<McpPrincipal> principal = principalOf(ctx);
        if (principal.isEmpty()) {
            return Mono.just(unauthenticated(request));
        }
        McpSchema.CallToolRequest call = jsonMapper.convertValue(request.params(), McpSchema.CallToolRequest.class);
        Set<String> visible = visibleDefinitions(principal.get()).stream()
                .map(McpToolDefinition::name).collect(Collectors.toSet());
        Optional<McpToolDefinition> definition = resolveDefinition(call.name())
                .filter(d -> visible.contains(d.name()));
        if (definition.isEmpty()) {
            return Mono.just(error(request, McpSchema.ErrorCodes.METHOD_NOT_FOUND, TOOL_NOT_FOUND));
        }
        McpToolDefinition tool = definition.get();
        Map<String, Object> supplied = call.arguments() == null ? Map.of() : call.arguments();
        // The idempotency key travels either as the transport header or inside the argument bag: a
        // generic MCP bridge cannot attach per-request headers, so a header-only guard made every
        // write tool unreachable from an agent conversation. Only the channel widens — a keyless
        // write is still refused before the gateway, and the forwarded/audited argument bag keeps
        // nothing but the tool-declared business arguments.
        String idempotencyKey = McpIdempotencyKey.resolve(ctx, supplied);
        Map<String, Object> arguments = McpIdempotencyKey.withoutTransportKeys(supplied);

        String schemaError = validateArguments(tool, arguments);
        if (schemaError != null) {
            return Mono.just(error(request, McpSchema.ErrorCodes.INVALID_PARAMS,
                    "Arguments do not match the tool input schema: " + schemaError));
        }


        long userId = principal.get().userId();
        Long tokenId = principal.get().tokenId();
        // GA1: owner id + token project pin travel together to the gateway gates.
        McpCaller caller = new McpCaller(userId, principal.get().projectScope());
        Optional<McpPassThroughToolRegistry.PassThroughTool> passThrough =
                passThroughRegistry.byName(tool.name());
        if (passThrough.isPresent()) {
            // Catalog-derived read: the door in core decides membership, budget and width, so this
            // face adds no authority of its own — and it can never route a change, because the
            // projection only contains entries the read door already allows.
            long start = System.nanoTime();
            try {
                String json = gateway.invokePassThrough(passThrough.get().endpointKey(),
                        arguments, userId);
                recordCall(userId, tokenId, tool.name(), arguments, start, null);
                return Mono.just(success(request, toolResult(toContentMap(json))));
            } catch (RuntimeException ex) {
                log.warn("MCP pass-through read tool failed tool={} err={}", tool.name(), ex.getMessage());
                recordCall(userId, tokenId, tool.name(), arguments, start, ex.getMessage());
                return Mono.just(success(request, errorResult(ex.getMessage())));
            }
        }
        if (McpToolCatalog.TOOL_TOKENS_USAGE.equals(tool.name())) {
            // Usage numbers describe the token row that presented this very call:
            // nothing here can be pointed at somebody else's ledger, and ownership
            // is re-checked once inside core (S2b door), never twice on this face.
            if (tokenId == null) {
                return Mono.just(error(request, McpSchema.ErrorCodes.INVALID_PARAMS,
                        "tokens.usage reports the usage ledger of the API token presented on this very call, but the"
                                + " authenticated result is not linked to a token row, so no number can be given --"
                                + " confirm the presented credential is an API token created by the platform"));
            }
            long start = System.nanoTime();
            try {
                String json = gateway.tokenUsage(tokenId, userId);
                recordCall(userId, tokenId, tool.name(), arguments, start, null);
                return Mono.just(success(request, toolResult(toContentMap(json))));
            } catch (RuntimeException ex) {
                log.warn("MCP token usage read failed tool={} err={}", tool.name(), ex.getMessage());
                recordCall(userId, tokenId, tool.name(), arguments, start, ex.getMessage());
                return Mono.just(success(request, errorResult(ex.getMessage())));
            }
        }
        if (tool.writeTool()) {
            if (idempotencyKey == null) {
                return Mono.just(error(request, McpSchema.ErrorCodes.INVALID_PARAMS,
                        McpIdempotencyKey.missingKeyMessage()));
            }
            long start = System.nanoTime();
            try {
                Map<String, Object> result = idempotentGuard.execute(
                        JOB_PREFIX + tool.name() + ":" + idempotencyKey,
                        () -> toContentMap(gateway.invoke(tool.name(), arguments, caller)));
                recordCall(userId, tokenId, tool.name(), arguments, start, null);
                return Mono.just(success(request, toolResult(result)));
            } catch (ServiceException ex) {
                log.warn("MCP write tool failed tool={} err={}", tool.name(), ex.getMessage());
                recordCall(userId, tokenId, tool.name(), arguments, start, ex.getMessage());
                return Mono.just(success(request, errorResult(ex.getMessage())));
            } catch (RuntimeException ex) {
                log.warn("MCP write tool failed tool={} err={}", tool.name(), ex.getMessage());
                recordCall(userId, tokenId, tool.name(), arguments, start, ex.getMessage());
                return Mono.just(success(request, errorResult(ex.getMessage())));
            }
        }
        long start = System.nanoTime();
        try {
            String json = gateway.invoke(tool.name(), arguments, caller);
            recordCall(userId, tokenId, tool.name(), arguments, start, null);
            return Mono.just(success(request, toolResult(toContentMap(json))));
        } catch (RuntimeException ex) {
            log.warn("MCP read tool failed tool={} err={}", tool.name(), ex.getMessage());
            recordCall(userId, tokenId, tool.name(), arguments, start, ex.getMessage());
            return Mono.just(success(request, errorResult(ex.getMessage())));
        }
    }


    
    private void recordCall(long actorId, Long apiTokenId, String toolName,
                            Map<String, Object> arguments, long startNanos, String error) {
        long durationMs = (System.nanoTime() - startNanos) / 1_000_000;
        String digest;
        try {
            digest = jsonMapper.writeValueAsString(arguments);
        } catch (Exception ex) {
            digest = String.valueOf(arguments);
        }
        McpInvocationRemoteInput row = error == null
                ? McpInvocationRemoteInput.ok(actorId, apiTokenId, toolName, durationMs, digest)
                : McpInvocationRemoteInput.fail(actorId, apiTokenId, toolName, durationMs, error, digest);
        recordClient.record(List.of(row));
    }


    private String validateArguments(McpToolDefinition tool, Map<String, Object> arguments) {
        JsonSchemaValidator.ValidationResponse response =
                schemaValidator.validate(parseSchemaMap(tool.inputSchemaJson()), arguments);
        return response.valid() ? null : response.errorMessage();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseSchemaMap(String schemaJson) {
        try {
            return jsonMapper.readValue(schemaJson, Map.class);
        } catch (Exception ex) {
            throw new IllegalStateException("Tool input schema parsing failed (catalog self-check should make this unreachable)", ex);
        }
    }


    
    @SuppressWarnings("unchecked")
    private Map<String, Object> toContentMap(String json) {
        try {
            Object parsed = jsonMapper.readValue(json, Object.class);
            return parsed instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of("result", parsed);
        } catch (Exception ex) {
            return Map.of("raw", json == null ? "" : json);
        }
    }

    private McpSchema.CallToolResult toolResult(Map<String, Object> structured) {
        try {
            return new McpSchema.CallToolResult(
                    List.of(new McpSchema.TextContent(jsonMapper.writeValueAsString(structured))),
                    false, structured);
        } catch (Exception ex) {
            return new McpSchema.CallToolResult(String.valueOf(structured), false);
        }
    }

    private McpSchema.CallToolResult errorResult(String message) {
        return new McpSchema.CallToolResult(
                List.of(new McpSchema.TextContent("Execution failed: " + (message == null ? "unknown error" : message))), true);
    }


    private static Optional<McpPrincipal> principalOf(McpTransportContext ctx) {
        Object value = ctx == null ? null : ctx.get(McpContextKeys.PRINCIPAL);
        return value instanceof McpPrincipal principal ? Optional.of(principal) : Optional.empty();
    }

    private static McpSchema.JSONRPCResponse unauthenticated(McpSchema.JSONRPCRequest request) {
        return error(request, McpSchema.ErrorCodes.INVALID_REQUEST,
                "Missing authentication context: call the /mcp endpoint with a Bearer API token");
    }

    private static McpSchema.JSONRPCResponse success(McpSchema.JSONRPCRequest request, Object result) {
        return new McpSchema.JSONRPCResponse(McpSchema.JSONRPC_VERSION, request.id(), result, null);
    }

    private static McpSchema.JSONRPCResponse error(McpSchema.JSONRPCRequest request, int code, String message) {
        return new McpSchema.JSONRPCResponse(McpSchema.JSONRPC_VERSION, request.id(), null,
                new McpSchema.JSONRPCResponse.JSONRPCError(code, message, null));
    }

    
    static String idempotentKeyForTest(String toolName, String idempotencyKey) {
        return JOB_PREFIX + toolName + ":" + idempotencyKey;
    }
}
