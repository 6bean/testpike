package com.sixbean.testpike.admin.rbac.app.component;

import com.sixbean.testpike.admin.auth.api.dto.CurrentUser;
import com.sixbean.testpike.admin.auth.app.component.UserContext;
import com.sixbean.testpike.admin.rbac.infrastructure.remote.client.StubCoreRoleClient;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.rbac.PermissionCatalog;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.method.HandlerMethod;

import jakarta.servlet.DispatcherType;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;


class PermissionInterceptorTest {

    private final StubCoreRoleClient client = new StubCoreRoleClient();
    private final PermissionInterceptor interceptor = new PermissionInterceptor(client);

    private static final class SampleHandler {
        @RequirePermission("role:manage")
        public void manageRole() {
        }

        @RequirePermission("config:manage")
        public void manageConfig() {
        }

        @RequirePermission("perm:skill:approve")
        public void approveSkill() {
        }

        public void noAnnotation() {
        }
    }

    private static HandlerMethod method(String name) throws NoSuchMethodException {
        return new HandlerMethod(new SampleHandler(), SampleHandler.class.getMethod(name));
    }

    private void login(long userId, String... roles) {
        UserContext.set(new CurrentUser(userId, "u", "U", "D", List.of(roles),
                System.currentTimeMillis() + 3600_000, null));
    }

    @AfterEach
    void clear() {
        UserContext.clear();
    }

    @Test
    void grantedPermissionPointAllowsTheCall() throws Exception {
        login(1L, "ADMIN");
        client.perms(Set.of("role:manage"));
        assertDoesNotThrow(() -> interceptor.preHandle(null, null, method("manageRole")),
                "holding role:manage lets the request through (TC-K4-01 granted-200 semantics)");
    }

    @Test
    void missingPermissionPointThrows403NamingTheRequiredKey() throws Exception {
        login(2L, "TESTER");
        client.perms(Set.of("executor:view"));
        ServiceException ex = assertThrows(ServiceException.class,
                () -> interceptor.preHandle(null, null, method("manageRole")),
                "without role:manage the call must fail 403 (TC-K4-01 denied-403 semantics)");
        assertEquals(40301, ex.getCode());
        assertTrue(ex.getMessage().contains("role:manage"), "refusal names the required permission point: " + ex.getMessage());
        // Error-state guidance rule: the refusal must name the literal place where the
        // permission can be granted, not just tell the user to contact an administrator.
        assertTrue(ex.getMessage().contains("System"), "refusal points at the granting entry (System settings): " + ex.getMessage());
        assertTrue(ex.getMessage().contains("Roles"), "refusal points at the granting entry (Roles page): " + ex.getMessage());
    }

    @Test
    void aggregatedPermissionsPassWhenAnyOneMatches() throws Exception {
        login(3L, "TEST_LEAD");
        client.perms(Set.of("config:manage", "case:review"));
        assertDoesNotThrow(() -> interceptor.preHandle(null, null, method("manageConfig")),
                "permission aggregate containing config:manage lets the call through");
    }

    @Test
    void namespacedKeyPassesWhenGrantedAndDeniedRefusalCarriesLabelAndKey() throws Exception {
        login(5L, "TEST_LEAD");
        client.perms(Set.of("perm:skill:approve"));
        assertDoesNotThrow(() -> interceptor.preHandle(null, null, method("approveSkill")),
                "namespaced key hit lets the call through (perm: namespace resolves straight to the catalog)");
        client.perms(Set.of("perm:case:case-generate"));
        ServiceException ex = assertThrows(ServiceException.class,
                () -> interceptor.preHandle(null, null, method("approveSkill")));
        assertEquals(40301, ex.getCode());
        assertTrue(ex.getMessage().contains("perm:skill:approve"), "refusal carries the permission key: " + ex.getMessage());
        // The human-readable catalog label is business data owned by the common catalog
        // family, so pin the behaviour through the enum instead of a language literal.
        assertTrue(ex.getMessage().contains(PermissionCatalog.APPROVE.label()),
                "cataloged keys render with their human label: " + ex.getMessage());
    }

    @Test
    void handlerWithoutAnnotationAllowsAnyLoggedInUser() throws Exception {
        login(4L, "DEVELOPER");
        client.perms(Set.of());
        assertDoesNotThrow(() -> interceptor.preHandle(null, null, method("noAnnotation")),
                "no @RequirePermission annotation means login is sufficient");
    }

    @Test
    void anonymousRequestThrows401WithReLoginGuidance() throws Exception {
        client.perms(Set.of("role:manage"));
        ServiceException ex = assertThrows(ServiceException.class,
                () -> interceptor.preHandle(null, null, method("manageRole")),
                "empty UserContext must fail 40101");
        assertEquals(40101, ex.getCode());
        // Same re-login guidance as the auth session refusals: name the reason and the
        // literal entry, so the user can actually recover without guessing.
        assertTrue(ex.getMessage().contains("no valid login credential was recognized"),
                "refusal names the reason: " + ex.getMessage());
        assertTrue(ex.getMessage().contains("sign in again from the login page"),
                "refusal gives the literal recovery entry: " + ex.getMessage());
    }

    @Test
    void asyncSseRedispatchSkipsReAuthentication() throws Exception {
        // SseEmitter completion re-dispatches the request with DispatcherType.ASYNC.
        // JwtAuthFilter (OncePerRequestFilter) does not run again on that dispatch, so
        // UserContext is empty even though the first dispatch authenticated — a second
        // check would throw 40101 and the global handler would then fail to write JSON
        // onto the preset text/event-stream (L3 real defect: 'No converter for Response').
        MockHttpServletRequest async = new MockHttpServletRequest();
        async.setDispatcherType(DispatcherType.ASYNC);
        client.perms(Set.of("role:manage"));
        assertDoesNotThrow(() -> interceptor.preHandle(async, null, method("manageRole")),
                "ASYNC dispatch means the first dispatch already authenticated; re-checking would misjudge it as logged out");
        // REQUEST dispatch keeps the original semantics: still 40101 without a
        // login — this ASYNC exemption never widens access.
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setDispatcherType(DispatcherType.REQUEST);
        assertThrows(ServiceException.class,
                () -> interceptor.preHandle(request, null, method("manageRole")));
    }
}
