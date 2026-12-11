package com.sixbean.testpike.api.mcp.domain.component;

import com.sixbean.testpike.api.mcp.infrastructure.remote.McpCapabilityDiscoveryClient;
import com.sixbean.testpike.api.mcp.infrastructure.remote.McpCapabilityInvokeClient;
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
import java.util.MissingResourceException;
import java.util.Map;
import java.util.Optional;
import java.util.ResourceBundle;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;


public class McpServerHandler implements McpStatelessServerHandler {

    private static final Logger log = LoggerFactory.getLogger(McpServerHandler.class);

    
    private static final String JOB_PREFIX = "mcp:";

    /** Single dictionary of the sentences keyed refusals from the read door render with. */
    private static final String READ_REFUSAL_BUNDLE = "locales.api-access-read";

 
    private static final String TOOL_NOT_FOUND = "Tool not found, or access forbidden for the presented API token";

    /** One registered route that calls any capability by its stable key. */
    static final String TOOL_INVOKE_CAPABILITY = "invoke_capability";
    private static final String ARG_CAPABILITY_KEY = "capability_key";
    private static final String ARG_ARGUMENTS = "arguments";

    private final McpToolCatalog catalog;
    private final McpToolVisibilityFilter visibilityFilter;
    private final McpPassThroughToolRegistry passThroughRegistry;
    private final McpJsonMapper jsonMapper;
    private final JsonSchemaValidator schemaValidator;
    private final BooleanSupplier readonlySupplier;
    private final McpToolGateway gateway;
    private final IdempotentGuard idempotentGuard;
    private final ToolInvocationRecordClient recordClient;
    private final McpCapabilityDiscoveryClient discoveryClient;
    private final McpCapabilityInvokeClient invokeClient;

    public McpServerHandler(McpToolCatalog catalog, McpToolVisibilityFilter visibilityFilter,
                            McpPassThroughToolRegistry passThroughRegistry,
                            McpJsonMapper jsonMapper, JsonSchemaValidator schemaValidator,
                            BooleanSupplier readonlySupplier, McpToolGateway gateway,
                            IdempotentGuard idempotentGuard,
                            ToolInvocationRecordClient recordClient,
                            McpCapabilityDiscoveryClient discoveryClient,
                            McpCapabilityInvokeClient invokeClient) {
        this.catalog = catalog;
        this.visibilityFilter = visibilityFilter;
        this.passThroughRegistry = passThroughRegistry;
        this.jsonMapper = jsonMapper;
        this.schemaValidator = schemaValidator;
        this.readonlySupplier = readonlySupplier;
        this.gateway = gateway;
        this.idempotentGuard = idempotentGuard;
        this.recordClient = recordClient;
        this.discoveryClient = discoveryClient;
        this.invokeClient = invokeClient;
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
        if (tools.isEmpty()) {
            // Silent-zero faces were the reported symptom: the empty list is honestly empty,
            // but the caller still needs the actionable reason, so the result carries a
            // _meta hint naming the grants, the served families and the repair path.
            return Mono.just(success(request, new McpSchema.ListToolsResult(tools, null,
                    Map.of("testPike/empty-face", emptyFaceHint(principal.get())))));
        }
        return Mono.just(success(request, new McpSchema.ListToolsResult(tools, null)));
    }

    private String emptyFaceHint(McpPrincipal principal) {
        String families = java.util.stream.Stream.concat(
                        passThroughRegistry.tools().stream()
                                .map(t -> t.definition().requiredScope()),
                        catalog.all().stream().map(McpToolDefinition::requiredScope))
                .distinct().sorted().collect(java.util.stream.Collectors.joining(", "));
        return "granted scopes [" + String.join(", ", principal.scopes())
                + "] address none of the served scope families [" + families
                + "]. Grant a family scope or the mcp.* wildcard to this API token"
                + " (console: API Token view/edit) and retry tools/list.";
    }

    private List<McpToolDefinition> visibleDefinitions(McpPrincipal principal) {
        // Static registry plus the catalog-derived family, all through the same filter: a scope that
        // cannot see reads sees neither, a read-only token sees no writes in either list, and a
        // token pinned to checked tools sees the scope expansion intersected with that pin.
        List<McpToolDefinition> dynamic = passThroughRegistry.tools().stream()
                .map(McpPassThroughToolRegistry.PassThroughTool::definition)
                .toList();
        return visibilityFilter.visibleFor(principal.scopes(), readonlySupplier.getAsBoolean(),
                dynamic, principal.tools());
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
        Optional<McpToolDefinition> resolvable = resolveDefinition(call.name());
        if (resolvable.isPresent() && !visible.contains(call.name())
                && principal.get().tools() != null && !principal.get().tools().contains(call.name())) {
            // The tool exists and the scopes would reach it; only this token's checked-tool pin
            // hides it, so the refusal names the tool and the fix path (reported gap 3, R63)
            // on both locale tracks like every other in-session MCP copy.
            return Mono.just(error(request, McpSchema.ErrorCodes.METHOD_NOT_FOUND,
                    McpReceiptCopy.allowlistRefusal(call.name(), org.springframework.context.i18n
                            .LocaleContextHolder.getLocale().toLanguageTag())));
        }
        Optional<McpToolDefinition> definition = resolvable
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

        return dispatchResolvedTool(request, principal.get(), tool, arguments, idempotencyKey);
    }

    /**
     * Run one resolved tool through the single tool route.
     *
     * <p>Both entry paths end here: a direct tools/call, and a key-addressed call that core routes
     * back by tool name. Keeping one route means a write keeps exactly one execution path — the one
     * that owns its idempotency guard, its gateway call, its draft ticket and its invocation record.
     */
    private Mono<McpSchema.JSONRPCResponse> dispatchResolvedTool(McpSchema.JSONRPCRequest request,
                                                                 McpPrincipal principal,
                                                                 McpToolDefinition tool,
                                                                 Map<String, Object> arguments,
                                                                 String idempotencyKey) {
        String schemaError = validateArguments(tool, arguments);
        if (schemaError != null) {
            return Mono.just(error(request, McpSchema.ErrorCodes.INVALID_PARAMS,
                    "Arguments do not match the tool input schema: " + schemaError));
        }

        long userId = principal.userId();
        Long tokenId = principal.tokenId();
        // GA1: owner id + token project pin travel together to the gateway gates.
        McpCaller caller = new McpCaller(userId, principal.projectScope());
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
        if (TOOL_INVOKE_CAPABILITY.equals(tool.name())) {
            // Key addressing answers through core's single authority gate: this face asks which
            // channel runs the addressed capability, then either executes the read route named by
            // the verdict or hands the plain-language answer back untouched.
            return dispatchInvokeCapability(request, principal, arguments, userId, tokenId, idempotencyKey);
        }
        if (McpToolCatalog.SCOPE_DISCOVER.equals(tool.requiredScope())) {
            // Discovery answers come straight from the registry behind core's doors: the local
            // snapshot carries neither the domain nor the page anchor these tools are asked for.
            long start = System.nanoTime();
            List<String> scopes = principal.scopes();
            try {
                String json = discoveryClient.serve(tool.name(), arguments, scopes);
                recordCall(userId, tokenId, tool.name(), arguments, start, null);
                return Mono.just(success(request, toolResult(toContentMap(json))));
            } catch (RuntimeException ex) {
                log.warn("MCP capability discovery tool failed tool={} err={}", tool.name(), ex.getMessage());
                recordCall(userId, tokenId, tool.name(), arguments, start, ex.getMessage());
                return Mono.just(success(request, errorResult(discoveryFailure(tool.name(), arguments, ex))));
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
        if (!gateway.routes(tool.name())) {
            // A registry-backed row this face does not run itself: the advertised name must stay
            // callable, so it rides core's single key-addressed door -- the same authority that
            // answers invoke_capability -- instead of falling off the legacy route table into an
            // unknown-tool dead end (the reported gap).
            return dispatchCapabilityByName(request, principal, tool, arguments, userId, tokenId);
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


    
    /**
     * Route one key-addressed call through core's single invoke door. The door owns resolution,
     * scopes, exposure and the read channel; this face only renders the answer it returns, so a
     * read performed here cannot diverge from a read performed anywhere else.
     */
    private Mono<McpSchema.JSONRPCResponse> dispatchInvokeCapability(McpSchema.JSONRPCRequest request,
                                                                     McpPrincipal principal,
                                                                     Map<String, Object> arguments,
                                                                     long userId, Long tokenId,
                                                                     String idempotencyKey) {
        Object rawKey = arguments.get(ARG_CAPABILITY_KEY);
        String capabilityKey = rawKey == null ? "" : String.valueOf(rawKey).trim();
        long start = System.nanoTime();
        McpCapabilityInvokeClient.Invocation answer;
        try {
            answer = invokeClient.invoke(capabilityKey, innerArguments(arguments),
                    principal.scopes(), firstProjectPin(principal.projectScope()), userId, null);
        } catch (RuntimeException ex) {
            log.warn("MCP capability invoke failed key={} err={}", capabilityKey, ex.getMessage());
            recordCall(userId, tokenId, TOOL_INVOKE_CAPABILITY, arguments, start, ex.getMessage());
            return Mono.just(success(request, errorResult(invokeVerdictFailure(capabilityKey, ex))));
        }
        if (McpCapabilityInvokeClient.Invocation.ACTION_READ.equals(answer.action())) {
            if (!answer.served()) {
                recordCall(userId, tokenId, TOOL_INVOKE_CAPABILITY, arguments, start, answer.reason());
                return Mono.just(success(request, errorResult(readBlocked(capabilityKey, answer))));
            }
            recordCall(userId, tokenId, TOOL_INVOKE_CAPABILITY, arguments, start, null);
            return Mono.just(success(request, toolResult(toContentMap(answer.dataJson()))));
        }
        if (McpCapabilityInvokeClient.Invocation.ACTION_TOOL_NAME.equals(answer.action())) {
            Optional<McpToolDefinition> named = routableToolByName(capabilityKey, principal);
            if (named.isPresent()) {
                // The named tool is the one door that owns this write: it carries the idempotency
                // guard and answers with the draft ticket that the caller confirms through the
                // existing confirm door, so the key address never grows a write executor of its own.
                return dispatchResolvedTool(request, principal, named.get(),
                        innerArguments(arguments), idempotencyKey);
            }
        }
        // Data-changing and refused answers both end here unless the named tool is reachable: nothing
        // runs on the addressing face itself. The message core returned already names the tool route
        // or the reason, so it is passed on unchanged rather than rephrased into a second wording of
        // the same rule.
        recordCall(userId, tokenId, TOOL_INVOKE_CAPABILITY, arguments, start, answer.message());
        return Mono.just(success(request, errorResult(answer.message())));
    }

    /**
     * Run one by-name call of a registry row through core's single key-addressed door. One door,
     * one answer shape: a served read renders the door payload, a blocked read keeps the recovery
     * pointers, a refusal keeps core's reason. The tool-name verdict needs special handling here --
     * it points back at the name that just arrived, so answering it verbatim would be the dead end
     * this branch exists to remove.
     */
    private Mono<McpSchema.JSONRPCResponse> dispatchCapabilityByName(McpSchema.JSONRPCRequest request,
                                                                     McpPrincipal principal,
                                                                     McpToolDefinition tool,
                                                                     Map<String, Object> arguments,
                                                                     long userId, Long tokenId) {
        long start = System.nanoTime();
        McpCapabilityInvokeClient.Invocation answer;
        try {
            answer = invokeClient.invoke(tool.name(), arguments, principal.scopes(),
                    firstProjectPin(principal.projectScope()), userId, null);
        } catch (RuntimeException ex) {
            log.warn("MCP by-name capability call failed tool={} err={}", tool.name(), ex.getMessage());
            recordCall(userId, tokenId, tool.name(), arguments, start, ex.getMessage());
            return Mono.just(success(request, errorResult(invokeVerdictFailure(tool.name(), ex))));
        }
        if (McpCapabilityInvokeClient.Invocation.ACTION_READ.equals(answer.action())) {
            if (!answer.served()) {
                recordCall(userId, tokenId, tool.name(), arguments, start, answer.reason());
                return Mono.just(success(request, errorResult(readBlocked(tool.name(), answer))));
            }
            recordCall(userId, tokenId, tool.name(), arguments, start, null);
            return Mono.just(success(request, toolResult(toContentMap(answer.dataJson()))));
        }
        if (McpCapabilityInvokeClient.Invocation.ACTION_TOOL_NAME.equals(answer.action())) {
            // Verdict loopback guard: the named route is this very call, so the answer states the
            // write rule and the channels that exist on this face instead of recursing.
            recordCall(userId, tokenId, tool.name(), arguments, start, answer.message());
            return Mono.just(success(request, errorResult(namedWriteGuidance(tool))));
        }
        recordCall(userId, tokenId, tool.name(), arguments, start, answer.message());
        return Mono.just(success(request, errorResult(answer.message())));
    }

    /**
     * A by-name write is refused with the channel that settles writes, not with a pointer back at
     * the call that arrived: the agent already holds this tool name, so the refusal explains the
     * rule and the entries that work today (the draft confirmation tool, the discovery calls) and
     * where the change lands meanwhile.
     */
    private static String namedWriteGuidance(McpToolDefinition tool) {
        return "Tool '" + tool.name() + "' changes data, so this face never runs it inline: a write"
                + " settles through a draft ticket confirmed with the mcp.review.confirm tool, and no"
                + " draft channel is registered for this tool name yet. Apply the change on the"
                + " platform's case pages in the meantime, or ask an operator to register a draft"
                + " route for this capability; call describe_capability to see what this name"
                + " exposes today.";
    }

    /**
     * The named tool a key-addressed write is routed back to, or empty when this face cannot reach
     * it. The name must resolve to a tool the presented token can see, and the addressing route
     * itself is never returned: it would call itself with the same key.
     */
    private Optional<McpToolDefinition> routableToolByName(String name, McpPrincipal principal) {
        if (name == null || name.isBlank() || TOOL_INVOKE_CAPABILITY.equals(name)) {
            return Optional.empty();
        }
        Set<String> visible = visibleDefinitions(principal).stream()
                .map(McpToolDefinition::name).collect(Collectors.toSet());
        return resolveDefinition(name).filter(definition -> visible.contains(definition.name()));
    }

    /**
     * A read that answered but ran nothing must leave the caller able to act: name the key and the
     * route, say why nothing ran, and point at the calls that show what the key exposes today.
     * A refusal that travels keyed (the unparseable-answer shape) is rendered here from the
     * consumer-side dictionary, so the agent-facing wording stays English on this technical face
     * without either service carrying a second literal of the same sentence.
     */
    private static String readBlocked(String capabilityKey,
                                      McpCapabilityInvokeClient.Invocation answer) {
        String endpoint = answer.endpointKey() == null || answer.endpointKey().isBlank()
                ? "its declared route" : answer.endpointKey();
        String reason = answer.reason() == null || answer.reason().isBlank()
                ? keyedReason(answer.refusal()) : answer.reason();
        return "Capability '" + capabilityKey + "' did not run on " + endpoint + ": " + reason
                + ". Retry once; if it repeats, call describe_capability for this key to see the"
                + " scope and route it exposes today, and list_capabilities for the keys this token"
                + " may address.";
    }

    /**
     * Render a keyed refusal's sentence from the single dictionary of this face. An unregistered
     * key still names itself rather than collapsing to the no-reason wording, so a missing entry
     * reads as a gap in this file instead of a silent blank.
     */
    private static String keyedReason(com.sixbean.testpike.common.exception.RefusalKey refusal) {
        if (refusal == null || refusal.key() == null || refusal.key().isBlank()) {
            return "the read channel gave no reason";
        }
        try {
            String pattern = ResourceBundle.getBundle(READ_REFUSAL_BUNDLE).getString(refusal.key());
            Object[] params = refusal.params() == null ? new Object[0]
                    : java.util.Arrays.stream(refusal.params())
                            .map(value -> value == null ? "" : String.valueOf(value))
                            .toArray();
            return new java.text.MessageFormat(pattern).format(params);
        } catch (MissingResourceException ex) {
            return "the read channel refused with unregistered key " + refusal.key();
        }
    }

    /** Inner argument bag of the addressed capability; absent means the capability takes none. */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> innerArguments(Map<String, Object> arguments) {
        Object inner = arguments.get(ARG_ARGUMENTS);
        return inner instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
    }

    /** First numeric project pin of the token, or null when the token is unrestricted. */
    private static Long firstProjectPin(List<String> projectScope) {
        if (projectScope == null) {
            return null;
        }
        for (String entry : projectScope) {
            if (entry == null || entry.isBlank()) {
                continue;
            }
            try {
                return Long.valueOf(entry.trim());
            } catch (NumberFormatException ignored) {
                // A pin that is not a number carries no project for this call; skip it.
            }
        }
        return null;
    }

    /**
     * A verdict door failure must leave the caller able to act: name the key, say what failed, and
     * point at the calls that show working keys.
     */
    private static String invokeVerdictFailure(String capabilityKey, RuntimeException ex) {
        String key = capabilityKey.isBlank() ? "(empty)" : capabilityKey;
        return "Capability '" + key + "' could not be routed ("
                + (ex.getMessage() == null ? "no reason returned" : ex.getMessage())
                + "). Retry the same call; if it keeps failing, call list_capabilities to confirm the"
                + " key still exists, and check that the core service behind core.base-url is reachable.";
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

    /**
     * A discovery refusal must leave the agent able to act: name the key that was asked for, say why
     * it was refused, and point at the two calls that produce a working key. A bare "not found"
     * leaves the caller guessing, which is the very state this family exists to remove.
     */
    private static String discoveryFailure(String toolName, Map<String, Object> arguments,
                                           RuntimeException ex) {
        Object key = arguments.get("capabilityKey");
        if (key != null && !String.valueOf(key).isBlank()) {
            return "Capability '" + key + "' is not addressable with this token: no active capability row"
                    + " carries that key, or none of the scopes this token holds grants it. Call"
                    + " search_capabilities with a keyword of the name you meant, or list_capabilities to see"
                    + " the keys this token may address.";
        }
        return "Capability call " + toolName + " could not be answered by the platform registry ("
                + (ex.getMessage() == null ? "no reason returned" : ex.getMessage())
                + "). Retry the same call; if it keeps failing, check that the core service behind"
                + " core.base-url is reachable.";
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
