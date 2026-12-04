package com.sixbean.testpike.core.cases.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Stable message-key contract for the case-management internal door: every
 * refusal must carry its dictionary key, the business code that drives the http
 * status, and a fallback sentence that names the missing input and the repair
 * entry on the case-management page.
 */
class CaseInternalRefusalsTest {

    @Test
    void rollbackVersionRequiredNamesVersionAndEntry() {
        ServiceException e = CaseInternalRefusals.rollbackVersionRequired();
        assertEquals("case.internal.err.rollbackVersionRequired", e.getMessageKey());
        assertEquals(Integer.valueOf(BizErrorCode.VALIDATION_ERROR), e.getCode());
        assertTrue(e.getMessage().contains("version"), "missing input named: " + e.getMessage());
        assertTrue(e.getMessage().contains(CaseInternalRefusals.CASE_MANAGEMENT_ENTRY),
                "repair entry quoted: " + e.getMessage());
    }

    @Test
    void flakyFlagRequiredNamesFlagAndEntry() {
        ServiceException e = CaseInternalRefusals.flakyFlagRequired();
        assertEquals("case.internal.err.flakyFlagRequired", e.getMessageKey());
        assertEquals(Integer.valueOf(BizErrorCode.VALIDATION_ERROR), e.getCode());
        assertTrue(e.getMessage().contains("isolated"), "missing input named: " + e.getMessage());
        assertTrue(e.getMessage().contains(CaseInternalRefusals.CASE_MANAGEMENT_ENTRY),
                "repair entry quoted: " + e.getMessage());
    }

    @Test
    void excellentFlagRequiredNamesFlagAndEntry() {
        ServiceException e = CaseInternalRefusals.excellentFlagRequired();
        assertEquals("case.internal.err.excellentFlagRequired", e.getMessageKey());
        assertEquals(Integer.valueOf(BizErrorCode.VALIDATION_ERROR), e.getCode());
        assertTrue(e.getMessage().contains("excellent"), "missing input named: " + e.getMessage());
        assertTrue(e.getMessage().contains(CaseInternalRefusals.CASE_MANAGEMENT_ENTRY),
                "repair entry quoted: " + e.getMessage());
    }

    @Test
    void excellentVersionRequiredNamesVersionAndEntry() {
        ServiceException e = CaseInternalRefusals.excellentVersionRequired();
        assertEquals("case.internal.err.excellentVersionRequired", e.getMessageKey());
        assertEquals(Integer.valueOf(BizErrorCode.VALIDATION_ERROR), e.getCode());
        assertTrue(e.getMessage().contains("version"), "missing input named: " + e.getMessage());
        assertTrue(e.getMessage().contains(CaseInternalRefusals.CASE_MANAGEMENT_ENTRY),
                "repair entry quoted: " + e.getMessage());
    }

    @Test
    void operatorRequiredNamesHeaderAndRepair() {
        ServiceException e = CaseInternalRefusals.operatorRequired();
        assertEquals("case.internal.err.operatorRequired", e.getMessageKey());
        assertEquals(Integer.valueOf(BizErrorCode.VALIDATION_ERROR), e.getCode());
        assertTrue(e.getMessage().contains("X-Operator-Id"), "missing input named: " + e.getMessage());
    }
}
