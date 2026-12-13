package com.sixbean.testpike.common.pipeline;

import com.sixbean.testpike.common.util.LocaleBundleText;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.ResourceBundle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contract for the kernel's single denial-guidance frame source (invariant 4
 * of the behaviour-kernel hardening rulings): every "feature is switched
 * off" refusal produced by the reasoning pipeline must carry both elements —
 * the literal settings path and the literal config key name(s) — so a user
 * told "no" also learns exactly where to turn the capability back on.
 * <p>The wording itself lives in the shared bundle; the assertions resolve
 * the bundle values instead of restating one translation, so the frame can
 * follow the user's language without pinning the sentence here.
 */
class DenialGuidanceFrameTest {

    private static String bundleText(String key) {
        return LocaleBundleText.text(DenialGuidanceFrame.BUNDLE, key);
    }

    @Test
    void singleKeyFrameCarriesPathAndKeyNameLiterals() {
        String frame = DenialGuidanceFrame.switchClosed("feature probe", "ai.matrix-sample.enabled");
        assertTrue(frame.contains(bundleText("frame.settingsPath")),
                "frame must name the settings navigation path: " + frame);
        assertTrue(frame.contains("ai.matrix-sample.enabled"),
                "frame must name the config key literally: " + frame);
    }

    @Test
    void featureKeyFrameInterpolatesTheGatedPointName() {
        String frame = DenialGuidanceFrame.switchClosedFeatureArgs("perf.applicationPoint",
                new Object[]{"scenario-draft"}, "ai.perf.scenario-draft");
        assertTrue(frame.contains("scenario-draft"),
                "feature name must carry the point the caller asked for: " + frame);
        assertTrue(frame.contains("ai.perf.scenario-draft"), frame);
        assertTrue(frame.contains(bundleText("frame.settingsPath")), frame);
    }

    @Test
    void multiKeyFrameListsEveryKeySoDualGatesAreHonest() {
        String frame = DenialGuidanceFrame.switchClosed("feature probe",
                "ai.vision.enabled", "ai.vision.locate.enabled");
        assertTrue(frame.contains("ai.vision.enabled"), frame);
        assertTrue(frame.contains("ai.vision.locate.enabled"),
                "a dual-gate refusal must point at both keys: " + frame);
    }

    @Test
    void frameStatesTheZeroCallConsequenceForTheReader() {
        String frame = DenialGuidanceFrame.switchClosed("feature probe", "ai.record-to-flow.enabled");
        assertTrue(frame.contains(bundleText("frame.consequence.zeroModelCalls")),
                "refusal must state what did not happen: " + frame);
    }

    @Test
    void afterAttemptFrameNamesPathKeysAndTheHonestConsequence() {
        String consequence = "the rest of this answer is unaffected";
        String frame = DenialGuidanceFrame.switchClosedAfterAttempt(
                "feature probe", consequence, "ai.doc.merge-similarity-threshold");
        assertTrue(frame.contains(bundleText("frame.settingsPath")), frame);
        assertTrue(frame.contains("ai.doc.merge-similarity-threshold"), frame);
        assertTrue(frame.contains(consequence),
                "the caller-provided consequence must survive: " + frame);
        assertFalse(frame.contains(bundleText("frame.consequence.zeroModelCalls")),
                "an after-attempt refusal must not claim zero calls: " + frame);
    }

    @Test
    void featureKeyResolvesTheBundledDisplayName() {
        String expected = DenialGuidanceFrame.switchClosed(
                bundleText("feature.appauto.visualLocate"), "ai.vision.locate.enabled");
        String actual = DenialGuidanceFrame.switchClosedFeature(
                "appauto.visualLocate", "ai.vision.locate.enabled");
        assertEquals(expected, actual, "keying the feature name must not change the sentence");
        assertTrue(actual.startsWith(bundleText("feature.appauto.visualLocate")),
                "frame must open with the feature display name: " + actual);
    }

    @Test
    void everyBundledFeatureNameRendersInsideTheFrame() {
        ResourceBundle bundle = ResourceBundle.getBundle(DenialGuidanceFrame.BUNDLE);
        List<String> keys = new ArrayList<>(bundle.keySet());
        keys.sort(String::compareTo);
        long featureKeys = 0;
        for (String key : keys) {
            if (!key.startsWith("feature.")) {
                continue;
            }
            featureKeys++;
            String name = bundle.getString(key);
            assertFalse(name.isBlank(), "bundled feature name must not be blank: " + key);
            String frame = DenialGuidanceFrame.switchClosedFeature(
                    key.substring("feature.".length()), "ai.some-key.enabled");
            assertTrue(frame.startsWith(name), "frame must open with " + key + ": " + frame);
            assertTrue(frame.contains("ai.some-key.enabled"), frame);
        }
        assertTrue(featureKeys > 0, "the shared bundle must carry the gated feature names");
    }
}
