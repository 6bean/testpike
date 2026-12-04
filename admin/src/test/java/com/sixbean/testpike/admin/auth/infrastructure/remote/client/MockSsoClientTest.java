package com.sixbean.testpike.admin.auth.infrastructure.remote.client;

import com.sixbean.testpike.admin.auth.api.dto.SsoUser;
import com.sixbean.testpike.admin.auth.app.component.MockUserCatalog;
import com.sixbean.testpike.admin.auth.infrastructure.remote.client.MockSsoClient;
import com.sixbean.testpike.common.exception.ServiceException;


import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;


class MockSsoClientTest {

    private final MockSsoClient client = new MockSsoClient("http://localhost:8081", new MockUserCatalog());

    @Test
    void authorizeUrl_redirectsBackCarryingMockCode() {
        String url = client.authorizeUrl("http://localhost:5173/sso-callback");
        assertTrue(url.startsWith("http://localhost:5173/sso-callback?code=mock-"),
                "mock authorize URL must bounce back to redirect_uri carrying code, got: " + url);
    }

    @Test
    void loginByCode_builtinUsersCanSignIn() {
        List<SsoUser> users = new MockUserCatalog().all();
        for (SsoUser u : users) {
            SsoUser got = client.loginByCode("mock-" + u.username());
            assertEquals(u.userId(), got.userId());
            assertEquals(u.username(), got.username());
            assertNotNull(got.roles());
        }
    }

    @Test
    void loginByCode_illegalCodeRejected() {
        // Unknown user: message must name the account and the review entry (system menu page literal)
        ServiceException unknown = assertThrows(ServiceException.class,
                () -> client.loginByCode("mock-ghost-user"), "unknown-user code must be refused");
        assertTrue(unknown.getMessage().contains("ghost-user"),
                "refusal must name the attempted account, got: " + unknown.getMessage());
        assertTrue(unknown.getMessage().contains("Users page"),
                "refusal must point at the account check entry, got: " + unknown.getMessage());

        // Wrong prefix: message must echo the received value and show the expected shape
        ServiceException badPrefix = assertThrows(ServiceException.class,
                () -> client.loginByCode("random"), "non-mock prefixed code must be refused");
        assertTrue(badPrefix.getMessage().contains("random"),
                "refusal must quote the received code value, got: " + badPrefix.getMessage());
        assertTrue(badPrefix.getMessage().contains("mock-"),
                "refusal must give the expected shape example, got: " + badPrefix.getMessage());
        assertTrue(badPrefix.getMessage().contains("sign in again"),
                "refusal must give the re-login action entry, got: " + badPrefix.getMessage());

        ServiceException emptyCode = assertThrows(ServiceException.class,
                () -> client.loginByCode(""), "empty code must be refused");
        assertTrue(emptyCode.getMessage().contains("mock-"),
                "empty-code refusal still gives the shape example, got: " + emptyCode.getMessage());

        assertThrows(ServiceException.class, () -> client.loginByCode(null), "null code must be refused");
    }

    @Test
    void logout_isIdempotent() {
        client.logout("any-token");
        client.logout("");
    }

    @Test
    void mockUserCatalog_coversThreeRoles() {
        MockUserCatalog catalog = new MockUserCatalog();
        assertEquals(3, catalog.all().size(), "mock catalog should hold 3 built-in users (admin/tester/developer)");
    }
}
