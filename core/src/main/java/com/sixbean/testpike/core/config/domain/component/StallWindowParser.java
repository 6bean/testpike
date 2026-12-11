package com.sixbean.testpike.core.config.domain.component;

/**
 * Parses a stall-window configuration value into minutes, fail-closed.
 * <p>Shared by the stall sweepers (generation tasks, image parsing, chat
 * turns): a blank or unparseable value falls back to the caller's seeded
 * default so a mistyped key can never widen the blast to "reclaim every
 * in-flight row", while an explicit non-positive number passes through —
 * each sweeper decides its own keep-everything refusal branch, so "-1" or
 * "0" means "do not sweep", never "sweep everything".
 */
public final class StallWindowParser {

    private StallWindowParser() {
    }

    /**
     * @param raw      stored configuration text (may be null/blank/garbage)
     * @param fallback the seeded default for unreadable values
     * @return parsed minutes (non-positive values pass through untouched)
     */
    public static int parse(String raw, int fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
