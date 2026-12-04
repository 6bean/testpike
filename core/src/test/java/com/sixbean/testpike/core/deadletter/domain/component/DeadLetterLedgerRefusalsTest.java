package com.sixbean.testpike.core.deadletter.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static com.sixbean.testpike.core.common.domain.component.RefusalAssertions.assertKey;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Key-anchor contract for the dead-letter ledger refusals: each required field
 * has its own stable dictionary key so the interface layer can render the
 * sentence in the user's language, while the English fallback still names the
 * field and the page that repairs it.
 */
class DeadLetterLedgerRefusalsTest {

    @Test
    void fingerprintRequiredCarriesItsKey() {
        ServiceException refusal = DeadLetterLedgerRefusals.fingerprintRequired();
        assertKey(refusal, "deadletter.ledger.fingerprint_required");
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
        assertTrue(refusal.getMessage().contains("message_fingerprint"));
    }

    @Test
    void queueNameRequiredCarriesItsKey() {
        ServiceException refusal = DeadLetterLedgerRefusals.queueNameRequired();
        assertKey(refusal, "deadletter.ledger.queue_name_required");
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
        assertTrue(refusal.getMessage().contains("queue_name"));
    }

    @Test
    void payloadRequiredCarriesItsKey() {
        ServiceException refusal = DeadLetterLedgerRefusals.payloadRequired();
        assertKey(refusal, "deadletter.ledger.payload_required");
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
        assertTrue(refusal.getMessage().contains("payload_json"));
    }

    @Test
    void failureClassRequiredCarriesItsKey() {
        ServiceException refusal = DeadLetterLedgerRefusals.failureClassRequired();
        assertKey(refusal, "deadletter.ledger.failure_class_required");
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
        assertTrue(refusal.getMessage().contains("failure_class"));
    }
}
