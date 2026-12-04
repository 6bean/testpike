package com.sixbean.testpike.core.plans.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for the exit criteria of a test plan: the pass
 * rate threshold, the rubric family of the AI evaluation gate and its pass
 * rate.
 *
 * <p>Every sentence names the offending input, quotes the on-screen entry that
 * repairs it and shows a usable example. Each refusal carries its stable
 * dictionary key; the English sentence stays as the fallback for clients that
 * cannot render the key.
 */
public final class PlansExitCriteriaRefusals {

    /** Screen that hosts the exit criteria step of one test plan. */
    public static final String PLAN_EDIT_ENTRY = "\"Test Plan\" editor, step \"Entry and exit criteria\"";

    /** Example pass rate reused by every sentence so the shape stays consistent. */
    public static final String EXAMPLE_RATE = "0.95";

    private PlansExitCriteriaRefusals() {
    }

    public static ServiceException passRateOutOfRange(double current) {
        String message = "The exit pass rate must be a decimal above 0 and at most 1 (current value "
                + current + ", where " + EXAMPLE_RATE + " means 95%) - change it in the "
                + PLAN_EDIT_ENTRY + ", for example " + EXAMPLE_RATE;
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("plans.exitCriteria.pass_rate_out_of_range", current);
    }

    public static ServiceException rubricNameRequired() {
        String message = "The AI evaluation gate needs a rubric family name (only a pass line bound to a"
                + " rubric counts toward exit) - pick a rubric family in the " + PLAN_EDIT_ENTRY
                + " and save";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("plans.exitCriteria.rubric_name_required");
    }

    public static ServiceException rubricDomainRequired() {
        String message = "The AI evaluation gate needs the business domain of the rubric family as well"
                + " (family name and domain together locate the rubric) - select the domain of the"
                + " rubric family you picked in the " + PLAN_EDIT_ENTRY;
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("plans.exitCriteria.rubric_domain_required");
    }

    public static ServiceException evalRateRequired() {
        String message = "The AI evaluation gate needs its pass rate (a decimal above 0 and at most 1,"
                + " where 0.8 means 80%) - fill it in the " + PLAN_EDIT_ENTRY
                + ", for example 0.8";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("plans.exitCriteria.eval_rate_required");
    }

    public static ServiceException evalRateOutOfRange(double current) {
        String message = "The pass rate of the AI evaluation gate must be a decimal above 0 and at most 1"
                + " (current value " + current + ", where 0.8 means 80%) - change it in the "
                + PLAN_EDIT_ENTRY + ", for example 0.8";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("plans.exitCriteria.eval_rate_out_of_range", current);
    }
}
