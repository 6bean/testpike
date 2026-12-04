package com.sixbean.testpike.aiservice.vision.domain.component;

import java.util.Map;

/**
 * Reading back the stored input context of a vision run. The archive keeps
 * context as JSON-decoded values, so a number may come back as any numeric type
 * and a blank string means "not stored" — one place answers both shapes for
 * every face instead of each face growing its own copy.
 */
public final class VisionContextValues {

    private VisionContextValues() {
    }

    /** Numeric context value; null when absent, blank or not a number. */
    public static Long longOf(Object raw) {
        return com.sixbean.testpike.common.util.NumericText.longOrNull(raw);
    }

    /** Text context value; null when absent. */
    public static String textOf(Object raw) {
        return raw == null ? null : String.valueOf(raw);
    }

    /** Context map never null, so callers can bind it into a request without branches. */
    public static Map<String, Object> of(Map<String, Object> raw) {
        return raw == null ? Map.of() : raw;
    }
}
