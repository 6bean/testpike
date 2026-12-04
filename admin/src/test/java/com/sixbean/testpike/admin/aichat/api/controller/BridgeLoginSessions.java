package com.sixbean.testpike.admin.aichat.api.controller;

import com.sixbean.testpike.admin.auth.api.dto.CurrentUser;
import com.sixbean.testpike.admin.auth.app.component.UserContext;

/**
 * Shared login-session helper for the admin bridge contract tests.
 * <p>Extracted on the third consumer of the same stub-session shape (R40
 * single-source rule) so a new bridge test binds the session through one
 * place instead of copying the CurrentUser construction again; the
 * {@code @AfterEach} clear stays a one-line call per test class.
 */
final class BridgeLoginSessions {

    private BridgeLoginSessions() {
    }

    static void bind(long userId, String... roles) {
        UserContext.set(new CurrentUser(userId, "u" + userId, "name", "dept",
                java.util.List.of(roles), 0L, null));
    }

    static void release() {
        UserContext.clear();
    }
}
