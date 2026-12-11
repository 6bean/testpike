package com.sixbean.testpike.core.mcp.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.apiaccess.domain.component.ApiAccessRowOwnership;
import com.sixbean.testpike.core.apiaccess.domain.component.RowProjectLookup;
import org.springframework.stereotype.Component;

/**
 * Draft-side visibility door for the global/program report scopes. The report center
 * page shows scope_type 2/3 rows to system administrators only, so the confirmation
 * loop must not open a second way in: before a grant exists this door asks the very
 * same row-ownership single point (the ADMIN_ONLY_ROW verdict registered with the
 * governance flip) and refuses non-admins with zero pollution. Project-scoped drafts
 * ride the member gate at the api side and need nothing here.
 */
@Component
public class McpToolWriteScopeAdminDoor {

    private final ApiAccessRowOwnership rowOwnership;

    public McpToolWriteScopeAdminDoor(ApiAccessRowOwnership rowOwnership) {
        this.rowOwnership = rowOwnership;
    }

    /** Refuse a non-admin global/program draft before any grant is issued. */
    public void assertDraftAllowed(Integer scopeType, Long operatorId) {
        if (scopeType == null || (scopeType != 2 && scopeType != 3)) {
            return;
        }
        if (rowOwnership.membershipProblem(RowProjectLookup.ADMIN_ONLY_ROW, operatorId) != null) {
            throw new ServiceException("Global and program report drafts are reserved for system"
                    + " administrators (the same visibility tier the report center page applies):"
                    + " switch to a project-scoped report, or ask a platform administrator to"
                    + " issue this draft", BizErrorCode.FORBIDDEN)
                    .withMessageKey("mcp.confirm.report_scope_admin_only", String.valueOf(scopeType));
        }
    }
}
