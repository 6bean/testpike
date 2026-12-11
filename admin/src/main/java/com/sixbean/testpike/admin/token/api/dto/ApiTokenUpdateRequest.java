package com.sixbean.testpike.admin.token.api.dto;

import java.time.LocalDateTime;

/**
 * Second-edit request for one API token (the secret is never addressable on
 * this face; rotation is a dedicated verb). Validation single source is core.
 *
 * @param name display alias shown in token lists
 * @param scopes comma-separated scope set restricted to the mcp. family and ci
 * @param expiresAt expiry instant; null means the token never expires
 * @param projectScope comma-separated numeric project ids; null/blank = unrestricted
 * @param tools comma-separated registered MCP tool names; null/blank = full
 * scope-expanded set (an explicit empty pick is blocked client-side because the
 * write face stores blank as no-pin, which would silently widen access)
 */
public record ApiTokenUpdateRequest(String name, String scopes, LocalDateTime expiresAt,
                                    String projectScope, String tools) {
}
