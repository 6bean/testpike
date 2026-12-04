package com.sixbean.testpike.core.deadletter.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for recording a dead letter into the ledger:
 * the four required fields of the ledger input (message fingerprint, source
 * queue name, raw payload, failure class) are validated before any row is
 * written.
 *
 * <p>Every sentence names the missing field and its current value, quotes the
 * on-screen entry that repairs it and states the next action. Each refusal
 * carries its stable dictionary key plus positional values; the English
 * sentence stays as the fallback for clients that cannot render the key.
 *
 * <p>Quoted UI labels must match the shipped wording of the dead letters page.
 * Keep them in sync when the screen changes.
 */
public final class DeadLetterLedgerRefusals {

    private DeadLetterLedgerRefusals() {
    }

    public static ServiceException fingerprintRequired() {
        String message = "The dead-letter ledger entry has no message fingerprint"
                + " (message_fingerprint is empty), so duplicates cannot be detected and a"
                + " replay cannot be located. Fill in the message body hash where the consumer"
                + " records the dead letter, then retry (Dead Letters page).";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("deadletter.ledger.fingerprint_required");
    }

    public static ServiceException queueNameRequired() {
        String message = "The dead-letter ledger entry has no source queue name"
                + " (queue_name is empty), so the owning queue cannot be decided. Check the"
                + " queue name on the Dead Letters page, fill it in and retry (Dead Letters page).";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("deadletter.ledger.queue_name_required");
    }

    public static ServiceException payloadRequired() {
        String message = "The dead-letter ledger entry has no message payload"
                + " (payload_json is empty), so a replay would have nothing to resend. Enter the"
                + " raw JSON the consumer received and retry (Dead Letters page).";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("deadletter.ledger.payload_required");
    }

    public static ServiceException failureClassRequired() {
        String message = "The dead-letter ledger entry has no failure class"
                + " (failure_class is empty). Select the class decided for this message on the"
                + " Dead Letters page and retry (Dead Letters page).";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("deadletter.ledger.failure_class_required");
    }
}
