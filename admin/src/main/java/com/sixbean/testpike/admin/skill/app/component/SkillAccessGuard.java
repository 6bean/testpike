package com.sixbean.testpike.admin.skill.app.component;

import com.sixbean.testpike.admin.auth.api.dto.CurrentUser;
import com.sixbean.testpike.admin.project.app.component.ProjectAccessGuard;
import com.sixbean.testpike.admin.skill.api.dto.SkillView;
import com.sixbean.testpike.common.exception.BizErrorCode;

import com.sixbean.testpike.common.exception.ServiceException;
import org.springframework.stereotype.Component;

import java.util.Objects;

/**
 * <ul>
 * </ul>
 *
 */
@Component
public class SkillAccessGuard {

    private final ProjectAccessGuard projectAccessGuard;

    public SkillAccessGuard(ProjectAccessGuard projectAccessGuard) {
        this.projectAccessGuard = projectAccessGuard;
    }

    
    public void assertCanManage(CurrentUser user, Long projectId) {
        if (projectId == null) {
            if (!projectAccessGuard.isAdmin(user)) {
                throw new ServiceException(
                        "System-level SKILLs are restricted to system administrators (the signed-in account is not one). "
                        + "Ask a system administrator to grant this account the system administrator role from "
                        + "System Management - User Management, then retry.",
                        BizErrorCode.FORBIDDEN).withMessageKey("admin.skillSystemLevelAdmin");
            }
            return;
        }
        projectAccessGuard.assertCanManage(user, projectId);
    }

    
    public void assertCanSubmit(CurrentUser user, SkillView skill) {
        if (!Objects.equals(skill.createdBy(), user.userId())) {
            throw new ServiceException(
                        "Only the creator of this SKILL can submit it for approval (the signed-in account is not the creator). "
                        + "Ask the creator to sign in and press \"Submit for approval\" on the matching row in SKILL Management.",
                        BizErrorCode.FORBIDDEN).withMessageKey("admin.skillSubmitNeedsCreator");
        }
    }
}
