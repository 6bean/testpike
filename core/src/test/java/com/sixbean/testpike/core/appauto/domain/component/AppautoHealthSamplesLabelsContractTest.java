package com.sixbean.testpike.core.appauto.domain.component;

import com.sixbean.testpike.common.util.LocaleBundleText;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Pins the failure-distribution labels of the engine health panel. The labels
 * moved from code literals into the {@code locales.appauto-health} bundle, so
 * this test asserts that every bucket still renders exactly the wording the
 * panel has always shown and that unknown samples keep landing in one bucket.
 */
class AppautoHealthSamplesLabelsContractTest {

    private static final int STATUS_FAILED = 4;

    @Test
    void bucketsRenderTheWordingThePanelAlwaysShowed() {
        AppautoHealthSamples samples = new AppautoHealthSamples();
        samples.accept(STATUS_FAILED, 1, 1);
        samples.accept(STATUS_FAILED, 2, 2);
        samples.accept(STATUS_FAILED, 3, 3);
        samples.accept(STATUS_FAILED, null, null);

        assertEquals(1, samples.aiDist().get("产品缺陷"), samples.aiDist().toString()); // no-cjk-keep: legacy panel label asserted verbatim
        assertEquals(1, samples.aiDist().get("AI定位错误"), samples.aiDist().toString()); // no-cjk-keep: legacy panel label asserted verbatim
        assertEquals(1, samples.aiDist().get("环境问题"), samples.aiDist().toString()); // no-cjk-keep: legacy panel label asserted verbatim
        assertEquals(1, samples.aiDist().get("未归类"), samples.aiDist().toString()); // no-cjk-keep: legacy panel label asserted verbatim
        assertEquals(4, samples.aiDist().values().stream().mapToInt(Integer::intValue).sum());
    }

    @Test
    void unknownAiClassMergesIntoTheUnclassifiedBucket() {
        AppautoHealthSamples samples = new AppautoHealthSamples();
        samples.accept(STATUS_FAILED, 1, null);
        samples.accept(STATUS_FAILED, 1, 9);

        assertEquals(1, samples.aiDist().size(), samples.aiDist().toString());
        assertEquals(2, samples.aiDist().get(LocaleBundleText.text("locales.appauto-health", "label.unclassified")));
    }

    @Test
    void everyLabelKeyResolvesToNonBlankText() {
        for (String key : new String[] {"label.unclassified", "label.productDefect",
                "label.aiLocateError", "label.envIssue"}) {
            String label = LocaleBundleText.text("locales.appauto-health", key);
            assertFalse(label.isBlank(), key);
        }
    }
}
