package com.sixbean.testpike.api.mcp.domain.component;

import java.util.List;
import java.util.Optional;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * The tool face handed to agents: definitions come from the capability registry rows core serves,
 * never from a list kept in this module.
 *
 * <p>Mock self-serve family: list/inspect reads ride mcp.read, create_stub/publish writes ride a
 * dedicated mcp.mock scope so an agent can verify its own mocks without holding publish power.
 *
 * <p>The refreshed snapshot and its degraded behaviour live in {@link ToolFaceSnapshot}, shared
 * with the pass-through family so the two faces cannot drift apart.
 */
public class McpToolCatalog {

    /** Prefix every tool scope shares; the token value domain accepts any mcp.* literal. */
    public static final String SCOPE_PREFIX = "mcp.";

    public static final String SCOPE_CASE = "mcp.case";
    public static final String SCOPE_READ = "mcp.read";
    /**
     * Mock-family scope: grants the two mock write tools only - read-side mock visibility stays
     * under mcp.read so agents can self-serve inspection without publish power.
     */
    public static final String SCOPE_MOCK = "mcp.mock";
    /**
     * Document-channel scope: doc.upload/doc_task.poll/doc_task.cancel ride this scope; the token
     * value domain already accepts any mcp.* literal, so validation needs no change.
     */
    public static final String SCOPE_DOC = "mcp.doc";
    /**
     * Discovery scope: the three tools that answer "what may this token address" (list, search,
     * describe). Any token carrying an mcp scope can reach them, because an agent that cannot ask
     * is an agent that cannot work - see {@link McpToolVisibilityFilter}.
     */
    public static final String SCOPE_DISCOVER = "mcp.discover";
    /** Generation-trigger scope: gen.cases_from_requirement. */
    public static final String SCOPE_GEN = "mcp.gen";
    /** Script write-back scope: script.writeback drafts. */
    public static final String SCOPE_SCRIPT = "mcp.script";
    /**
     * In-session confirmation scope: mcp.review.confirm settles pending drafts inside the agent
     * conversation - no platform login needed.
     */
    public static final String SCOPE_REVIEW = "mcp.review";
    /**
     * Execution-channel scope: exec.run / exec.status / exec.cancel / report.fetch. The scope
     * value domain already accepts any mcp.* literal, so token validation needs no change.
     */
    public static final String SCOPE_EXEC = "mcp.exec";

    /**
     * Per-token usage read face. Dispatched locally by name in the server handler - its only input
     * is the token row the call itself presented, so no core endpoint is involved.
     */
    public static final String TOOL_TOKENS_USAGE = "tokens.usage";

    /** Refresh window of the tool face, read hot from the platform's own governance key. */
    public static final String KEY_REFRESH_SECONDS = "mcp.capability.refresh-seconds";
    public static final long DEFAULT_REFRESH_SECONDS = 300L;

    private final ToolFaceSnapshot<McpToolDefinition> face;

    public McpToolCatalog(Supplier<List<McpToolDefinition>> source, LongSupplier refreshSeconds) {
        this.face = new ToolFaceSnapshot<>(source, McpToolDefinition::name, refreshSeconds);
    }

    /** Currently known tools, stably ordered by name (the wire list must not shuffle). */
    public List<McpToolDefinition> all() {
        return face.values().values().stream()
                .sorted(java.util.Comparator.comparing(McpToolDefinition::name))
                .toList();
    }

    /** Resolve one name to its definition (empty = unknown tool on this face). */
    public Optional<McpToolDefinition> byName(String name) {
        return face.byKey(name);
    }
}
