package com.sixbean.testpike.core.project.domain.service;

import com.sixbean.testpike.common.exception.BizErrorCode;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.program.domain.component.ProjectRoleExpansion;
import com.sixbean.testpike.core.project.domain.component.ProjectRoleResolver;
import org.springframework.stereotype.Service;

/**
 * <p>Role lookups consume ProjectRoleExpansion — the single point where direct grants
 * and active program (group) grants become one effective role. Existence checks stay
 * on ProjectService. No second decision path is allowed (no double lookup).
 *
 */
@Service
public class ProjectAccessServiceImpl implements ProjectAccessService {

    private final ProjectService projectService;

    /** Direct ∪ group expansion single point. */
    private final ProjectRoleExpansion roleExpansion;

    public ProjectAccessServiceImpl(ProjectService projectService,
                                    ProjectRoleExpansion roleExpansion) {
        this.projectService = projectService;
        this.roleExpansion = roleExpansion;
    }

    /**
     * Effective project role: 0 none, 1 member (direct or group-expanded), 2 direct owner.
     */
    public int getMemberRole(long projectId, long userId) {
        return roleExpansion.effectiveRole(projectId, userId);
    }

    
    public void requireProjectMember(long projectId, long userId) {
        requireProject(projectId);
        // threshold predicate stays single-sourced in ProjectRoleResolver.isMemberRole
        if (!ProjectRoleResolver.isMemberRole(roleExpansion.effectiveRole(projectId, userId))) {
            throw new ServiceException("You are not a member of this project, so its resources are not accessible. "
                    + "Ask a project administrator to open the Projects page, enter the Members tab of the project "
                    + "detail page and click Add Member to include you, then retry.",
                    BizErrorCode.FORBIDDEN);
        }
    }

    
    public void requireProjectOwner(long projectId, long userId) {
        requireProject(projectId);
        // owner semantics unchanged: effectiveRole reaches 2 only through a direct grant
        // (short-circuited inside the expansion component), so a program owner never
        // upgrades to project owner — write paths stay direct-grant governed.
        if (!ProjectRoleResolver.isOwnerRole(roleExpansion.effectiveRole(projectId, userId))) {
            throw new ServiceException("Only the project owner can run this operation. Open the Projects page, "
                    + "enter the Members tab of the project detail page, and ask the current owner to select you "
                    + "and click Set as Owner to hand over, then retry.",
                    BizErrorCode.FORBIDDEN);
        }
    }

    private void requireProject(long projectId) {
        if (!projectService.exists(projectId)) {
            throw new ServiceException("The project does not exist or has been deleted. Check the selected "
                    + "project on the Projects page; if it was archived, ask a system administrator to restore "
                    + "it from the Archived projects view.",
                    BizErrorCode.NOT_FOUND);
        }
    }
}
