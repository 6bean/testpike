package com.sixbean.testpike.core.cases.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for the case list filters: cross-project
 * listing without the all-projects data scope, and the three enumerated
 * filters (evidence grade, source, automation target) rejecting a value
 * outside their supported set.
 *
 * <p>Every sentence names the offending value, quotes the on-screen entry
 * that repairs it and states the next action. Each refusal carries its stable
 * dictionary key plus positional values; the English sentence stays as the
 * fallback for clients that cannot render the key.
 *
 * <p>Quoted UI labels must match the shipped wording of the case library
 * filter band and the role management page. Keep them in sync when the
 * screens change.
 */
public final class CaseFilterRefusals {

    private CaseFilterRefusals() {
    }

    public static ServiceException allProjectsForbidden() {
        String message = "Only roles whose data scope covers all projects can view cases"
                + " across projects - select a specific project in the filter band of the case"
                + " library, or go to the data scope field on the role management page under"
                + " system management to widen this role, then retry";
        return new ServiceException(message, BizErrorCode.FORBIDDEN)
                .withMessageKey("case.filters.all_projects_forbidden");
    }

    public static ServiceException evidenceGradeUnsupported(Object currentValue) {
        String message = "The evidence grade filter accepts 0 to 3 only (0=none, 1=reported"
                + " off-site, 2=proven off-site, 3=verified on the platform); current value: "
                + currentValue + " - select a single value from 0 to 3 in the evidence grade"
                + " field of the case library filter band, then retry";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("case.filters.evidence_grade_unsupported", String.valueOf(currentValue));
    }

    public static ServiceException sourceFacetUnsupported(Object currentValue) {
        String message = "The source filter accepts chat (in-app conversation), off_agent"
                + " (off-site agent), import or manual only; current value: " + currentValue
                + " - select one of those four values from the source list in the case library"
                + " filter band, then retry";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("case.filters.source_facet_unsupported", String.valueOf(currentValue));
    }

    public static ServiceException automationTargetUnsupported(Object currentValue) {
        String message = "The automation target filter accepts web, app, mp or harmony only;"
                + " current value: " + currentValue + " - select one of those four values in the"
                + " automation target field of the case library filter band, then retry";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("case.filters.automation_target_unsupported", String.valueOf(currentValue));
    }
}
