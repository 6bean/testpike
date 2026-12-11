package com.sixbean.testpike.core.token.api.dto;

import java.time.LocalDateTime;

/**
 * Second-edit face of an API token (name / scopes / expiry / project pin).
 * The secret is intentionally not addressable here: rotating the plaintext is
 * a dedicated verb, so an edit never invalidates consumers by accident.
 *
 * @param name display alias shown in token lists (required, trimmed)
 * @param scopes comma-separated scope set restricted to the mcp. family and ci
 * @param expiresAt expiry instant; null means the token never expires
 * @param projectScope comma-separated numeric project ids the token is pinned
 * to; null/blank = unrestricted (owner-membership check only)
 * @param tools comma-separated registered MCP tool names; null/blank = the
 * token goes scope-wide again (the allowlist is replaced, never merged)
 */
public record ApiTokenUpdateInput(
        String name,
        String scopes,
        LocalDateTime expiresAt,
        String projectScope,
        String tools) {

    /** Pre-allowlist shape: an edit that leaves the token scope-wide (tools null). */
    public ApiTokenUpdateInput(String name, String scopes, LocalDateTime expiresAt,
                               String projectScope) {
        this(name, scopes, expiresAt, projectScope, null);
    }
}
