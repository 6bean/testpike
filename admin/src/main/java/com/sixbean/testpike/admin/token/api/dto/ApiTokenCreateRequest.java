package com.sixbean.testpike.admin.token.api.dto;

import java.time.LocalDateTime;

/**
 *
 * @param projectScope GA1 comma-separated numeric project ids to pin the token
 * to; null/blank = unrestricted (validation single source is core)
 * @param tools        comma-separated registered MCP tool names the token may
 * call; null/blank = full scope-expanded set (registration lookup is core)
 */
public record ApiTokenCreateRequest(String name, String scopes, LocalDateTime expiresAt,
                                    String projectScope, String tools) {

    /** Pre-GA1 three-field shape: no project pin, no tool pin. */
    public ApiTokenCreateRequest(String name, String scopes, LocalDateTime expiresAt) {
        this(name, scopes, expiresAt, null, null);
    }

    /** Pre-tool-pin four-field shape: no tool pin. */
    public ApiTokenCreateRequest(String name, String scopes, LocalDateTime expiresAt,
                                 String projectScope) {
        this(name, scopes, expiresAt, projectScope, null);
    }
}
