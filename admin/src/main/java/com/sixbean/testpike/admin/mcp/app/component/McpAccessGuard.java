package com.sixbean.testpike.admin.mcp.app.component;

import com.sixbean.testpike.admin.auth.api.dto.CurrentUser;
import com.sixbean.testpike.admin.project.app.component.ProjectAccessGuard;
import com.sixbean.testpike.common.exception.BizErrorCode;

import com.sixbean.testpike.common.exception.ServiceException;
import org.springframework.stereotype.Component;


@Component
public class McpAccessGuard {

    private final ProjectAccessGuard projectAccessGuard;

    public McpAccessGuard(ProjectAccessGuard projectAccessGuard) {
        this.projectAccessGuard = projectAccessGuard;
    }

    
    public void assertCanManage(CurrentUser user) {
        if (!projectAccessGuard.isAdmin(user)) {
            throw new ServiceException(
                    "The MCP Servers page can only be managed by system administrators. To register"
                            + " or change an MCP service, ask a system administrator to sign in with"
                            + " an admin account and operate on the MCP Servers page.",
                    BizErrorCode.FORBIDDEN).withMessageKey("admin.mcpAdminOnly");
        }
    }
}
