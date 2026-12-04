package com.sixbean.testpike.admin.imports.api.controller;

import com.sixbean.testpike.admin.auth.api.dto.CurrentUser;
import com.sixbean.testpike.admin.project.app.component.ProjectAccessGuard;
import com.sixbean.testpike.admin.project.infrastructure.remote.client.StubCoreProjectClient;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;


class ImportAccessGuardTest {

    private final StubCoreProjectClient client = new StubCoreProjectClient();
    private final ProjectAccessGuard guard = new ProjectAccessGuard(client);

    private static CurrentUser user(String... roles) {
        return new CurrentUser(1L, "u", "U", "D", List.of(roles), System.currentTimeMillis() + 3600_000, null);
    }

    @Test
    void import_projectMemberNonDeveloper_passes() {
        client.memberRoleResult(1);
        assertDoesNotThrow(() -> guard.assertCanWriteCase(user("TESTER"), 1L),
                "test role inside the project can import cases (write operation)");
    }

    @Test
    void import_projectOwner_passes() {
        client.memberRoleResult(2);
        assertDoesNotThrow(() -> guard.assertCanWriteCase(user("TEST_LEAD"), 1L));
    }

    @Test
    void import_nonProjectMember_403() {
        client.memberRoleResult(0);
        ServiceException ex = assertThrows(ServiceException.class,
                () -> guard.assertCanWriteCase(user("TESTER"), 1L),
                "non-project-member import rejected 403 (IT-J1-03, H1 isolation)");
        assertEquals(40301, ex.getCode());
    }

    @Test
    void import_developerEvenOwner_403() {
        client.memberRoleResult(2);
        ServiceException ex = assertThrows(ServiceException.class,
                () -> guard.assertCanWriteCase(user("DEVELOPER"), 1L),
                "developer role is read-only (TC-AUTH-03)");
        assertEquals(40301, ex.getCode());
    }
}
