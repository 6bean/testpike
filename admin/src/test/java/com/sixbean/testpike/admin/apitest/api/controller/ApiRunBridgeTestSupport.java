package com.sixbean.testpike.admin.apitest.api.controller;

import com.sixbean.testpike.admin.apitest.api.dto.RunView;
import com.sixbean.testpike.admin.auth.api.dto.CurrentUser;
import com.sixbean.testpike.admin.auth.app.component.UserContext;

import java.util.List;

/**
 * Shared fixture helpers for the api-run bridge controller tests: the operator
 * thread-local setup and the canned run view both bridge specs need. One source
 * (R40) — the two specs differ in the journey they assert, not in the scaffolding.
 */
final class ApiRunBridgeTestSupport {

    private ApiRunBridgeTestSupport() {
    }

    static void clearUser() {
        UserContext.clear();
    }

    static void login() {
        UserContext.set(new CurrentUser(7L, "u", "名", "部", List.of("TESTER"), 0L, null)); // no-cjk-keep: test fixture display values (user name/department)
    }

    static RunView run(long id, long requestId) {
        return new RunView(id, requestId, 2L, 1, 120L, "[]", "", "", "saved");
    }
}
