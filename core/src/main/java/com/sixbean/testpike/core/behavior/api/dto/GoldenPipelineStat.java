package com.sixbean.testpike.core.behavior.api.dto;

import java.math.BigDecimal;

/**
 * Deterministic quality measurement of one pipeline replay against a pinned
 * golden annotation set . All three rates are percentages with
 * two decimal places, computed by the analyzer — never passed in by callers.
 *
 * @param expectedTotal distinct annotated items the golden set pins
 * @param matchedCount annotated items the pipeline output covers
 * @param missedCount annotated items the pipeline output failed to cover
 * @param recallPercent matchedCount over expectedTotal
 * @param precisionPercent share of the pipeline output covered by annotations
 * @param hallucinationPercent share of the pipeline output without an evidence anchor
 */
public record GoldenPipelineStat(
        int expectedTotal,
        int matchedCount,
        int missedCount,
        BigDecimal recallPercent,
        BigDecimal precisionPercent,
        BigDecimal hallucinationPercent) {

    /** Missed share of the golden set in percentage points (the pipeline-axis drift). */
    public BigDecimal missedPercent() {
        return recallPercent == null || expectedTotal <= 0
                ? BigDecimal.valueOf(100).setScale(2)
                : BigDecimal.valueOf(100).subtract(recallPercent).setScale(2, java.math.RoundingMode.HALF_UP);
    }
}
