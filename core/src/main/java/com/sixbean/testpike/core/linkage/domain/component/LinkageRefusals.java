package com.sixbean.testpike.core.linkage.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for the linkage surface: the impact graph query
 * entry and the proposal snapshot write.
 *
 * <p>Every sentence names the offending value, quotes the on-screen entry that
 * repairs it and states the next action. Each refusal carries its stable
 * dictionary key plus positional values; the English sentence stays as the
 * fallback for clients that cannot render the key.
 *
 * <p>Quoted UI labels must match the shipped wording of the linkage panel.
 * Keep them in sync when the screens change.
 */
public final class LinkageRefusals {

    private LinkageRefusals() {
    }

    public static ServiceException graphKindUnsupported(String kind) {
        String message = "The impact graph cannot be queried from object type \"" + kind
                + "\"; supported types are case, requirement, api_spec, web_element and defect -"
                + " select an existing object of a supported type in its list page and retry";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("linkage.graph.unsupported_kind", String.valueOf(kind));
    }

    public static ServiceException graphStartMissingCase(String kind, long id) {
        String message = "The graph start object \"" + kind + "\" #" + id
                + " no longer exists (it may have been deleted) - reopen the Cases or Requirements"
                + " list, select an existing object and retry";
        return new ServiceException(message, BizErrorCode.NOT_FOUND)
                .withMessageKey("linkage.graph.start_missing_case", String.valueOf(kind), id);
    }

    public static ServiceException graphStartMissingOther(String kind, long id) {
        String message = "The graph start object \"" + kind + "\" #" + id
                + " no longer exists (it may have been deleted) - reopen the API Contracts, Page"
                + " Elements or Defects list, select an existing object and retry";
        return new ServiceException(message, BizErrorCode.NOT_FOUND)
                .withMessageKey("linkage.graph.start_missing_other", String.valueOf(kind), id);
    }

    public static ServiceException proposalImpactRequired() {
        String message = "The proposal snapshot must name the impact row it belongs to (field"
                + " impactId); open the \"Pending Uncommitted Changes\" panel or run the impact"
                + " query to get the row id, then submit the proposal again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("linkage.proposal.impact_required");
    }

    public static ServiceException proposalContentRequired() {
        String message = "Either the proposal content or the unavailability reason must be filled"
                + " in; an empty snapshot is not saved as a draft - enter the suggested change in"
                + " \"Proposal Content\" or explain why it cannot be applied in \"Unavailability"
                + " Reason\", then retry";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("linkage.proposal.content_required");
    }

    public static ServiceException proposalImpactMissing(long impactId) {
        String message = "Impact row " + impactId + " does not exist; it may already have been"
                + " handled or cleaned up - reopen the \"Pending Uncommitted Changes\" panel, check"
                + " the latest row id and submit again; if it still fails, contact an administrator";
        return new ServiceException(message, BizErrorCode.NOT_FOUND)
                .withMessageKey("linkage.proposal.impact_missing", impactId);
    }
}
