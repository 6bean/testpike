package com.sixbean.testpike.common.util;

/**
 * Coercion of a raw value that may name a number into a numeric value.
 *
 * <p>Path and query parameters arrive as strings while programmatic calls pass
 * numbers; both shapes come through this one rule so no caller drifts into its
 * own parsing. Anything that is not a plain number resolves to null, and the
 * caller then refuses instead of guessing.
 */
public final class NumericText {

    private NumericText() {
    }

    /** Numeric value parsed from the raw argument, null when absent or not a number. */
    public static Long longOrNull(Object raw) {
        if (raw instanceof Number number) {
            return number.longValue();
        }
        if (raw instanceof String text && !text.isBlank()) {
            try {
                return Long.parseLong(text.trim());
            } catch (NumberFormatException notANumber) {
                return null;
            }
        }
        return null;
    }
}
