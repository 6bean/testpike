package com.sixbean.testpike.common.approval;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Approval transition refusals must carry the stable message key plus the
 * positional values the reader-language sentence interpolates, so the caller
 * can render the sentence in its own language; the backend sentence stays the
 * fallback for older clients.
 */
class ApprovalStateMachineRefusalKeysTest {

    @Test
    void terminalStateRefusalCarriesStableKey() {
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> ApprovalStateMachine.transition(
                        ApprovalStatus.RETIRED.code(), ApprovalEvent.APPROVE, "SKILL"));

        assertEquals("approval.transition.terminalState", refusal.getMessageKey());
        assertArrayEquals(new Object[]{
                        "SKILL", ApprovalStatus.RETIRED.label(), ApprovalEvent.APPROVE.label()},
                refusal.getParams());
    }

    @Test
    void disallowedTransitionCarriesStableKey() {
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> ApprovalStateMachine.transition(
                        ApprovalStatus.DRAFT.code(), ApprovalEvent.APPROVE, "SKILL"));

        assertEquals("approval.transition.stateNotAllowed", refusal.getMessageKey());
        assertArrayEquals(new Object[]{
                        "SKILL", ApprovalStatus.DRAFT.label(), ApprovalEvent.APPROVE.label()},
                refusal.getParams());
    }
}
