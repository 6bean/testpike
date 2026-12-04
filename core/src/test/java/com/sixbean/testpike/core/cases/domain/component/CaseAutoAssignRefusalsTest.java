package com.sixbean.testpike.core.cases.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Key-anchor contract for the automatic assignment refusals: every sentence
 * the flow can refuse with carries a stable dictionary key (so the interface
 * layer renders it in the user's language) plus the offending value as a
 * positional parameter, while the English sentence stays as the fallback and
 * still names that value.
 */
class CaseAutoAssignRefusalsTest {

    private static void assertKey(ServiceException refusal, String expectedKey, String... params) {
        assertEquals(expectedKey, refusal.getMessageKey());
        Object[] actual = refusal.getParams() == null ? new Object[0] : refusal.getParams();
        assertEquals(params.length, actual.length);
        for (int i = 0; i < params.length; i++) {
            assertEquals(params[i], actual[i]);
            assertTrue(refusal.getMessage().contains(params[i]),
                    "fallback sentence must name the offending value: " + params[i]);
        }
    }

    @Test
    void noCandidateCarriesItsKey() {
        ServiceException refusal = CaseAutoAssignRefusals.noCandidate();
        assertKey(refusal, "case.autoAssign.no_candidates");
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
        assertTrue(refusal.getMessage().contains("tester role"));
    }

    @Test
    void caseMissingCarriesItsKey() {
        ServiceException refusal = CaseAutoAssignRefusals.caseMissing();
        assertKey(refusal, "case.autoAssign.case_missing");
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
    }

    @Test
    void caseForeignProjectCarriesItsKey() {
        ServiceException refusal = CaseAutoAssignRefusals.caseForeignProject();
        assertKey(refusal, "case.autoAssign.case_foreign_project");
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
    }

    @Test
    void statusBlockedCarriesTheCaseId() {
        assertKey(CaseAutoAssignRefusals.statusBlocked(4211L),
                "case.autoAssign.status_blocked", "4211");
        assertEquals(BizErrorCode.VALIDATION_ERROR, CaseAutoAssignRefusals.statusBlocked(7L).getCode());
    }

    @Test
    void projectMissingKeepsTheNotFoundCode() {
        ServiceException refusal = CaseAutoAssignRefusals.projectMissing();
        assertKey(refusal, "case.autoAssign.project_missing");
        assertEquals(BizErrorCode.NOT_FOUND, refusal.getCode());
    }
}
