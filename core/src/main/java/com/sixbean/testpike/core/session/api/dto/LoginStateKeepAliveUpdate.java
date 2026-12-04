package com.sixbean.testpike.core.session.api.dto;

/**
 * Keep-alive switch payload for one ledger row: the per-row flip plus an
 * optional probe address, a per-row interval override in minutes
 * (null = follow the global cadence key session.keepalive.interval-minutes) and
 * the request shape of one round: the HTTP verb plus the body template sent
 * with non-GET rounds (null verb = the historical bare GET).
 */
public record LoginStateKeepAliveUpdate(boolean enabled, String url, Integer intervalMinutes,
                                         String method, String bodyTemplate, String expiryRule) {

    /** Callers that predate the verdict rule shape keep the shipped preset. */
    public LoginStateKeepAliveUpdate(boolean enabled, String url, Integer intervalMinutes,
                                     String method, String bodyTemplate) {
        this(enabled, url, intervalMinutes, method, bodyTemplate, null);
    }

    /** Callers that predate the request shape keep a bare GET with no body. */
    public LoginStateKeepAliveUpdate(boolean enabled, String url, Integer intervalMinutes) {
        this(enabled, url, intervalMinutes, null, null, null);
    }
}
