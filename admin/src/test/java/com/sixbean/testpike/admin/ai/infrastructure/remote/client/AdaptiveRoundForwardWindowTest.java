package com.sixbean.testpike.admin.ai.infrastructure.remote.client;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;

import java.lang.annotation.Annotation;
import java.lang.reflect.Constructor;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Nested-budget contract for the admin → core adaptive multi-round leg: the
 * outer bridge must carry its own timeout key (one expiring leg must not
 * surface as a paired permanent failure), stay strictly above the inner
 * core → ai-service leg, and stay above the R56 per-hop floor of 800s.
 *
 * Inner leg source of truth (core module, not on this test classpath):
 * RestAiServiceAdaptiveRoundClient reads
 * "ai.adaptive.round-read-timeout-seconds" with default 880.
 */
class AdaptiveRoundForwardWindowTest {

    private static final String INNER_KEY = "ai.adaptive.round-read-timeout-seconds";
    private static final String OUTER_KEY = "ai.adaptive.round-forward-read-timeout-seconds";
    private static final int INNER_DEFAULT_SECONDS = 880;

    @Test
    void outerLegReadsItsOwnKeyNotTheInnerReadKey() {
        Value value = timeoutValueAnnotation();
        assertThat(value.value())
                .as("admin bridge leg must not share the inner core->ai-service key")
                .startsWith("${" + OUTER_KEY + ":")
                .doesNotContain("${" + INNER_KEY + ":");
    }

    @Test
    void outerDefaultIsStrictlyAboveInnerLegAndMeetsThePerHopFloor() {
        int outer = defaultValueSeconds();
        assertThat(outer)
                .as("outer leg must outlive the inner leg (880s) with margin, "
                        + "otherwise both legs throw HttpTimeoutException in pairs")
                .isGreaterThan(INNER_DEFAULT_SECONDS);
        assertThat(outer)
                .as("R56: every model-request chain hop default >= 800s")
                .isGreaterThanOrEqualTo(800);
    }

    private static Value timeoutValueAnnotation() {
        Constructor<?>[] constructors = RestCoreAiAdaptiveRoundClient.class.getDeclaredConstructors();
        assertThat(constructors)
                .as("single constructor expected")
                .hasSize(1);
        for (Annotation annotation : constructors[0].getParameterAnnotations()[1]) {
            if (annotation instanceof Value value) {
                return value;
            }
        }
        throw new AssertionError("no @Value on the timeout constructor parameter");
    }

    private static int defaultValueSeconds() {
        String expression = timeoutValueAnnotation().value();
        int colon = expression.lastIndexOf(':');
        return Integer.parseInt(expression.substring(colon + 1, expression.length() - 1));
    }
}
