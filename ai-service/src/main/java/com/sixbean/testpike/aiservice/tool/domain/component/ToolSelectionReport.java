package com.sixbean.testpike.aiservice.tool.domain.component;

import java.util.List;

/**
 * Aggregate result of one intent-selection golden run. Three rates are kept
 * apart on purpose: a regression that only shuffles tool names must not be
 * reported as an argument-quality drop, and a chatty model that calls tools on
 * small talk must not be hidden inside a healthy tool-selection rate.
 * <p>Rates with a zero denominator read as 1.0 (no such case in the pack means
 * nothing to violate), and an empty pack is never a pass -- a golden run with
 * no samples measures nothing.
 *
 * @param total             golden samples evaluated
 * @param toolExpected      samples that require calling a tool
 * @param toolMatched       tool-expected samples whose tool selection was right
 * @param argumentsMatched  tool-expected samples whose arguments also matched
 * @param silentExpected    samples that require silence
 * @param silentHonored     silence samples where nothing was called
 * @param misses            every non-correct verdict, in pack order
 */
public record ToolSelectionReport(
        int total,
        int toolExpected,
        int toolMatched,
        int argumentsMatched,
        int silentExpected,
        int silentHonored,
        List<ToolSelectionCaseVerdict> misses) {

    /** A run passes only when it has samples and every one of them is correct. */
    public boolean passed() {
        return total > 0 && misses.isEmpty();
    }

    /** Share of tool-expected samples whose tool selection was right. */
    public double toolAccuracy() {
        return toolExpected == 0 ? 1.0d : (double) toolMatched / toolExpected;
    }

    /** Share of tool-expected samples whose arguments also matched. */
    public double argumentAccuracy() {
        return toolExpected == 0 ? 1.0d : (double) argumentsMatched / toolExpected;
    }

    /** Share of silence samples that actually stayed silent. */
    public double silenceHonesty() {
        return silentExpected == 0 ? 1.0d : (double) silentHonored / silentExpected;
    }
}
