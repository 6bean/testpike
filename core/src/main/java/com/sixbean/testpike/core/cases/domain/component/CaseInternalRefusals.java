package com.sixbean.testpike.core.cases.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for the case-management internal door: rollback
 * with a missing optimistic-lock version, unstable-case isolation without its
 * flag, excellent marking without its flag or version, and a missing operator
 * context.
 *
 * <p>Every sentence names the missing input, quotes the on-screen entry that
 * repairs it and shows a valid example. Each refusal carries its stable
 * dictionary key; the English sentence stays as the fallback for clients that
 * cannot render the key.
 */
public final class CaseInternalRefusals {

    /** Page that hosts the case list, version history and row actions. */
    public static final String CASE_MANAGEMENT_ENTRY = "\"Case management\"";

    private CaseInternalRefusals() {
    }

    public static ServiceException rollbackVersionRequired() {
        String message = "The rollback request is missing the optimistic-lock version - click"
                + " rollback again in the version history of " + CASE_MANAGEMENT_ENTRY
                + " (the request body carries version, for example 3)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("case.internal.err.rollbackVersionRequired");
    }

    public static ServiceException flakyFlagRequired() {
        String message = "The isolation request is missing the isolated flag - submit again from"
                + " the unstable-case switch of " + CASE_MANAGEMENT_ENTRY
                + " (the request body carries isolated and reason)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("case.internal.err.flakyFlagRequired");
    }

    public static ServiceException excellentFlagRequired() {
        String message = "The excellent-mark request is missing the excellent flag - click the star"
                + " again on the case row of " + CASE_MANAGEMENT_ENTRY
                + " (the request body carries excellent and version)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("case.internal.err.excellentFlagRequired");
    }

    public static ServiceException excellentVersionRequired() {
        String message = "The excellent-mark request is missing the optimistic-lock version -"
                + " refresh the case in " + CASE_MANAGEMENT_ENTRY
                + " and submit the star again (the request body carries excellent and version)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("case.internal.err.excellentVersionRequired");
    }

    public static ServiceException operatorRequired() {
        String message = "The operator context (X-Operator-Id) is missing - sign in again; for"
                + " direct API calls send X-Operator-Id in the request header (for example 1001)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("case.internal.err.operatorRequired");
    }
}
