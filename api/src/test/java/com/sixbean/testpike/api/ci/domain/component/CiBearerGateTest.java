package com.sixbean.testpike.api.ci.domain.component;

import com.sixbean.testpike.api.mcp.domain.component.McpBearerAuthenticator;
import com.sixbean.testpike.api.mcp.domain.component.McpPrincipal;
import com.sixbean.testpike.api.mcp.infrastructure.remote.ApiTokenVerifyClient;
import com.sixbean.testpike.api.mcp.infrastructure.remote.McpVerifyOutcome;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;


class CiBearerGateTest {

    
    private static final class StubVerifyClient implements ApiTokenVerifyClient {
        private int calls;
        private McpVerifyOutcome outcome = McpVerifyOutcome.ok(7L, List.of("ci"));

        @Override
        public McpVerifyOutcome verify(String plaintext) {
            calls++;
            return outcome;
        }
    }

    private final StubVerifyClient client = new StubVerifyClient();
    private final CiBearerGate gate = new CiBearerGate(new McpBearerAuthenticator(client));

    @Test
    void missingCredentialRejectedUnauthorizedWithCoreTextPassedThrough() {
        ServiceException ex = assertThrows(ServiceException.class, () -> gate.requireCiPrincipal(null));
        assertEquals(BizErrorCode.UNAUTHORIZED, ex.getCode(), "missing credential keeps the 401 semantic");
        assertTrue(ex.getMessage().contains("Token"), "message must guide on the token: " + ex.getMessage());
        assertEquals(0, client.calls, "no header means no core call (auth point rejects locally)");
    }

    @Test
    void revokedTokenRejectedUnauthorizedWithCoreTextUnchanged() {
        client.outcome = McpVerifyOutcome.revoked("Token has been revoked, recreate it on the admin page");
        ServiceException ex = assertThrows(ServiceException.class,
                () -> gate.requireCiPrincipal("Bearer tp_pat_x"));
        assertEquals(BizErrorCode.UNAUTHORIZED, ex.getCode());
        assertTrue(ex.getMessage().contains("revoked"), "core text must not be rewritten: " + ex.getMessage());
    }

    @Test
    void authenticatedWithoutCiScopeRejectedForbiddenDistinctFromUnauthorized() {
        client.outcome = McpVerifyOutcome.ok(7L, List.of("mcp.case", "mcp.read"));
        ServiceException ex = assertThrows(ServiceException.class,
                () -> gate.requireCiPrincipal("Bearer tp_pat_x"));
        assertEquals(BizErrorCode.FORBIDDEN, ex.getCode(),
                "insufficient scope is 403, distinct from unauthenticated 401");
        assertTrue(ex.getMessage().contains("ci"), "message must name the ci scope: " + ex.getMessage());
    }

    @Test
    void ciScopePassReturnsPrincipalForOperatorForwarding() {
        client.outcome = McpVerifyOutcome.ok(4242L, List.of("ci", "mcp.read"));
        McpPrincipal principal = gate.requireCiPrincipal("Bearer tp_pat_x");
        assertNotNull(principal);
        assertEquals(4242L, principal.userId(), "userId feeds X-Operator-Id for core audit attribution");
        assertTrue(principal.scopes().contains("ci"));
    }
}
