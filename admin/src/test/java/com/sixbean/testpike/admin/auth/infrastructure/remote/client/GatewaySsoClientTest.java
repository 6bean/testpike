package com.sixbean.testpike.admin.auth.infrastructure.remote.client;

import com.sixbean.testpike.admin.auth.config.SsoProperties;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Error-state guidance contract for the gateway SSO exchange: when the identity
 * provider answers without a user identity, the refusal must name what was
 * missing and the literal recovery entry (re-login on the login page).
 * The RestClient here is an isolated transport stand-in (L2 unit scope only);
 * the real chain is covered by L3 auth journeys.
 */
class GatewaySsoClientTest {

    private static SsoProperties.Gateway gateway() {
        return new SsoProperties.Gateway("http://sso.local", "/authorize", "/login",
                "/userinfo", "/logout");
    }

    @Test
    void loginByCode_missingAccountIdentity_refusalNamesCauseAndReLoginEntry() {
        RestClient rest = mock(RestClient.class, RETURNS_DEEP_STUBS);
        when(rest.post().uri(anyString()).retrieve().body(Map.class))
                .thenReturn(Map.of("code", "0", "data", Map.of("roles", List.of())));
        GatewaySsoClient client = new GatewaySsoClient("http://sso.local", gateway(), rest);

        ServiceException ex = assertThrows(ServiceException.class,
                () -> client.loginByCode("code-unknown-user"));
        assertEquals(40101, ex.getCode());
        // A bare "missing user info" names neither the failing shape nor the
        // recovery path, so both must be visible on screen.
        assertTrue(ex.getMessage().contains("returned no account"),
                "refusal must name what is missing: " + ex.getMessage());
        assertTrue(ex.getMessage().contains("sign in again"),
                "refusal must give the literal re-login entry: " + ex.getMessage());
    }
}
