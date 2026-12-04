package com.sixbean.testpike.core.judge.api.dto;

import java.math.BigDecimal;
import java.util.List;


/**
 * One rubric version row plus the verdict template its runs are graded under
 * ({@code direct} or {@code decomposed-evidence}).
 */
public record RubricView(Long id, String name, String domain, Integer version,
                         List<RubricDimension> dimensions, List<JudgeRuleItem> rules,
                         String verdictTemplate,
                         Integer passScore, BigDecimal wRule, BigDecimal wLlm,
                         Integer status, Long createdBy, String createdAt) {
}
