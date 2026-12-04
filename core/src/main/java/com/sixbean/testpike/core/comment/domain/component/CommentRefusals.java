package com.sixbean.testpike.core.comment.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for comment creation: the host identity gate,
 * the empty-body gate, the length gate and the host type gate live here so the
 * guidance sentence, the dictionary key and the positional values cannot drift
 * apart.
 *
 * <p>Every refusal names the offending value, points at the screen or field
 * that repairs it, and keeps the English sentence as the fallback for clients
 * that cannot render the key. Quoted screen names must match the shipped
 * wording of the review workbench and case management surfaces.
 */
public final class CommentRefusals {

    /** Screen that renders the review workbench comment area. */
    public static final String REVIEW_WORKBENCH = "the review workbench page";

    /** Screen that renders the case comment area. */
    public static final String CASE_MANAGEMENT = "the case management page";

    private CommentRefusals() {
    }

    public static ServiceException hostIdInvalid(Object current) {
        String message = "Comment host id is invalid (current: " + current
                + ") - please open " + REVIEW_WORKBENCH + " or " + CASE_MANAGEMENT
                + " and post the comment from its comment area (hostId parameter, example 12)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("comment.create.host_id_invalid", String.valueOf(current));
    }

    public static ServiceException contentRequired() {
        String message = "Comment content is empty - please fill in the comment box before you send it"
                + " (content parameter, example a one-line description of the problem)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("comment.create.content_required");
    }

    public static ServiceException contentTooLong(int max, int actual) {
        String message = "Comment content is too long (limit " + max + " characters, submitted " + actual
                + " characters) - please shorten it or split it into several comments, then send again"
                + " (content parameter, example 1200)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("comment.create.content_too_long", String.valueOf(max), String.valueOf(actual));
    }

    public static ServiceException hostTypeInvalid(Object current) {
        String message = "Comment host type is unknown (current: " + current
                + "; supported: review, case, batch report, defect) - please open the matching business page"
                + " (for example " + REVIEW_WORKBENCH + " for review comments) and post from its comment area"
                + " instead of calling the endpoint directly (hostType parameter, example review)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("comment.host.type_invalid", String.valueOf(current));
    }
}
