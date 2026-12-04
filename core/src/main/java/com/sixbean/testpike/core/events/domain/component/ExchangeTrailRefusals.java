package com.sixbean.testpike.core.events.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for the gated exchange-trail read doors
 * (reveal one sealed header, read the unclipped trail).
 *
 * <p>Every sentence names the offending input with its current value, quotes
 * the on-screen entry that repairs it and states the next action. Each refusal
 * carries its stable dictionary key plus positional values; the English
 * sentence stays as the fallback for clients that cannot render the key.
 *
 * <p>Quoted UI labels must match the shipped wording of the process details
 * drawer. Keep them in sync when the screen changes.
 */
public final class ExchangeTrailRefusals {

    private ExchangeTrailRefusals() {
    }

    /** The step was stored without encryption, so no plaintext can come back. */
    public static ServiceException unsealedShape(String field) {
        String message = "The sealed value of field \"" + field + "\" was never"
                + " encrypted: the encryption service was not configured when the step ran."
                + " Set the key under System Settings, then run the test again to obtain a new"
                + " sealed value (Process details drawer).";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("events.trail.unsealed_shape", field);
    }

    /** The asked field has no sealed value on this step. */
    public static ServiceException fieldNotSealed(String field, String availableFields) {
        String message = "Field \"" + field + "\" has no sealed value on this step, so it cannot"
                + " be revealed. Fields available on this step: " + availableFields + "."
                + " Only sensitive header families such as authorization, cookie and set-cookie"
                + " are sealed; select one of the listed fields and retry (Process details drawer).";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("events.trail.field_not_sealed", field, availableFields);
    }

    /** The addressed process event no longer exists. */
    public static ServiceException rowMissing(String jobKind, long eventId) {
        String message = "No process event row was found for job " + jobKind + " id " + eventId
                + " - the run may have been trimmed away by retention. Run the test again, then"
                + " open the latest step from the row action (Process details drawer).";
        return new ServiceException(message, BizErrorCode.NOT_FOUND)
                .withMessageKey("events.trail.row_missing", jobKind, eventId);
    }

    /** The addressed event belongs to another object's run. */
    public static ServiceException stepNotOwned(long eventId) {
        String message = "Step id " + eventId + " does not belong to the current object's test"
                + " run. Reopen the matching run from this page's row action and retry"
                + " (Process details drawer).";
        return new ServiceException(message, BizErrorCode.FORBIDDEN)
                .withMessageKey("events.trail.step_not_owned", eventId);
    }
}
