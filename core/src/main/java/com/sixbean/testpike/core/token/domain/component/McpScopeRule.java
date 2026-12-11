package com.sixbean.testpike.core.token.domain.component;

import java.util.List;

/**
 * Token scope grammar, single source for every consumer that must decide whether a
 * literal belongs to the scope domain: the token write path (creation and editing)
 * and the capability registry validator both read this class, so a future widening
 * of the grammar cannot land on one face only.
 *
 * <p>KNOWN_SCOPES is the closed vocabulary of scopes the tool face serves today.
 * A capability registration batch that introduces a new scope family adds its exact
 * value here in the same commit, so token validation and the tool face can never
 * drift apart silently.
 */
public final class McpScopeRule {

    /** Prefix every capability scope carries; the CI trigger literal is the only sibling. */
    public static final String SCOPE_PREFIX = "mcp.";

    /** CI/CD trigger scope literal, outside the MCP family but inside the token domain. */
    public static final String SCOPE_CI = "ci";

    /** Wildcard tail: an entry ending with it addresses its whole family, sub-scopes included. */
    public static final String WILDCARD_SUFFIX = ".*";

    /** Closed vocabulary of exact scope values served by the tool face (registry rows). */
    public static final List<String> KNOWN_SCOPES = List.of(
            "mcp.read", "mcp.case", "mcp.mock", "mcp.doc", "mcp.gen", "mcp.script",
            "mcp.review", "mcp.review.confirm", "mcp.exec", "mcp.discover", "mcp.requirement");

    private McpScopeRule() {
    }

    /** True when the literal sits inside the MCP family (prefix present and non-empty tail). */
    public static boolean isMcpScope(String scope) {
        return scope != null && scope.startsWith(SCOPE_PREFIX) && scope.length() > SCOPE_PREFIX.length();
    }

    /** True when the literal belongs to the whole token scope domain. */
    public static boolean isLegalScope(String scope) {
        return isMcpScope(scope) || SCOPE_CI.equals(scope);
    }

    /** Exact membership in the served vocabulary - no wildcards, no unknown tails. */
    public static boolean isKnownScope(String scope) {
        return KNOWN_SCOPES.contains(scope);
    }

    /**
     * True when the literal is {@code <family>.*} and at least one served scope sits inside that
     * family (the family root itself or a sub-scope like mcp.review.confirm under mcp.review).
     * A wildcard over a family nobody serves addresses no tool, so it must never be storable.
     */
    public static boolean isFamilyWildcard(String scope) {
        if (scope == null || !scope.endsWith(WILDCARD_SUFFIX)) {
            return false;
        }
        String family = scope.substring(0, scope.length() - WILDCARD_SUFFIX.length());
        return KNOWN_SCOPES.stream().anyMatch(k -> k.equals(family) || k.startsWith(family + "."));
    }

    /**
     * Grammar for one entry of a token's scopes column: the CI literal, an exact served scope,
     * or a wildcard over a family that actually exists. This is what the token write path checks,
     * closing the silent zero-tool window the reported failure came from.
     */
    public static boolean isTokenScopeLegal(String scope) {
        return SCOPE_CI.equals(scope) || isKnownScope(scope) || isFamilyWildcard(scope);
    }

    /** Comma-joined vocabulary for reject messages (R63: name the legal set, not just the failure). */
    public static String legalScopeCatalogText() {
        return String.join(", ", KNOWN_SCOPES) + ", " + SCOPE_CI;
    }
}
