package com.sixbean.testpike.admin.rbac.api.controller;

import com.sixbean.testpike.admin.auth.api.dto.CurrentUser;
import com.sixbean.testpike.admin.auth.app.component.UserContext;
import com.sixbean.testpike.admin.rbac.app.component.RequirePermission;
import com.sixbean.testpike.admin.rbac.infrastructure.remote.client.CoreRoleClient;
import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.common.rbac.PermissionCatalog;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;


class MePermissionsBridgeTest {

    private final CoreRoleClient client = mock(CoreRoleClient.class);
    private final MePermissionsController controller = new MePermissionsController(client);

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    void ownPermissionsPassThroughCoreUsingCurrentUserId() {
        UserContext.set(new CurrentUser(7L, "u7", "U", "D", List.of("TESTER"),
                System.currentTimeMillis() + 3600_000, null));
        Set<String> perms = Set.of("perm:case:view", "perm:skill:approve");
        when(client.permsOfUser(7L)).thenReturn(perms);
        Response<Set<String>> resp = controller.permissions();
        assertEquals("0", resp.getCode());
        assertEquals(perms, resp.getData(), "the bridge adds no judgement: the core result set passes through unchanged (allow/deny resolution stays single-sourced in core)");
    }

    @Test
    void adminExpansionMatchesCatalogKeyCountWithoutBareWildcard() {
        UserContext.set(new CurrentUser(1L, "admin", "A", "D", List.of("ADMIN"),
                System.currentTimeMillis() + 3600_000, null));
        Set<String> expanded = new HashSet<>(PermissionCatalog.allKeys());
        when(client.permsOfUser(1L)).thenReturn(expanded);
        Response<Set<String>> resp = controller.permissions();
        assertEquals(PermissionCatalog.allKeys().size(), resp.getData().size(),
                "expanded key count is asserted dynamically against the common catalog (a hard-coded number goes false-red on every catalog growth)");
        assertTrue(resp.getData().containsAll(PermissionCatalog.allKeys()));
        assertTrue(!resp.getData().contains("*"), "ADMIN expands to the full key set instead of a bare \"*\" (IT-K12-03)");
    }

    @Test
    void contractPathSitsUnderApiV1MeAndRequiresLoginOnly() throws Exception {
        RequestMapping mapping = MePermissionsController.class.getAnnotation(RequestMapping.class);
        assertNotNull(mapping, "authoritative API contract path /api/v1/me/permissions (UserController base /api/v1/users cannot host it; keep the chains separate)");
        assertEquals("/api/v1/me", mapping.value()[0]);
        Method method = MePermissionsController.class.getMethod("permissions");
        GetMapping get = method.getAnnotation(GetMapping.class);
        assertNotNull(get);
        assertEquals("/permissions", get.value()[0]);
        assertNull(method.getAnnotation(RequirePermission.class),
                "the own-permission endpoint needs login only (contract permission column); the auth exemption is pre-registered as PublicEndpointRegistry.ME_PERMISSIONS");
    }
}
