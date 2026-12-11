package com.sixbean.testpike.core.token.api.dto;

/**
 *
 * @param projectScope GA1 pinned project ids (normalized "3,12" form);
 * null/empty = unrestricted
 * @param tools comma-separated tool allowlist; null = full scope-expanded set
 */
public record ApiTokenView(
        Long id,
        String name,
        String scopes,
        String fingerprint,
        int revoked,
        String lastUsedAt,
        String expiresAt,
        String projectScope,
        String tools) {
}
