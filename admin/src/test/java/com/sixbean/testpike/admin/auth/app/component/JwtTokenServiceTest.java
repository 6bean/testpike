package com.sixbean.testpike.admin.auth.app.component;

import com.sixbean.testpike.admin.auth.api.dto.CurrentUser;
import com.sixbean.testpike.admin.auth.api.dto.SsoUser;
import com.sixbean.testpike.admin.auth.app.component.JwtTokenService;


import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;


class JwtTokenServiceTest {

    private static final String SECRET = "test-secret-for-jwt-test-only-0123456789abcdef";

    private final JwtTokenService service = new JwtTokenService(SECRET, 7200);

    private SsoUser user() {
 return new SsoUser(1L, "tester", "Tester", "QA Dept",
                List.of("ADMIN", "TEST_LEAD"), "tester@example.com", "https://avatar.example.com/tester.png");
    }

    @Test
    void issueAndParse_roundTripKeepsFullPayload() {
        String token = service.issue(user());
        CurrentUser parsed = service.parse(token);

        assertEquals(1L, parsed.userId());
        assertEquals("tester", parsed.username());
 assertEquals("Tester", parsed.nickName());
        assertEquals("QA Dept", parsed.deptName());
        assertEquals(List.of("ADMIN", "TEST_LEAD"), parsed.roles());
        assertEquals("https://avatar.example.com/tester.png", parsed.avatar(), "avatar travels in the JWT payload");
        assertTrue(parsed.expiresAt() > System.currentTimeMillis(), "expiry must sit in the future");
    }

    @Test
    void parse_expiredTokenRejected() {
        JwtTokenService shortTtl = new JwtTokenService(SECRET, -1);
        String token = shortTtl.issue(user());
        assertThrows(Exception.class, () -> shortTtl.parse(token), "expired token must be refused");
    }

    @Test
    void parse_tamperedPayloadDetected() {
        String token = service.issue(user());
        String[] parts = token.split("\\.");
        String tamperedPayload = tamperBase64Url(parts[1]);
        String forged = parts[0] + "." + tamperedPayload + "." + parts[2];
        assertThrows(Exception.class, () -> service.parse(forged), "tampered payload must be detected");
    }

    @Test
    void parse_foreignSecretSignatureRejected() {
        String token = service.issue(user());
        JwtTokenService other = new JwtTokenService("another-secret-0123456789abcdefghijklmn", 7200);
        assertThrows(Exception.class, () -> other.parse(token), "a token signed with another secret must be refused");
    }

    @Test
    void parse_nonJwtFormatRejected() {
        assertThrows(Exception.class, () -> service.parse("not-a-jwt"));
        assertThrows(Exception.class, () -> service.parse("a.b"));
        assertThrows(Exception.class, () -> service.parse(""));
    }

    @Test
    void issue_sameUserTwiceProducesDistinctTokens() {
        String t1 = service.issue(user());
        String t2 = service.issue(user());
        assertTrue(!t1.equals(t2), "a JWT carrying iat must differ on every issue");
    }

    
    private String tamperBase64Url(String payload) {
        char[] chars = payload.toCharArray();
        for (int i = 0; i < chars.length; i++) {
            char c = chars[i];
            if (c == 'A') {
                chars[i] = 'B';
                return new String(chars);
            }
            if (c == 'a') {
                chars[i] = 'b';
                return new String(chars);
            }
        }
        return payload + "x";
    }
}
