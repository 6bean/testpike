package com.sixbean.testpike.core.judge.domain.component;

import com.sixbean.testpike.core.config.domain.service.ConfigService;
import org.springframework.stereotype.Component;

/**
 * Loads the hot-updatable bands for {@link JudgePreReviewGate}.
 *
 * <p>Mirrors the calibration-config pattern in this domain: every band is a
 * tp_sys_config key with a code-side fallback and an explicit legal range, so
 * an out-of-range or dirty value degrades to the shipped default instead of
 * breaking the gate. The pass line is NOT a new key — it reuses
 * {@code judge.calibration.pass-threshold} so pre-review and calibration
 * always speak the same threshold (single source).</p>
 */
@Component
public class JudgePreReviewConfig {

    static final int DEFAULT_CONSENSUS_BAND = 10;
    static final int DEFAULT_BOUNDARY_MARGIN = 5;
    static final int DEFAULT_PASS = 60;
    static final int DEFAULT_INTAKE_ENABLED = 1;
    static final String DEFAULT_INTAKE_DOMAIN = "case";

    private final ConfigService configService;

    public JudgePreReviewConfig(ConfigService configService) {
        this.configService = configService;
    }

    public JudgePreReviewParams load() {
        return new JudgePreReviewParams(
                readInt("judge.calibration.pass-threshold", DEFAULT_PASS, 0, 100),
                readInt("judge.prereview.consensus-band", DEFAULT_CONSENSUS_BAND, 0, 100),
                readInt("judge.prereview.boundary-margin", DEFAULT_BOUNDARY_MARGIN, 0, 100));
    }

    /**
     * Intake switches: whether generated cases get pre-reviewed at create
     * time and which rubric domain the published version is read from.
     * A dirty flag value falls back to shipped-on; a blank domain falls back
     * to the shipped domain instead of querying a family that cannot exist.
     */
    public JudgeIntakeParams loadIntake() {
        int flag = readInt("judge.prereview.intake.enabled", DEFAULT_INTAKE_ENABLED, 0, 1);
        String domain = configService.getValue("judge.prereview.intake.rubric-domain", "");
        if (domain == null || domain.isBlank()) {
            domain = DEFAULT_INTAKE_DOMAIN;
        }
        return new JudgeIntakeParams(flag == 1, domain.trim());
    }

    private int readInt(String key, int fallback, int lo, int hi) {
        Integer v = JudgeConfigValues.parseInt(configService.getValue(key, ""), lo, hi);
        return v == null ? fallback : v;
    }
}
