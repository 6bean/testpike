package com.sixbean.testpike.core.project.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for the project member doors: removing the last
 * owner, a member write against a project that is gone, and an unsupported
 * role value.
 *
 * <p>Every sentence echoes the offending value, quotes the on-screen entry that
 * repairs it and states the next step. Each refusal carries its stable
 * dictionary key plus positional values; the English sentence stays as the
 * fallback for clients that cannot render the key.
 */
public final class MemberRefusals {

    private static final String MEMBERS_ENTRY = "\"Members\"";

    private MemberRefusals() {
    }

    public static ServiceException lastOwnerRequired() {
        String message = "The project keeps at least one owner - open the " + MEMBERS_ENTRY
                + " page, select the member who takes over, click \"Set as owner\" to finish the"
                + " handover, then remove the former owner";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("project.member.last_owner_required");
    }

    public static ServiceException projectMissing(long projectId) {
        String message = "Project " + projectId + " does not exist or has been deleted - confirm the"
                + " project on the \"Projects\" page; an archived project can be restored by a"
                + " system administrator through the \"Archive project\" action";
        return new ServiceException(message, BizErrorCode.NOT_FOUND)
                .withMessageKey("project.member.project_missing", String.valueOf(projectId));
    }

    public static ServiceException roleInvalid(int role) {
        String message = "Project role " + role + " is not supported (only 1=member, 2=project owner)"
                + " - set it to 1 or 2 in the \"Role\" dropdown of the " + MEMBERS_ENTRY
                + " page and submit again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("project.member.role_invalid", String.valueOf(role));
    }
}
