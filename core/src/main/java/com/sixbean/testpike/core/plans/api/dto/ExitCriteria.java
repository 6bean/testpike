package com.sixbean.testpike.core.plans.api.dto;

import com.sixbean.testpike.core.plans.domain.component.PlansExitCriteriaRefusals;


public record ExitCriteria(Double minPassRate, boolean noOpenDefects,
                           String evalRubricName, String evalRubricDomain,
                           Double evalMinPassRate) {

    public static ExitCriteria of(Double minPassRate, Boolean noOpenDefects) {
        double rate = minPassRate == null ? 0.95 : minPassRate;
        if (rate <= 0 || rate > 1) {
            throw PlansExitCriteriaRefusals.passRateOutOfRange(rate);
        }
        return new ExitCriteria(rate, noOpenDefects == null || noOpenDefects, null, null, null);
    }

    
    public static ExitCriteria withEvalGate(Double minPassRate, Boolean noOpenDefects,
                                            String evalRubricName, String evalRubricDomain,
                                            Double evalMinPassRate) {
        ExitCriteria base = of(minPassRate, noOpenDefects);
        if (evalRubricName == null || evalRubricName.isBlank()) {
            throw PlansExitCriteriaRefusals.rubricNameRequired();
        }
        if (evalRubricDomain == null || evalRubricDomain.isBlank()) {
            throw PlansExitCriteriaRefusals.rubricDomainRequired();
        }
        if (evalMinPassRate == null) {
            throw PlansExitCriteriaRefusals.evalRateRequired();
        }
        if (evalMinPassRate <= 0 || evalMinPassRate > 1) {
            throw PlansExitCriteriaRefusals.evalRateOutOfRange(evalMinPassRate);
        }
        return new ExitCriteria(base.minPassRate(), base.noOpenDefects(),
                evalRubricName.trim(), evalRubricDomain.trim(), evalMinPassRate);
    }

    
    public boolean evalGateEnabled() {
        return evalRubricName != null && !evalRubricName.isBlank()
                && evalRubricDomain != null && !evalRubricDomain.isBlank()
                && evalMinPassRate != null;
    }
}
