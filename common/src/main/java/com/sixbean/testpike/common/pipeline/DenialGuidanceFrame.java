package com.sixbean.testpike.common.pipeline;

import com.sixbean.testpike.common.util.LocaleBundleText;

/**
 * L0 kernel piece that renders the one honest "feature switched off" refusal
 * frame for the reasoning pipeline (behaviour-kernel invariant 4).
 * <p>Every reasoning domain used to hand-write its own switch-off sentence,
 * which drifted: some named the settings page, some only the key, some
 * neither. The kernel owns this text now — one frame, two mandatory elements
 * (literal settings navigation path + literal config key names) plus the
 * consequence the caller must state (zero model calls, since the refusal is
 * raised before any request goes out). The wording lives in the shared bundle
 * {@link #BUNDLE}; domains pass a feature key resolved here (or a feature
 * name, for callers still on the literal form) and the config keys, and must
 * not compose their own denial sentences (gate:
 * tools/denial_guidance_gate.py).
 * <p>Pure string assembly — no I/O, no config reads; the caller already holds
 * the switch values when it decides to refuse.
 */
public final class DenialGuidanceFrame {

    /** Shared bundle holding the frame template and the feature display names. */
    public static final String BUNDLE = "locales.denial-guidance";

    private static final String TEMPLATE_KEY = "frame.template";
    private static final String SETTINGS_PATH_KEY = "frame.settingsPath";
    private static final String KEY_JOINER_KEY = "frame.keyJoiner";
    private static final String ZERO_CALLS_KEY = "frame.consequence.zeroModelCalls";
    private static final String FEATURE_PREFIX = "feature.";

    private DenialGuidanceFrame() {
    }

    /**
     * Renders the switched-off refusal: names the feature, points at the
     * settings path, lists every config key involved (dual-gate features must
     * name both the master switch and the per-feature switch, or the guidance
     * is only half honest), and states the zero-model-call consequence.
     *
     * @param featureName display name of the capability being refused
     * @param configKeys  literal config key(s) that gate the capability
     * @return the unified denial frame text for ServiceException
     */
    public static String switchClosed(String featureName, String... configKeys) {
        return switchClosedAfterAttempt(featureName,
                LocaleBundleText.text(BUNDLE, ZERO_CALLS_KEY), configKeys);
    }

    /**
     * Same frame, taking a feature key from the shared bundle instead of a
     * literal display name, so call sites stay free of user-visible wording.
     *
     * @param featureKey key under {@code feature.} in the shared bundle
     * @param configKeys literal config key(s) that gate the capability
     * @return the unified denial frame text for ServiceException
     */
    public static String switchClosedFeature(String featureKey, String... configKeys) {
        return switchClosed(featureName(featureKey), configKeys);
    }

    /**
     * Same frame when the feature display name carries a value of its own
     * (a gated point or slot the reader asked for by name).
     *
     * @param featureKey    key under {@code feature.} in the shared bundle
     * @param featureArgs   positional values the feature name interpolates
     * @param configKeys    literal config key(s) that gate the capability
     * @return the unified denial frame text for ServiceException
     */
    public static String switchClosedFeatureArgs(String featureKey, Object[] featureArgs,
                                                 String... configKeys) {
        return switchClosed(LocaleBundleText.text(BUNDLE, FEATURE_PREFIX + featureKey, featureArgs),
                configKeys);
    }

    /**
     * Frame variant for refusals that must state their own consequence (what
     * did not happen), with values for the feature name and the consequence.
     * The sentence frame, settings path and key names stay here.
     *
     * @param featureKey        key under {@code feature.} in the shared bundle
     * @param featureArgs       positional values the feature name interpolates
     * @param consequenceKey    key under {@code consequence.} in the bundle
     * @param consequenceArgs   positional values the consequence interpolates
     * @param configKeys        literal config key(s) that gate the capability
     * @return the unified denial frame text for ServiceException
     */
    public static String switchClosedFeatureDetail(String featureKey, Object[] featureArgs,
                                                   String consequenceKey, Object[] consequenceArgs,
                                                   String... configKeys) {
        return switchClosedAfterAttempt(
                LocaleBundleText.text(BUNDLE, FEATURE_PREFIX + featureKey, featureArgs),
                LocaleBundleText.text(BUNDLE, consequenceKey, consequenceArgs),
                configKeys);
    }

    /** Resolves a feature display name from the shared bundle. */
    static String featureName(String featureKey) {
        return LocaleBundleText.text(BUNDLE, FEATURE_PREFIX + featureKey);
    }

    /**
     * Renders the switched-off refusal raised AFTER an attempt already went
     * out (e.g. a provider rejected an oversized packet and the retry ring
     * is switched off). Stating "zero model calls" there would be dishonest,
     * so the caller supplies the truthful consequence while the frame still
     * owns the shared sentence: literal settings path + literal key names.
     */
    public static String switchClosedAfterAttempt(String featureName, String consequence,
                                                  String... configKeys) {
        return LocaleBundleText.text(BUNDLE, TEMPLATE_KEY,
                featureName,
                LocaleBundleText.text(BUNDLE, SETTINGS_PATH_KEY),
                String.join(LocaleBundleText.text(BUNDLE, KEY_JOINER_KEY), configKeys),
                consequence);
    }
}
