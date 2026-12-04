package com.sixbean.testpike.core.executor.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static com.sixbean.testpike.core.common.domain.component.RefusalAssertions.assertKey;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Key-anchor contract for the executor refusals: each registration, heartbeat,
 * self-check and snapshot payload fault carries its own stable dictionary key,
 * so the interface layer can render the sentence in the user's language while
 * the English fallback still names the offending value and the page that
 * repairs it.
 */
class ExecutorRefusalsTest {

    @Test
    void registerNameRequiredCarriesItsKey() {
        ServiceException refusal = ExecutorRefusals.registerNameRequired();
        assertKey(refusal, "executor.registry.name_required");
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
        assertTrue(refusal.getMessage().contains("name"));
    }

    @Test
    void registerNameTooLongCarriesTheLength() {
        ServiceException refusal = ExecutorRefusals.registerNameTooLong(64);
        assertKey(refusal, "executor.registry.name_too_long", 64);
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
        assertTrue(refusal.getMessage().contains("50"));
    }

    @Test
    void heartbeatNotRegisteredCarriesTheExecutorId() {
        ServiceException refusal = ExecutorRefusals.heartbeatNotRegistered(42L);
        assertKey(refusal, "executor.registry.heartbeat_not_registered", 42L);
        assertEquals(BizErrorCode.NOT_FOUND, refusal.getCode());
    }

    @Test
    void selfCheckNotFoundCarriesTheExecutorId() {
        ServiceException refusal = ExecutorRefusals.selfCheckNotFound(7L);
        assertKey(refusal, "executor.registry.self_check_not_found", 7L);
        assertEquals(BizErrorCode.NOT_FOUND, refusal.getCode());
    }

    @Test
    void snapshotShapeInvalidNamesTheReceivedType() {
        ServiceException refusal = ExecutorRefusals.snapshotShapeInvalid("String");
        assertKey(refusal, "executor.snapshot.shape_invalid", "String");
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
        assertTrue(refusal.getMessage().contains("protocolSnapshots"));
    }

    @Test
    void snapshotStepNoMissingNamesTheElementPosition() {
        ServiceException refusal = ExecutorRefusals.snapshotStepNoMissing(3);
        assertKey(refusal, "executor.snapshot.step_no_missing", 3);
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
        assertTrue(refusal.getMessage().contains("stepNo"));
    }

    @Test
    void snapshotStepNoNotNumberQuotesTheValue() {
        ServiceException refusal = ExecutorRefusals.snapshotStepNoNotNumber("one");
        assertKey(refusal, "executor.snapshot.step_no_not_number", "one");
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
    }

    @Test
    void snapshotSerializeFailedNamesTheCause() {
        ServiceException refusal = ExecutorRefusals.snapshotSerializeFailed("self reference");
        assertKey(refusal, "executor.snapshot.serialize_failed", "self reference");
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
    }
}
