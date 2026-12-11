package com.sixbean.testpike.api.mcp.domain.component;

import java.util.List;
import java.util.Set;


public class McpToolVisibilityFilter {

    private final McpToolCatalog catalog;

    public McpToolVisibilityFilter(McpToolCatalog catalog) {
        this.catalog = catalog;
    }
    
    public List<McpToolDefinition> visibleFor(List<String> scopes, boolean readonly) {
        return visibleFor(scopes, readonly, List.of(), null);
    }

    public List<McpToolDefinition> visibleFor(List<String> scopes, boolean readonly,
                                              List<McpToolDefinition> extra) {
        return visibleFor(scopes, readonly, extra, null);
    }

    /**
     * Same convergence applied to a dynamically supplied family (the pass-through tools).
     *
     * <p>The extra list is an input, not a second pipeline: one filter decides visibility for
     * everything on the wire, so a family added later can never smuggle past the scope or read-only
     * rules by having its own copy of them.
     *
     * <p>The allowlist is the per-token tool pin (reported gap 3): null leaves the scope-expanded
     * result untouched, a list intersects it by tool name. The pin only ever removes rows — an
     * allowlist tick for a tool the scopes do not reach cannot widen the token.
     */
    public List<McpToolDefinition> visibleFor(List<String> scopes, boolean readonly,
                                              List<McpToolDefinition> extra, List<String> allowlist) {
        Set<String> granted = effectiveScopes(scopes);
        Set<String> pinned = allowlist == null ? null : Set.copyOf(allowlist);
        List<McpToolDefinition> merged = new java.util.ArrayList<>(catalog.all());
        merged.addAll(extra == null ? List.of() : extra);
        return merged.stream()
                .filter(t -> grants(granted, t.requiredScope()))
                .filter(t -> !(readonly && t.writeTool()))
                .filter(t -> pinned == null || pinned.contains(t.name()))
                .sorted(java.util.Comparator.comparing(McpToolDefinition::name))
                .toList();
    }

    /**
     * One granted entry addresses a tool when it names the tool's scope exactly, or when it is a
     * family wildcard whose family contains that scope: mcp.* covers the whole face, mcp.review.*
     * also covers sub-scope rows such as mcp.review.confirm. The token write path validates this
     * grammar before storing (core McpScopeRule), so an unusable wildcard cannot reach here.
     */
    private static boolean grants(Set<String> granted, String requiredScope) {
        if (granted.contains(requiredScope)) {
            return true;
        }
        for (String entry : granted) {
            if (entry == null || !entry.endsWith(".*")) {
                continue;
            }
            String family = entry.substring(0, entry.length() - 2);
            if (family.isEmpty() || requiredScope == null) {
                continue;
            }
            if (requiredScope.equals(family) || requiredScope.startsWith(family + ".")) {
                return true;
            }
        }
        return false;
    }

    /**
     * Tokens that carry any mcp scope also reach the discovery family: without it an agent that
     * holds one narrow scope cannot even learn what that scope addresses. The widening is keyed on
     * the scope name only - no second name list of discovery tools lives here, and no other family
     * widens, because each of those stays keyed on its own scope. A token outside the mcp scope
     * family sees nothing on this face, discovery included.
     */
    private static Set<String> effectiveScopes(List<String> scopes) {
        Set<String> granted = new java.util.HashSet<>(scopes == null ? List.of() : scopes);
        boolean carriesMcpScope = granted.stream()
                .anyMatch(scope -> scope != null && scope.startsWith(McpToolCatalog.SCOPE_PREFIX));
        if (carriesMcpScope) {
            granted.add(McpToolCatalog.SCOPE_DISCOVER);
        }
        return Set.copyOf(granted);
    }
}
