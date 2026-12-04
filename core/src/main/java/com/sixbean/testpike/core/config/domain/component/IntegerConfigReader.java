package com.sixbean.testpike.core.config.domain.component;

import org.slf4j.Logger;

/**
 * Reads integer configuration values from the cached configuration table and
 * falls back to a conservative default when the stored value is missing,
 * blank, non-numeric or negative.
 */
public final class IntegerConfigReader {

    private IntegerConfigReader() {
    }

    public static int read(ConfigCacheHolder configCacheHolder, Logger log, String key, int fallback) {
        String raw = configCacheHolder.get(key);
        if (raw != null && !raw.isBlank()) {
            try {
                int parsed = Integer.parseInt(raw.trim());
                if (parsed >= 0) {
                    return parsed;
                }
            } catch (NumberFormatException e) {
                log.warn("configuration key {} holds a non-numeric value, falling back to {}", key, fallback);
            }
        }
        return fallback;
    }
}
