package com.sixbean.testpike.admin.project.app.component;

import com.sixbean.testpike.admin.auth.api.dto.CurrentUser;
import com.sixbean.testpike.admin.defects.api.dto.DefectLibraryView;
import com.sixbean.testpike.admin.project.infrastructure.remote.client.CoreProjectClient;
import com.sixbean.testpike.admin.rbac.infrastructure.remote.client.CoreRoleClient;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.rbac.PermissionCatalog;
import com.sixbean.testpike.common.rbac.SystemManagerRoles;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.Objects;
import java.util.Set;

/**
 * Project access guard.
 *
 * <p>Two authorization axes exist in this product and they are NOT the same
 * surface:</p>
 * <ul>
 *   <li>the <b>capability axis</b> — the {@code perm:*} permission keys an
 *       administrator grants on the Roles page (the same keys
 *       {@code /api/v1/me/permissions} returns and {@code @RequirePermission}
 *       checks);</li>
 *   <li>the <b>project axis</b> — the caller's member role inside one project
 *       (1 = member, 2 = owner/manager).</li>
 * </ul>
 *
 * <p>The assign / review doors below historically read ONLY the project axis.
 * An account that had been granted the matching capability key therefore still
 * got 403 — the reported "granted but still forbidden" defect. The ruling is:
 * <b>the capability key is the primary axis, the project role is the in-project
 * fallback for an account that holds no key</b>; the system administrator role
 * stays the highest priority and never needs a project membership.</p>
 */
@Component
public class ProjectAccessGuard {

    private static final Logger LOG = LoggerFactory.getLogger(ProjectAccessGuard.class);

    public static final String ROLE_ADMIN = SystemManagerRoles.ROLE_ADMIN;
    public static final String ROLE_TEST_LEAD = SystemManagerRoles.ROLE_TEST_LEAD;
    public static final String ROLE_DEVELOPER = "DEVELOPER";

    /** Capability keys that authorize assigning an executor (case list single /
     * batch assign, plan assign dialog, and the auto-assign load balancer whose
     * door already requires its own key at the controller). */
    private static final Set<String> ASSIGN_CAPABILITY_KEYS = Set.of(
            PermissionCatalog.CASE_ASSIGN.key(),
            PermissionCatalog.AUTO_ASSIGN.key());

    /** Capability keys that authorize a review decision (pass / need change /
 * reject, review lock, batch pass on the review workbench). */
    private static final Set<String> REVIEW_CAPABILITY_KEYS = Set.of(
            PermissionCatalog.CASE_REVIEW.key());

    /** Assignment refusal. It names both routes on purpose: the capability key an
     * administrator can grant, and the project role that still works without it. */
    private static final String ASSIGN_REFUSAL =
            "Only a holder of the assign capability key (" + PermissionCatalog.CASE_ASSIGN.key()
                    + ") or the project owner may assign cases. Ask an administrator to grant that "
                    + "permission to your role on the Roles page, or have the project owner run the "
                    + "assignment, or adjust the project roles on the Members tab of the project detail page";

    /** Shared refusal template for the read-only developer role (single source, no per-site copies). */
    private static String developerRefusal(String action) {
        return "The Developer role is read-only and cannot " + action
                + ". Switch to an account with write access, or ask an administrator to adjust the role on the Roles page";
    }

    private final CoreProjectClient coreProjectClient;

    /** Nullable on purpose: the single-arg constructor below is the test-support
     * shape used by suites that never exercise the capability axis. When absent,
     * the capability axis reports "no key granted" and every door falls back to
     * exactly the pre-existing project-role semantics. */
    private final CoreRoleClient coreRoleClient;

    @Autowired
    public ProjectAccessGuard(CoreProjectClient coreProjectClient, CoreRoleClient coreRoleClient) {
        this.coreProjectClient = coreProjectClient;
        this.coreRoleClient = coreRoleClient;
    }

    /** Capability-axis-free shape (see {@link #coreRoleClient}). */
    public ProjectAccessGuard(CoreProjectClient coreProjectClient) {
        this(coreProjectClient, null);
    }

    
    public void assertCanView(CurrentUser user, long projectId) {
        if (isSystemManager(user)) {
            return;
        }
        requireProjectRole(user, projectId, 1,
                "You are not a member of this project, so its resources are not accessible. "
                        + "Ask the project owner to add you on the Members tab of the project detail page, "
                        + "or switch to an account that is already a member");
    }

    
    public void assertCanManage(CurrentUser user, long projectId) {
        if (hasRole(user, ROLE_ADMIN)) {
            return;
        }
        requireProjectRole(user, projectId, 2,
                "Only the project owner may perform this action. Ask the owner to run it, "
                        + "or have an administrator adjust the project roles on the Members tab of the project detail page");
    }

    /**
 * Program-lens aware manage gate : when a list runs through a project-set
 * lens WITHOUT an explicit project, the single-project gate is skipped — core
 * intersects the lens with the caller's visibility and an unreachable lens
 * yields an honest empty page, so no cross-project row can surface. Any other
 * combination (explicit project, or no lens) keeps the exact manage semantics.
 */
    public void assertCanManageWithinLens(CurrentUser user, long projectId, long programId) {
        if (projectId == 0L && programId > 0L) {
            return;
        }
        assertCanManage(user, projectId);
    }

    
    public void assertCanCreate(CurrentUser user) {
        if (!isSystemManager(user)) {
            throw new ServiceException("Only system administrators or test leads may create projects. "
                    + "Ask an administrator to grant your account the Test Lead or System Administrator role "
                    + "on the Roles page, then retry",
                    BizErrorCode.FORBIDDEN);
        }
    }

    
    public void assertCanArchive(CurrentUser user) {
        if (!hasRole(user, ROLE_ADMIN)) {
            throw new ServiceException("Only system administrators may archive projects. "
                    + "Switch to a system administrator account, or grant the role to the current account "
                    + "on the Roles page",
                    BizErrorCode.FORBIDDEN);
        }
    }

    
    public void assertSystemAdminOnly(CurrentUser user, String action) {
        if (!hasRole(user, ROLE_ADMIN)) {
            throw new ServiceException("Only system administrators may " + action
                    + ". Switch to a system administrator account, or grant the role to the current account on the Role Management page",
                    BizErrorCode.FORBIDDEN);
        }
    }

 
    public void assertCanManageUsers(CurrentUser user) {
        if (!hasRole(user, ROLE_ADMIN)) {
            throw new ServiceException("Only system administrators may manage users and roles. "
                    + "Switch to a system administrator account; the permissions of your current role "
                    + "are visible on the Roles page",
                    BizErrorCode.FORBIDDEN);
        }
    }

 
    public void assertCanWriteCase(CurrentUser user, long projectId) {
        assertNotDeveloper(user, developerRefusal("create or edit cases"));
        assertCanView(user, projectId);
    }

    
    public void assertCanDeleteCase(CurrentUser user, long projectId) {
        assertNotDeveloper(user, developerRefusal("delete cases"));
        assertCanManage(user, projectId);
    }

    /**
 * Assignment door. Order: system administrator, then the granted capability key
 * ({@code perm:case:case-assign} / {@code perm:review:auto-assign}) — this is the
 * primary axis and the reason a granted account no longer gets 403 — then the
 * in-project fallback, the owner/manager member role.
 */
    public void assertCanAssignCase(CurrentUser user, long projectId) {
        assertNotDeveloper(user, developerRefusal("assign cases"));
        if (hasRole(user, ROLE_ADMIN) || holdsAnyCapability(user, ASSIGN_CAPABILITY_KEYS)) {
            return;
        }
        requireProjectRole(user, projectId, 2, ASSIGN_REFUSAL);
    }

    
    public void assertCanWriteRequirement(CurrentUser user, long projectId) {
        assertNotDeveloper(user, developerRefusal("manage requirement points"));
        assertCanManage(user, projectId);
    }

    /**
 * Review decision door. Order: system administrator, then the granted
 * capability key (the primary axis — an account holding
 * {@code perm:review:case-review} is authorized wherever it is a member, and no
 * longer bounced by the project-role-only check), then the in-project fallbacks
 * that already existed: owner/manager of the project, and the reviewer the case
 * is assigned to.
 */
    public void assertCanReview(CurrentUser user, long projectId, Long assigneeId) {
        assertNotDeveloper(user, developerRefusal("review cases"));
        if (hasRole(user, ROLE_ADMIN) || holdsAnyCapability(user, REVIEW_CAPABILITY_KEYS)) {
            return;
        }
        int role = coreProjectClient.memberRole(projectId, user.userId());
        if (role >= 2) {
            return;
        }
        if (role >= 1 && Objects.equals(assigneeId, user.userId())) {
            return;
        }
        throw new ServiceException("Only the assigned reviewer or the project owner may review this case. "
                + "Ask the owner to assign the case to your account in the Test Cases list "
                + "(select the rows and click Batch Assign), or let the owner or an administrator review it directly; "
                + "an administrator can also grant the review capability key ("
                + PermissionCatalog.CASE_REVIEW.key() + ") on the Roles page",
                BizErrorCode.FORBIDDEN);
    }

    
    public void assertCanBackfillDefectStatus(CurrentUser user, long projectId, String defectStatus) {
        assertNotDeveloper(user, developerRefusal("backfill defect status"));
        if ("closed".equals(defectStatus)) {
            assertCanManage(user, projectId);
        } else {
            assertCanView(user, projectId);
        }
    }

    
    public void assertCanTransitionDefect(CurrentUser user, DefectLibraryView defect, Integer toStatus) {
        assertNotDeveloper(user, developerRefusal("transition defect status"));
        if (hasRole(user, ROLE_ADMIN) || memberRole(user, defect.projectId()) >= 2) {
            return;
        }
        boolean fixAction = toStatus != null && (toStatus == 2 || toStatus == 3);
        boolean verifyAction = toStatus != null && (toStatus == 4 || toStatus == 5 || toStatus == 6);
        if (fixAction && Objects.equals(defect.assigneeId(), user.userId())) {
            return;
        }
        if (verifyAction && defect.reporterId() == user.userId()) {
            return;
        }
        throw new ServiceException("Only the fixer or the reporter may run this transition; the unauthorized change was rejected. "
                + "Open the defect in the Defects page and click Edit to set the fixer to your account, "
                + "or let the fixer or the reporter perform the transition",
                BizErrorCode.FORBIDDEN);
    }

    
    public int memberRole(CurrentUser user, long projectId) {
        return coreProjectClient.memberRole(projectId, user.userId());
    }

    
    public void assertCanViewReport(CurrentUser user, long projectId, String reportType) {
        if ("team_board".equals(reportType)) {
            assertNotDeveloper(user, developerRefusal("view the team board"));
            assertCanManage(user, projectId);
            return;
        }
        if ("personal_review".equals(reportType)) {
            assertNotDeveloper(user, developerRefusal("view review progress"));
        }
        assertCanView(user, projectId);
    }

 
    public void assertCanExportReport(CurrentUser user, long projectId) {
        assertNotDeveloper(user, developerRefusal("export reports"));
        assertCanView(user, projectId);
    }

    
    public void assertCanExportCase(CurrentUser user, long projectId) {
        assertNotDeveloper(user, developerRefusal("export cases"));
        assertCanView(user, projectId);
    }

    
    public void assertCanExportDefect(CurrentUser user, long projectId) {
        assertNotDeveloper(user, developerRefusal("export defects"));
        assertCanView(user, projectId);
    }

    
    public void assertCanViewCoverage(CurrentUser user, long projectId) {
        assertCanView(user, projectId);
    }

 
    public boolean isAdmin(CurrentUser user) {
        return SystemManagerRoles.isAdmin(user == null ? null : user.roles());
    }

    
    public boolean isSystemManager(CurrentUser user) {
        return SystemManagerRoles.isSystemManager(user == null ? null : user.roles());
    }

    private void requireProjectRole(CurrentUser user, long projectId, int minRole, String message) {
        if (coreProjectClient.memberRole(projectId, user.userId()) < minRole) {
            throw new ServiceException(message, BizErrorCode.FORBIDDEN);
        }
    }

    private void assertNotDeveloper(CurrentUser user, String message) {
        if (hasRole(user, ROLE_DEVELOPER)) {
            throw new ServiceException(message, BizErrorCode.FORBIDDEN);
        }
    }

    /**
 * Capability-axis probe: does the account hold at least one of these granted
 * permission keys?
 *
 * <p>Reads the same source the {@code @RequirePermission} interceptor and
 * {@code /api/v1/me/permissions} read, so the grant surface and this guard can
 * never drift apart again. Fail-soft on a core outage: an unreachable role
 * service degrades to "no key granted", which leaves the project-role fallback
 * in charge instead of turning a recoverable outage into a hard refusal.</p>
 */
    private boolean holdsAnyCapability(CurrentUser user, Set<String> keys) {
        if (user == null || coreRoleClient == null) {
            return false;
        }
        Set<String> granted;
        try {
            granted = coreRoleClient.permsOfUser(user.userId());
        } catch (RuntimeException e) {
            LOG.warn("Capability probe for user {} failed, falling back to the project role: {}",
                    user.userId(), e.getMessage());
            return false;
        }
        if (granted == null || granted.isEmpty()) {
            return false;
        }
        for (String key : keys) {
            if (granted.contains(key)) {
                return true;
            }
        }
        return false;
    }

    /** The capability keys this guard accepts for the assignment action
     * (exposed so the wiring tests can pin the front/back agreement). */
    public static Set<String> assignCapabilityKeys() {
        return Collections.unmodifiableSet(ASSIGN_CAPABILITY_KEYS);
    }

    /** The capability keys this guard accepts for the review decision action. */
    public static Set<String> reviewCapabilityKeys() {
        return Collections.unmodifiableSet(REVIEW_CAPABILITY_KEYS);
    }

    private static boolean hasRole(CurrentUser user, String role) {
        return user != null && user.roles() != null && user.roles().contains(role);
    }
}
