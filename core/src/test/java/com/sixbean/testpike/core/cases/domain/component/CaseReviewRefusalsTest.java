package com.sixbean.testpike.core.cases.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static com.sixbean.testpike.core.common.domain.component.RefusalAssertions.assertKey;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Key-anchor contract for the case review refusals: terminal-state interception,
 * disallowed transitions and the three review-lock outcomes each carry a stable
 * dictionary key plus positional values, while the English fallback sentence
 * still names the state, event or holder. The last two cases drive the state
 * machine itself so the wiring, not only the builder, stays covered.
 */
class CaseReviewRefusalsTest {

    @Test
    void terminalApprovedCarriesStateAndAction() {
        ServiceException refusal = CaseReviewRefusals.terminalApproved("Approved", "pass");
        assertKey(refusal, "case.review.terminal_approved", "Approved", "pass");
        assertEquals(BizErrorCode.STATE_MACHINE_REJECT, refusal.getCode());
        assertTrue(refusal.getMessage().contains("Case management"));
    }

    @Test
    void terminalRejectedPointsAtACreateEntry() {
        ServiceException refusal = CaseReviewRefusals.terminalRejected("Rejected", "pass");
        assertKey(refusal, "case.review.terminal_rejected", "Rejected", "pass");
        assertEquals(BizErrorCode.STATE_MACHINE_REJECT, refusal.getCode());
        assertTrue(refusal.getMessage().contains("Need changes"));
    }

    @Test
    void transitionNotAllowedListsWhatIsAvailable() {
        ServiceException refusal = CaseReviewRefusals.transitionNotAllowed("Executing", "pass", "none");
        assertKey(refusal, "case.review.transition_not_allowed", "Executing", "pass", "none");
        assertEquals(BizErrorCode.STATE_MACHINE_REJECT, refusal.getCode());
    }

    @Test
    void lockExpiredNamesTheLeaseMinutes() {
        ServiceException refusal = CaseReviewRefusals.lockExpired(30);
        assertKey(refusal, "case.review.lock_expired", 30);
        assertEquals(BizErrorCode.RESOURCE_CONFLICT, refusal.getCode());
        assertTrue(refusal.getMessage().contains("Review workbench"));
    }

    @Test
    void lockChangedNamesTheCaseId() {
        ServiceException refusal = CaseReviewRefusals.lockChanged(42);
        assertKey(refusal, "case.review.lock_changed", 42);
        assertEquals(BizErrorCode.RESOURCE_CONFLICT, refusal.getCode());
    }

    @Test
    void lockOccupiedNamesTheHolder() {
        ServiceException refusal = CaseReviewRefusals.lockOccupied("tester");
        assertKey(refusal, "case.review.lock_occupied", "tester");
        assertEquals(BizErrorCode.RESOURCE_CONFLICT, refusal.getCode());
    }

    @Test
    void stateMachineRefusesATerminalCaseWithItsKey() {
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> CaseStatusMachine.transition(CaseStatus.APPROVED.code(), CaseEvent.PASS));
        assertEquals("case.review.terminal_approved", refusal.getMessageKey());
        assertEquals(BizErrorCode.STATE_MACHINE_REJECT, refusal.getCode());
    }

    @Test
    void stateMachineRefusesAnUnsupportedTransitionWithItsKey() {
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> CaseStatusMachine.transition(CaseStatus.PENDING_REVIEW.code(), CaseEvent.EDIT_SAVE));
        assertEquals("case.review.transition_not_allowed", refusal.getMessageKey());
        assertEquals(BizErrorCode.STATE_MACHINE_REJECT, refusal.getCode());
    }
}
