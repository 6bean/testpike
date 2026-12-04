package com.sixbean.testpike.aiservice.gen.domain.component;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.function.Supplier;

/**
 * Single-source K8 integer hot-key read shared by the generation bridges
 * (R40: the prototype-digest bridge and the page-element ledger bridge need
 * the same range-guarded parse). A malformed or out-of-range value falls back
 * to the factory default and the offending key is named in a WARN, mirroring
 * the core write-side range.
 */
final class IntegerConfigReader {

    private static final Logger log = LoggerFactory.getLogger(IntegerConfigReader.class);

    private IntegerConfigReader() {
    }

    static int read(String key, int fallback, int low, int high, Supplier<String> rawLookup) {
        String raw = rawLookup.get();
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            int value = Integer.parseInt(raw.strip());
            if (value < low || value > high) {
                log.warn("config key {} value {} out of range ({}..{}), factory {} applies (hot reload)",
                        key, value, low, high, fallback);
                return fallback;
            }
            return value;
        } catch (NumberFormatException malformed) {
            log.warn("config key {} value invalid (current {}), factory {} applies",
                    key, raw, fallback);
            return fallback;
        }
    }
}
