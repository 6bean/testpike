package com.sixbean.testpike.core.cases.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for the automatic case assignment flow: no
 * available tester, missing case ids, cases from another project, cases in a
 * status that cannot be assigned, and a project that is gone.
 *
 * <p>Every sentence names the offending value, quotes the on-screen entry that
 * repairs it and states the next action. Each refusal carries its stable
 * dictionary key plus positional values; the English sentence stays as the
 * fallback for clients that cannot render the key.
 *
 * <p>Quoted UI labels must match the shipped wording of the case library and
 * project pages. Keep them in sync when the screens change.
 */
public final class CaseAutoAssignRefusals {

    private CaseAutoAssignRefusals() {
    }

    public static ServiceException noCandidate() {
        String message = "No tester in this project can take cases yet"
                + " - open Project management, add a member with the tester role on the"
                + " member management tab, then run the automatic assignment again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("case.autoAssign.no_candidates");
    }

    public static ServiceException caseMissing() {
        String message = "Some selected cases do not exist"
                + " - refresh the list in the case library and tick the cases still"
                + " listed, then run the automatic assignment again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("case.autoAssign.case_missing");
    }

    public static ServiceException caseForeignProject() {
        String message = "The selected cases belong to another project (cross-project"
                + " references are rejected) - switch to the owning project in the top"
                + " bar (project entry: Project management) and run the assignment again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("case.autoAssign.case_foreign_project");
    }

    public static ServiceException statusBlocked(Object caseId) {
        String message = "Case " + caseId + " is not in an assignable status: only cases"
                + " waiting for review or under review can be assigned - move the case"
                + " back to review in the case library, then assign again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("case.autoAssign.status_blocked", String.valueOf(caseId));
    }

    public static ServiceException projectMissing() {
        String message = "The project does not exist or has been deleted"
                + " - open Project management, confirm the project is still listed,"
                + " then try again";
        return new ServiceException(message, BizErrorCode.NOT_FOUND)
                .withMessageKey("case.autoAssign.project_missing");
    }
}
