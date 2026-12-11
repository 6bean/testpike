package com.sixbean.testpike.admin.token.api.dto;

/**
 *
 * @param projectScope GA1 pinned project ids ("3,12" form); null = unrestricted
 * @param tools        pinned MCP tool allowlist ("case.create,..." comma form);
 *                     null/blank = full scope-expanded set (stored shape mirrors core)
 */
public record ApiTokenView(Long id, String name, String scopes, String fingerprint,
                           int revoked, String lastUsedAt, String expiresAt,
                           String projectScope, String tools) {

    /** Pre-GA1 seven-field shape (pin unknown to older callers = unrestricted). */
    public ApiTokenView(Long id, String name, String scopes, String fingerprint,
                        int revoked, String lastUsedAt, String expiresAt) {
        this(id, name, scopes, fingerprint, revoked, lastUsedAt, expiresAt, null, null);
    }

    /** Pre-tool-pin eight-field shape: callers that only carry the project pin. */
    public ApiTokenView(Long id, String name, String scopes, String fingerprint,
                        int revoked, String lastUsedAt, String expiresAt, String projectScope) {
        this(id, name, scopes, fingerprint, revoked, lastUsedAt, expiresAt, projectScope, null);
    }
}
