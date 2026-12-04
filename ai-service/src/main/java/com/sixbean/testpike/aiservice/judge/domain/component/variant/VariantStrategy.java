package com.sixbean.testpike.aiservice.judge.domain.component.variant;

import java.util.Map;

/**
 * One registered variant-expansion strategy row loaded from the catalog
 * resource. Value object: strategies are immutable once parsed so a
 * concurrent question-generation job can never observe a half-updated row.
 */
public record VariantStrategy(String code, String kind, String processor,
                              String description, String enabledKey,
                              Map<String, Object> params) {

    public static final String KIND_DETERMINISTIC = "deterministic";
    public static final String KIND_LLM = "llm";

    public boolean deterministic() {
        return KIND_DETERMINISTIC.equals(kind);
    }
}
