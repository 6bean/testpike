package com.sixbean.testpike.common.util;

/**
 * Numeric request-field parsing shared by internal protocol endpoints.
 *
 * <p>Absent, numeric and malformed values are three distinct outcomes, so the
 * parse result alone cannot carry them: callers check {@link #parse} for null
 * to tell "not numeric" from "absent" (they check presence themselves). Keeping
 * one parser avoids every endpoint drifting into its own trimming rules.</p>
 */
public final class NumericFields {

    private NumericFields() {
    }

    /** Returns null when the value is absent or is not a long; callers distinguish the two. */
    public static Long parse(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.longValue();
        }
        try {
            return Long.parseLong(String.valueOf(value).trim());
        } catch (NumberFormatException notNumeric) {
            return null;
        }
    }
}
