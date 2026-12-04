package com.sixbean.testpike.admin.auth.app.component;

import com.sixbean.testpike.admin.auth.api.dto.CurrentUser;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UserContextTest {

    @AfterEach
    void clear() {
        UserContext.clear();
    }

    @Test
    void currentUserId_withSession_returnsUserId() {
        UserContext.set(new CurrentUser(7L, "u7", "U7", "D", List.of(),
                System.currentTimeMillis() + 3600_000, null));
        assertEquals(7L, UserContext.currentUserId());
    }

    @Test
    void currentUserId_withoutSession_refusalNamesCauseAndLiteralEntry() {
        UserContext.clear();
        ServiceException ex = assertThrows(ServiceException.class, UserContext::currentUserId);
        assertEquals(40101, ex.getCode());
        // Error-state guidance rule: a bare "session expired, please log in again"
        // names neither the reason nor the recovery entry.
        assertTrue(ex.getMessage().contains("no recognized login session"),
                "refusal names the cause: " + ex.getMessage());
        assertTrue(ex.getMessage().contains("sign in again"),
                "refusal gives the literal entry: " + ex.getMessage());
    }
}
