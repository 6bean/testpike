package com.sixbean.testpike.core.cases.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for the case review surface: terminal-state
 * interception, disallowed state transitions, and the three review-lock
 * outcomes (expired lease, ownership race, held by another reviewer).
 *
 * <p>Every sentence names the offending state, event or holder, quotes the
 * on-screen entry that repairs it and states the next action. Each refusal
 * carries its stable dictionary key plus positional values; the English
 * sentence stays as the fallback for clients that cannot render the key.
 *
 * <p>Quoted UI labels must match the shipped wording of the case library and
 * the review workbench. Keep them in sync when the screens change.
 */
public final class CaseReviewRefusals {

    private CaseReviewRefusals() {
    }

    public static ServiceException terminalApproved(String label, String eventCode) {
        String message = "The case is already in a final state (" + label + "), so the action "
                + eventCode + " was blocked - reopen the case from \"Case management\", edit the"
                + " title, preconditions, steps or expected results and save; it returns to"
                + " \"Pending review\" and re-enters the review queue";
        return new ServiceException(message, BizErrorCode.STATE_MACHINE_REJECT)
                .withMessageKey("case.review.terminal_approved", label, eventCode);
    }

    public static ServiceException terminalRejected(String label, String eventCode) {
        String message = "The case is already in a final state (" + label + "), so the action "
                + eventCode + " was blocked - the review verdict is closed and the platform has no"
                + " entry to reopen the review; create a new case in \"Case management\" from the"
                + " revised content, or select \"Need changes\" during the review next time";
        return new ServiceException(message, BizErrorCode.STATE_MACHINE_REJECT)
                .withMessageKey("case.review.terminal_rejected", label, eventCode);
    }

    public static ServiceException transitionNotAllowed(String label, String eventCode, String canDo) {
        String message = "The case is in state (" + label + "), which does not allow the action "
                + eventCode + "; allowed now: " + (canDo.isEmpty() ? "none" : canDo)
                + " - handle the case from \"Review workbench\" when it is pending or in review,"
                + " or edit and save it in \"Case management\" so a case needing changes returns"
                + " to pending review";
        return new ServiceException(message, BizErrorCode.STATE_MACHINE_REJECT)
                .withMessageKey("case.review.transition_not_allowed", label, eventCode, canDo.isEmpty() ? "none" : canDo);
    }

    public static ServiceException lockExpired(long ttlMinutes) {
        String message = "The review lock expired (" + ttlMinutes + " minutes without a heartbeat"
                + " release it automatically), so this renewal took no effect - reopen the case"
                + " from \"Review workbench\" to enter editing and acquire the lock again; copy"
                + " your unsaved comments first, then paste them after reopening";
        return new ServiceException(message, BizErrorCode.RESOURCE_CONFLICT)
                .withMessageKey("case.review.lock_expired", String.valueOf(ttlMinutes));
    }

    public static ServiceException lockChanged(long caseId) {
        String message = "The review lock of the case (id " + caseId + ") changed state (another"
                + " reviewer just released it) - reopen the case from \"Review workbench\" to"
                + " acquire the review lock again";
        return new ServiceException(message, BizErrorCode.RESOURCE_CONFLICT)
                .withMessageKey("case.review.lock_changed", String.valueOf(caseId));
    }

    public static ServiceException lockOccupied(String holderName) {
        String message = "The case is being reviewed by " + holderName + ", so it is read-only -"
                + " wait until the holder submits a verdict or leaves editing, then reopen the case"
                + " from \"Review workbench\" to enter editing; you can handle other pending cases"
                + " in the workbench list meanwhile";
        return new ServiceException(message, BizErrorCode.RESOURCE_CONFLICT)
                .withMessageKey("case.review.lock_occupied", holderName);
    }
}
