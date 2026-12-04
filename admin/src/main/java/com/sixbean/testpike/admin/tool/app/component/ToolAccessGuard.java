package com.sixbean.testpike.admin.tool.app.component;

import com.sixbean.testpike.admin.auth.api.dto.CurrentUser;
import com.sixbean.testpike.admin.project.app.component.ProjectAccessGuard;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.springframework.stereotype.Component;

/**
 * <ul>
 * </ul>
 *
 */
@Component
public class ToolAccessGuard {

    private final ProjectAccessGuard projectAccessGuard;

    public ToolAccessGuard(ProjectAccessGuard projectAccessGuard) {
        this.projectAccessGuard = projectAccessGuard;
    }

    
    public void assertCanManage(CurrentUser user, Long projectId) {
        if (projectId == null) {
            if (!projectAccessGuard.isAdmin(user)) {
                throw new ServiceException(
                        "System-level tools are restricted to system administrators (the signed-in account is not one). "
                        + "Ask a system administrator to grant this account the system administrator role from "
                        + "System Management - User Management, then retry.",
                        BizErrorCode.FORBIDDEN).withMessageKey("admin.toolSystemLevelAdmin");
            }
            return;
        }
        projectAccessGuard.assertCanManage(user, projectId);
    }

    
    public void assertAdmin(CurrentUser user) {
        requireAdmin(user, "Tool invocation history is visible to system administrators only; please contact an administrator.",
                "admin.toolHistoryAdmin");
    }

    
    public void assertAdmin(CurrentUser user, String wireMessage, String messageKey) {
        requireAdmin(user, wireMessage, messageKey);
    }

    private void requireAdmin(CurrentUser user, String message, String messageKey) {
        if (!projectAccessGuard.isAdmin(user)) {
            throw new ServiceException(message, BizErrorCode.FORBIDDEN).withMessageKey(messageKey);
        }
    }
}
