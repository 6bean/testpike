package com.sixbean.testpike.api.mcp.domain.component;

import com.sixbean.testpike.api.mcp.infrastructure.remote.McpPassThroughRemoteTool;
import com.sixbean.testpike.api.mcp.infrastructure.remote.McpToolGateway;
import com.sixbean.testpike.api.mcp.infrastructure.remote.RestCoreConfigClient;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The pass-through tool family on the external MCP face: names and schemas that come from core's
 * interface catalog instead of from a list kept in this module.
 *
 * <p>The refreshed snapshot and its degraded behaviour live in {@link ToolFaceSnapshot}, shared
 * with the registry-backed family so the two faces cannot drift apart.
 */
@Component
public class McpPassThroughToolRegistry {

    /** Every pass-through tool is a read tool, so one scope governs the whole family. */
    public static final String REQUIRED_SCOPE = McpToolCatalog.SCOPE_READ;

    /** Name prefix kept in the projected names by core; used only for routing decisions. */
    private static final String NAME_PREFIX = "api_";

    /** Refresh window of the tool face, read hot from the platform's own governance key. */
    public static final String KEY_REFRESH_SECONDS = "mcp.api-access.refresh-seconds";
    private static final long DEFAULT_REFRESH_SECONDS = 300L;

    private final McpToolGateway gateway;
    private final ToolFaceSnapshot<PassThroughTool> face;

    public McpPassThroughToolRegistry(McpToolGateway gateway, RestCoreConfigClient configClient) {
        this.gateway = gateway;
        // The same reader every other MCP limit uses: a second config path here would drift the day
        // the key's spelling or fallback changes.
        this.face = new ToolFaceSnapshot<>(this::fetch, PassThroughTool::name,
                configClient.secondsSupplier(KEY_REFRESH_SECONDS, DEFAULT_REFRESH_SECONDS));
    }

    /** Currently known tools, stably ordered by name (the wire list must not shuffle). */
    public List<PassThroughTool> tools() {
        return face.values().values().stream()
                .sorted(java.util.Comparator.comparing(PassThroughTool::name))
                .toList();
    }

    /** Resolve one name to its catalog entry (empty = not a pass-through tool, or unknown). */
    public Optional<PassThroughTool> byName(String name) {
        if (name == null || !name.startsWith(NAME_PREFIX)) {
            return Optional.empty();
        }
        return face.byKey(name);
    }

    private List<PassThroughTool> fetch() {
        List<McpPassThroughRemoteTool> fetched = gateway.listPassThroughTools();
        List<PassThroughTool> out = new ArrayList<>();
        for (McpPassThroughRemoteTool row : fetched) {
            if (row.name() == null || row.name().isBlank() || row.endpointKey().isBlank()) {
                continue;
            }
            out.add(new PassThroughTool(row.name(),
                    new McpToolDefinition(row.name(), row.description(), false, REQUIRED_SCOPE,
                            row.inputSchemaJson()),
                    row.endpointKey()));
        }
        return out;
    }

    /**
     * One external tool: the MCP definition plus the catalog key its call must be routed to.
     *
     * @param name        tool name on the wire
     * @param definition  definition handed to tools/list (read-only, scope mcp.read)
     * @param endpointKey catalog key handed to the pass-through read door
     */
    public record PassThroughTool(String name, McpToolDefinition definition, String endpointKey) {
    }
}
