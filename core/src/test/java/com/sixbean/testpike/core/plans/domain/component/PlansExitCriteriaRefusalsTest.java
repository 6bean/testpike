package com.sixbean.testpike.core.plans.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Stable message-key contract for the exit criteria of a test plan: every
 * refusal must carry its dictionary key, the validating business code, a
 * fallback sentence that names the offending input and the repair entry, and
 * the positional params the locale sentence interpolates.
 */
class PlansExitCriteriaRefusalsTest {

    @Test
    void passRateOutOfRangeCarriesCurrentValue() {
        ServiceException e = PlansExitCriteriaRefusals.passRateOutOfRange(1.5);
        assertEquals("plans.exitCriteria.pass_rate_out_of_range", e.getMessageKey());
        assertEquals(Integer.valueOf(BizErrorCode.VALIDATION_ERROR), e.getCode());
        assertTrue(e.getMessage().contains("1.5"), "offending input named: " + e.getMessage());
        assertTrue(e.getMessage().contains(PlansExitCriteriaRefusals.PLAN_EDIT_ENTRY),
                "repair entry quoted: " + e.getMessage());
        assertEquals(1, e.getParams().length);
        assertEquals(1.5, e.getParams()[0]);
    }

    @Test
    void rubricNameRequiredQuotesEntry() {
        ServiceException e = PlansExitCriteriaRefusals.rubricNameRequired();
        assertEquals("plans.exitCriteria.rubric_name_required", e.getMessageKey());
        assertEquals(Integer.valueOf(BizErrorCode.VALIDATION_ERROR), e.getCode());
        assertTrue(e.getMessage().contains(PlansExitCriteriaRefusals.PLAN_EDIT_ENTRY),
                "repair entry quoted: " + e.getMessage());
    }

    @Test
    void rubricDomainRequiredQuotesEntry() {
        ServiceException e = PlansExitCriteriaRefusals.rubricDomainRequired();
        assertEquals("plans.exitCriteria.rubric_domain_required", e.getMessageKey());
        assertEquals(Integer.valueOf(BizErrorCode.VALIDATION_ERROR), e.getCode());
        assertTrue(e.getMessage().contains(PlansExitCriteriaRefusals.PLAN_EDIT_ENTRY),
                "repair entry quoted: " + e.getMessage());
    }

    @Test
    void evalRateRequiredShowsExample() {
        ServiceException e = PlansExitCriteriaRefusals.evalRateRequired();
        assertEquals("plans.exitCriteria.eval_rate_required", e.getMessageKey());
        assertEquals(Integer.valueOf(BizErrorCode.VALIDATION_ERROR), e.getCode());
        assertTrue(e.getMessage().contains("0.8"), "example shown: " + e.getMessage());
    }

    @Test
    void evalRateOutOfRangeCarriesCurrentValue() {
        ServiceException e = PlansExitCriteriaRefusals.evalRateOutOfRange(-0.2);
        assertEquals("plans.exitCriteria.eval_rate_out_of_range", e.getMessageKey());
        assertEquals(Integer.valueOf(BizErrorCode.VALIDATION_ERROR), e.getCode());
        assertTrue(e.getMessage().contains("-0.2"), "offending input named: " + e.getMessage());
        assertEquals(1, e.getParams().length);
        assertEquals(-0.2, e.getParams()[0]);
    }
}
