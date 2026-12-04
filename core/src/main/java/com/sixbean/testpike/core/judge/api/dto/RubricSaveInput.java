package com.sixbean.testpike.core.judge.api.dto;

import java.math.BigDecimal;
import java.util.List;


/**
 * One rubric version to save. {@code verdictTemplate} selects how the judge
 * reads the dimensions: {@code direct} scores them as written, while
 * {@code decomposed-evidence} splits each assertion into atomic sub-questions
 * that must each quote a verbatim anchor. A null template keeps the direct
 * scoring default.
 */
public record RubricSaveInput(String name, String domain, List<RubricDimension> dimensions,
                              List<JudgeRuleItem> rules, String verdictTemplate, int passScore,
                              BigDecimal wRule, BigDecimal wLlm, Long createdBy) {

    /** Direct-template convenience constructor kept for existing callers. */
    public RubricSaveInput(String name, String domain, List<RubricDimension> dimensions,
                           List<JudgeRuleItem> rules, int passScore,
                           BigDecimal wRule, BigDecimal wLlm, Long createdBy) {
        this(name, domain, dimensions, rules, null, passScore, wRule, wLlm, createdBy);
    }
}
