package com.sixbean.testpike.admin.auth.app.component;

import com.sixbean.testpike.admin.auth.api.dto.CurrentUser;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;


class JwtAuthFilterPasswordExpiryTest {

    private JwtTokenService jwtTokenService;
    private SessionTokenService sessionTokens;
    private PasswordPolicyService passwordPolicy;
    private com.sixbean.testpike.admin.auth.config.AuthProperties authProperties;
    private JwtAuthFilter filter;
    private FilterChain chain;

    @BeforeEach
    void setUp() {
        jwtTokenService = mock(JwtTokenService.class);
        sessionTokens = mock(SessionTokenService.class);
        passwordPolicy = mock(PasswordPolicyService.class);
        authProperties = new com.sixbean.testpike.admin.auth.config.AuthProperties("local");
        filter = new JwtAuthFilter(jwtTokenService, sessionTokens, authProperties, passwordPolicy);
        chain = mock(FilterChain.class);
        when(jwtTokenService.jtiOf(anyString())).thenReturn(null);
        when(sessionTokens.isJtiRevoked(any())).thenReturn(false);
    }

    @AfterEach
    void clear() {
        UserContext.clear();
    }

    private void stubToken(long userId, Long pwdIat) {
        CurrentUser cu = new CurrentUser(userId, "u", "U", "D", List.of(),
                System.currentTimeMillis() / 1000 + 3600, null, "jti-1", pwdIat);
        when(jwtTokenService.parse("t-" + userId)).thenReturn(cu);
    }

    private MockHttpServletRequest request(String path, long userId) {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", path);
        req.setRequestURI(path);
        req.addHeader("Authorization", "Bearer t-" + userId);
        return req;
    }

    @Test
    void expiredUser_businessRequest_gets428WithoutReachingChain() throws Exception {
        stubToken(7L, 1L);
        when(passwordPolicy.isExpired(7L)).thenReturn(true);
        MockHttpServletResponse resp = new MockHttpServletResponse();

        filter.doFilter(request("/api/v1/cases", 7L), resp, chain);

        assertEquals(428, resp.getStatus(), "expired + non-whitelisted path -> 428 Precondition Required");
        String body = resp.getContentAsString(StandardCharsets.UTF_8);
        assertTrue(body.contains("password has expired"), "body: " + body);
        assertTrue(body.contains("42801"), "business code 42801: " + body);
        // The 428 sentence travels as the localized error contract: a stable
        // key the screen renders in the user's language plus the English msg
        // as the fallback for clients without the key table.
        assertTrue(body.contains("\"message_key\":\"http.passwordExpired\""),
                "keyed refusal on the wire: " + body);
        verify(chain, never()).doFilter(any(), any());
    }

    @Test
    void whitelistedEndpoints_expiredUserPassesForPasswordChange() throws Exception {
        stubToken(8L, 1L);
        when(passwordPolicy.isExpired(8L)).thenReturn(true);

        for (String path : List.of("/api/v1/users/me", "/api/v1/users/me/password",
                "/api/v1/auth/logout", "/api/v1/auth/refresh")) {
            MockHttpServletResponse resp = new MockHttpServletResponse();
            filter.doFilter(request(path, 8L), resp, chain);
            assertEquals(200, resp.getStatus(), "whitelisted path passes: " + path);
        }
        verify(chain, org.mockito.Mockito.times(4)).doFilter(any(), any());
    }

    @Test
    void legacyTokenWithoutPwdIat_skipsCheckWithoutHarm() throws Exception {
        stubToken(9L, null);
        MockHttpServletResponse resp = new MockHttpServletResponse();

        filter.doFilter(request("/api/v1/cases", 9L), resp, chain);

        assertEquals(200, resp.getStatus());
        verify(passwordPolicy, never()).isExpired(9L);
    }

    @Test
    void expiredUserAfterPasswordChange_passesWithoutCaching() throws Exception {
        stubToken(10L, 1L);
        when(passwordPolicy.isExpired(10L)).thenReturn(false);
        MockHttpServletResponse resp = new MockHttpServletResponse();

        filter.doFilter(request("/api/v1/cases", 10L), resp, chain);

        assertEquals(200, resp.getStatus());
        verify(passwordPolicy).isExpired(10L);
    }

    @Test
    void ssoModeSkipsExpiryCheck() throws Exception {
        filter = new JwtAuthFilter(jwtTokenService, sessionTokens,
                new com.sixbean.testpike.admin.auth.config.AuthProperties("sso"), passwordPolicy);
        stubToken(11L, 1L);
        MockHttpServletResponse resp = new MockHttpServletResponse();

        filter.doFilter(request("/api/v1/cases", 11L), resp, chain);

        assertEquals(200, resp.getStatus());
        verify(passwordPolicy, never()).isExpired(11L);
    }
}
