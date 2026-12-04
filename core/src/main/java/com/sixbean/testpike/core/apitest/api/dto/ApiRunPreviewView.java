package com.sixbean.testpike.core.apitest.api.dto;

/**
 * Server-side preview of the request a run would send: the method, final URL,
 * masked headers and body as one JSON text, plus the assertion rows. The field
 * set is the same one the run console's exchange panel renders
 * ({@link ApiRunExchangeView#request()}), so a single component draws both the
 * "what will be sent" preview and the recorded exchange.
 *
 * <p>Values are resolved at the same assembly point as dispatch (variables,
 * credentials, login-state material folded in); sensitive entries are masked
 * and never leave the server in plaintext, exactly like the executor snapshot.
 */
public record ApiRunPreviewView(String request, String assertions) {
}
