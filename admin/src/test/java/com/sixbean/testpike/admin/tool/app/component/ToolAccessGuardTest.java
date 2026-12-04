package com.sixbean.testpike.admin.tool.app.component;

import com.sixbean.testpike.admin.auth.api.dto.CurrentUser;
import com.sixbean.testpike.admin.project.app.component.ProjectAccessGuard;
import com.sixbean.testpike.admin.project.infrastructure.remote.client.StubCoreProjectClient;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Guidance contract for tool-domain guards: a system-level tool refusal must
 * carry the literal place where the admin role can be granted, so a rejected
 * user (or their administrator) can actually follow the instruction.
 */
class ToolAccessGuardTest {

    private final StubCoreProjectClient projectClient = new StubCoreProjectClient();
    private final ToolAccessGuard guard =
            new ToolAccessGuard(new ProjectAccessGuard(projectClient));

    private static CurrentUser user(long userId, String... roles) {
        return new CurrentUser(userId, "u", "U", "D", List.of(roles),
                System.currentTimeMillis() + 3600_000, null);
    }

    @Test
    void 系统级工具_非ADMIN管理_403点名授权入口() {
        ServiceException ex = assertThrows(ServiceException.class,
                () -> guard.assertCanManage(user(30L, "TESTER"), null));
        assertEquals(40301, ex.getCode());
        assertTrue(ex.getMessage().contains("system administrator"),
                () -> "refusal must name the role: " + ex.getMessage());
        // A refusal without a literal entry is the failure shape this
        // rule removes: the grant page must be named.
        assertTrue(ex.getMessage().contains("System Management"),
                () -> "refusal must name the granting entry: " + ex.getMessage());
        assertTrue(ex.getMessage().contains("User Management"),
                () -> "refusal must name the granting page: " + ex.getMessage());
    }

    @Test
    void 系统级工具_ADMIN管理_通过() {
        assertDoesNotThrow(() -> guard.assertCanManage(user(99L, "ADMIN"), null));
    }
}
