package com.sixbean.testpike.api.mcp.domain.component;

import com.sixbean.testpike.api.mcp.infrastructure.remote.ApiTokenVerifyClient;
import com.sixbean.testpike.api.mcp.infrastructure.remote.McpVerifyOutcome;

import java.util.List;


public class McpBearerAuthenticator {

    private static final String BEARER_PREFIX = "Bearer ";
    private static final String MISSING_MESSAGE =
            "Missing credentials: send the API token in the Authorization header as 'Bearer <API Token>'. "
                    + "Create a token on the testPike API Token page; the plaintext value is shown only once.";

    private final ApiTokenVerifyClient verifyClient;

    public McpBearerAuthenticator(ApiTokenVerifyClient verifyClient) {
        this.verifyClient = verifyClient;
    }

    
    public McpAuthResult authenticate(String authorizationHeader) {
        if (authorizationHeader == null || authorizationHeader.isBlank()) {
            return McpAuthResult.reject(MISSING_MESSAGE);
        }
        if (!authorizationHeader.startsWith(BEARER_PREFIX)
                || authorizationHeader.substring(BEARER_PREFIX.length()).isBlank()) {
            return McpAuthResult.reject("Malformed Authorization header: use the form 'Bearer <API Token>'.");
        }
        String plaintext = authorizationHeader.substring(BEARER_PREFIX.length()).trim();
        McpVerifyOutcome outcome;
        try {
            outcome = verifyClient.verify(plaintext);
        } catch (Exception ex) {
            return McpAuthResult.reject("The authentication service is unavailable; retry in a moment (cause: "
                    + (ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage()) + ").");
        }
        if (outcome == null) {
            return McpAuthResult.reject("Invalid API token: the token is unknown, revoked or its owner is disabled."
                    + " Create a new token on the testPike API Token page and retry.");
        }
        if (!outcome.ok()) {
            String message = outcome.message() == null || outcome.message().isBlank()
                    ? "Invalid API token: the token is unknown, revoked or its owner is disabled."
                            + " Create a new token on the testPike API Token page and retry." : outcome.message();
            return McpAuthResult.reject(message);
        }
        List<String> scopes = outcome.scopes() == null ? List.of() : outcome.scopes();
        return McpAuthResult.accept(new McpPrincipal(
                outcome.userId() == null ? 0L : outcome.userId(), outcome.tokenId(), scopes,
                outcome.projectScope(), outcome.tools()));
    }
}
