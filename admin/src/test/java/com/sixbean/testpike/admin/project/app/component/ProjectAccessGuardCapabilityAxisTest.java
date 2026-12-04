package com.sixbean.testpike.admin.project.app.component;

import com.sixbean.testpike.admin.auth.api.dto.CurrentUser;
import com.sixbean.testpike.admin.project.infrastructure.remote.client.CoreProjectClient;
import com.sixbean.testpike.admin.rbac.infrastructure.remote.client.CoreRoleClient;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Capability-axis contract of {@link ProjectAccessGuard}.
 *
 * <p>The defect these tests pin: the assign / review doors read ONLY the project
 * member role, while the product authorizes accounts through permission keys
 * (the same keys {@code /api/v1/me/permissions} returns). An account holding the
 * granted key was therefore refused with 403 even though every other door in the
 * product accepted it. The ruling is capability-first, project role as the
 * in-project fallback, administrator first.</p>
 *
 * <p>Every case exercises the three states the report names: capability key
 * only → allowed; project member role ≥ 2 only → allowed; neither → 403.</p>
 */
class ProjectAccessGuardCapabilityAxisTest {

    private static final long PROJECT_ID = 42L;
    private static final long USER_ID = 7001L;

    private final CoreProjectClient projectClient = mock(CoreProjectClient.class);
    private final CoreRoleClient roleClient = mock(CoreRoleClient.class);
    private final ProjectAccessGuard guard = new ProjectAccessGuard(projectClient, roleClient);

    private static CurrentUser user(String... roles) {
        return new CurrentUser(USER_ID, "kary", "Kary", null, List.of(roles), 0L, null);
    }

    /** Capability granted through permission keys, no project membership at all. */
    private void grantCapabilityKeys(String... keys) {
        when(projectClient.memberRole(PROJECT_ID, USER_ID)).thenReturn(0);
        when(roleClient.permsOfUser(USER_ID)).thenReturn(Set.of(keys));
    }

    /** Project member role only, no granted capability key. */
    private void grantProjectRoleOnly(int role) {
        when(projectClient.memberRole(PROJECT_ID, USER_ID)).thenReturn(role);
        when(roleClient.permsOfUser(USER_ID)).thenReturn(Set.of("perm:case:self-check"));
    }

    private static void assertForbidden(ServiceException e) {
        assertEquals(Integer.valueOf(BizErrorCode.FORBIDDEN), e.getCode(),
                "the refusal must carry the FORBIDDEN business code the HTTP layer maps to 403");
    }

    // ---------------------------------------------------------------- assign

    @Test
    void assignAllowedWhenOnlyCapabilityKeyIsGranted() {
        grantCapabilityKeys("perm:case:case-assign");

        assertDoesNotThrow(() -> guard.assertCanAssignCase(user("TESTER"), PROJECT_ID),
                "an account holding the granted assign capability key must pass even without a project role");
    }

    @Test
    void assignAllowedWhenOnlyAutoAssignCapabilityKeyIsGranted() {
        grantCapabilityKeys("perm:review:auto-assign");

        assertDoesNotThrow(() -> guard.assertCanAssignCase(user("TESTER"), PROJECT_ID),
                "the auto-assign load balancer is an assignment entry, so its key carries the same capability");
    }

    @Test
    void assignAllowedWhenOnlyProjectOwnerRoleIsGranted() {
        grantProjectRoleOnly(2);

        assertDoesNotThrow(() -> guard.assertCanAssignCase(user("TESTER"), PROJECT_ID),
                "the project member role stays the in-project fallback for an account holding no key");
    }

    @Test
    void assignForbiddenWhenNeitherCapabilityKeyNorProjectRoleIsGranted() {
        grantProjectRoleOnly(1);

        ServiceException e = assertThrows(ServiceException.class,
                () -> guard.assertCanAssignCase(user("TESTER"), PROJECT_ID));
        assertForbidden(e);
        assertTrue(e.getMessage().contains("perm:case:case-assign"),
                "the refusal must name the capability key an administrator can grant");
    }

    @Test
    void assignForbiddenForDeveloperEvenWithTheCapabilityKey() {
        grantCapabilityKeys("perm:case:case-assign");

        assertThrows(ServiceException.class, () -> guard.assertCanAssignCase(user("DEVELOPER"), PROJECT_ID),
                "the read-only Developer role keeps its refusal (no drift on the developer crowd)");
    }

    @Test
    void assignAdminNeedsNoProjectMembershipAndNoKey() {
        when(projectClient.memberRole(PROJECT_ID, USER_ID)).thenReturn(0);
        when(roleClient.permsOfUser(USER_ID)).thenReturn(Set.of());

        assertDoesNotThrow(() -> guard.assertCanAssignCase(user("ADMIN"), PROJECT_ID),
                "the system administrator stays the highest priority");
        verify(roleClient, never()).permsOfUser(anyLong());
    }

    // ---------------------------------------------------------------- review

    @Test
    void reviewAllowedWhenOnlyCapabilityKeyIsGranted() {
        grantCapabilityKeys("perm:review:case-review");

        assertDoesNotThrow(() -> guard.assertCanReview(user("TESTER"), PROJECT_ID, null),
                "a granted reviewer capability key must pass the batch-review door (no assignee lane involved)");
        assertDoesNotThrow(() -> guard.assertCanReview(user("TESTER"), PROJECT_ID, 999L),
                "the capability key passes for any case, not only the ones assigned to the caller");
    }

    @Test
    void reviewAllowedWhenOnlyProjectOwnerRoleIsGranted() {
        grantProjectRoleOnly(2);

        assertDoesNotThrow(() -> guard.assertCanReview(user("TESTER"), PROJECT_ID, 999L));
    }

    @Test
    void reviewAllowedWhenOnlyTheAssigneeLaneIsGranted() {
        grantProjectRoleOnly(1);

        assertDoesNotThrow(() -> guard.assertCanReview(user("TESTER"), PROJECT_ID, USER_ID),
                "a plain member may still review the case assigned to them (existing lane, zero drift)");
    }

    @Test
    void reviewForbiddenWhenNeitherCapabilityKeyNorProjectRoleIsGranted() {
        grantProjectRoleOnly(1);

        ServiceException e = assertThrows(ServiceException.class,
                () -> guard.assertCanReview(user("TESTER"), PROJECT_ID, null));
        assertForbidden(e);
        assertTrue(e.getMessage().contains("perm:review:case-review"),
                "the refusal must name the review capability key");
    }

    @Test
    void reviewAdminNeedsNoProjectMembershipAndNoKey() {
        when(projectClient.memberRole(PROJECT_ID, USER_ID)).thenReturn(0);
        when(roleClient.permsOfUser(USER_ID)).thenReturn(Set.of());

        assertDoesNotThrow(() -> guard.assertCanReview(user("ADMIN"), PROJECT_ID, null));
    }

    // ---------------------------------------------------------- fail-soft

    @Test
    void capabilityProbeFallsBackToTheProjectRoleWhenTheRoleServiceIsUnreachable() {
        when(roleClient.permsOfUser(USER_ID)).thenThrow(new IllegalStateException("core role service unavailable"));
        when(projectClient.memberRole(PROJECT_ID, USER_ID)).thenReturn(2);

        assertDoesNotThrow(() -> guard.assertCanAssignCase(user("TESTER"), PROJECT_ID),
                "an unreachable role service must not turn a project owner into a refusal");
    }

    @Test
    void guardWithoutTheRoleClientKeepsTheProjectRoleSemantics() {
        ProjectAccessGuard legacyShape = new ProjectAccessGuard(projectClient);
        grantProjectRoleOnly(0);

        assertThrows(ServiceException.class, () -> legacyShape.assertCanAssignCase(user("TESTER"), PROJECT_ID));
    }

    // ---------------------------------------------------- key single source

    @Test
    void capabilityKeySetsComeFromThePermissionCatalogSingleSource() {
        assertEquals(Set.of("perm:case:case-assign", "perm:review:auto-assign"),
                ProjectAccessGuard.assignCapabilityKeys(),
                "the assignment capability keys must be the catalog entries, never ad-hoc literals");
        assertEquals(Set.of("perm:review:case-review"),
                ProjectAccessGuard.reviewCapabilityKeys(),
                "the review capability key must be the catalog entry, never an ad-hoc literal");
    }
}
