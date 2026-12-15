package com.sixbean.testpike.admin.cluster.infrastructure.remote.client;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;

import java.lang.annotation.Annotation;
import java.lang.reflect.Constructor;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Budget contract for the admin to core upgrade-plan impact forward (defect
 * class): the impact endpoint runs a full preview scan (required preview,
 * platform pinned targets, artifact precheck, count query) that legitimately
 * outlives the shared 30s default read window under load, surfacing as
 * "downstream unreachable (forward failed)" HttpTimeoutException while core is
 * healthy. The leg must carry its own named configuration key with a factory
 * default above the observed heavy-scan budget, never an inline magic number.
 */
class UpgradeImpactForwardWindowTest {

    private static final String TIMEOUT_KEY = "core.upgrade-impact-read-timeout-seconds";
    private static final int SHARED_DEFAULT_WINDOW_SECONDS = 30;
    private static final int MIN_HEAVY_SCAN_WINDOW_SECONDS = 120;

    @Test
    void timeoutIsInjectedThroughItsOwnNamedKey() {
        Value value = timeoutValueAnnotation();
        assertThat(value.value())
                .as("impact leg must read a named key so operators can widen the window without a rebuild")
                .startsWith("${" + TIMEOUT_KEY + ":");
    }

    @Test
    void factoryDefaultCoversHeavyScanAndBeatsSharedDefaultWindow() {
        int seconds = defaultValueSeconds();
        assertThat(seconds)
                .as("default must cover the worst legit full-scan duration, not just the 30s shared window")
                .isGreaterThanOrEqualTo(MIN_HEAVY_SCAN_WINDOW_SECONDS)
                .isGreaterThan(SHARED_DEFAULT_WINDOW_SECONDS);
    }

    private static Value timeoutValueAnnotation() {
        Constructor<?>[] constructors = RestCoreUpgradePlanClient.class.getDeclaredConstructors();
        assertThat(constructors)
                .as("single constructor expected")
                .hasSize(1);
        for (Annotation[] parameter : constructors[0].getParameterAnnotations()) {
            for (Annotation annotation : parameter) {
                if (annotation instanceof Value value && value.value().contains(TIMEOUT_KEY)) {
                    return value;
                }
            }
        }
        throw new AssertionError("no @Value parameter carrying " + TIMEOUT_KEY);
    }

    private static int defaultValueSeconds() {
        String expression = timeoutValueAnnotation().value();
        int colon = expression.lastIndexOf(':');
        return Integer.parseInt(expression.substring(colon + 1, expression.length() - 1));
    }
}
