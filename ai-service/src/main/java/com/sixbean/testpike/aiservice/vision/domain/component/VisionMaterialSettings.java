package com.sixbean.testpike.aiservice.vision.domain.component;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;

/**
 * Policy source of the vision material archive. The three bounds are hot
 * settings, read at the moment a face archives a payload so a change applies
 * to the next picture without a restart. A missing, malformed or non-positive
 * value falls back to the factory bound and names the key, so a mistyped
 * setting can never lift a bound silently.
 */
@Component
public final class VisionMaterialSettings {

    private static final Logger log = LoggerFactory.getLogger(VisionMaterialSettings.class);

    private final CoreGateway coreGateway;

    public VisionMaterialSettings(CoreGateway coreGateway) {
        this.coreGateway = coreGateway;
    }

    /** Current archive policy; every unreadable bound takes its factory default. */
    public VisionMaterialArchive.Policy policy() {
        if (coreGateway == null) {
            return new VisionMaterialArchive.Policy(null, null, null).normalized();
        }
        return new VisionMaterialArchive.Policy(
                positive(VisionMaterialArchive.KEY_MAX_BYTES),
                positive(VisionMaterialArchive.KEY_RETENTION_DAYS),
                positive(VisionMaterialArchive.KEY_MAX_PER_TARGET)).normalized();
    }

    private Integer positive(String key) {
        String raw = coreGateway.getSysConfig(key);
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            int value = Integer.parseInt(raw.strip());
            if (value <= 0) {
                log.warn("config key {} value {} is not positive, the factory bound applies",
                        key, value);
                return null;
            }
            return value;
        } catch (NumberFormatException malformed) {
            log.warn("config key {} value {} is not a number, the factory bound applies",
                    key, raw);
            return null;
        }
    }
}
