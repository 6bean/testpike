package com.sixbean.testpike.core.perf.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Key-anchor contract for the JMeter JMX renderer refusals: every sentence the
 * renderer can refuse with carries a stable dictionary key (so the interface
 * layer can render it in the user's language) plus the offending value as a
 * positional parameter, while the English sentence stays as the fallback and
 * still names that value.
 */
class PerfJmxRefusalsTest {

    private static void assertKey(ServiceException refusal, String expectedKey, String... params) {
        assertEquals(expectedKey, refusal.getMessageKey());
        Object[] actual = refusal.getParams() == null ? new Object[0] : refusal.getParams();
        assertEquals(params.length, actual.length);
        for (int i = 0; i < params.length; i++) {
            assertEquals(params[i], actual[i]);
            assertTrue(refusal.getMessage().contains(params[i]),
                    "fallback sentence must name the offending value: " + params[i]);
        }
    }

    @Test
    void durationMissingCarriesItsKey() {
        ServiceException refusal = PerfJmxRefusals.durationMissing();
        assertKey(refusal, "perf.jmx.duration_missing");
        assertTrue(refusal.getMessage().contains("durationSeconds"));
    }

    @Test
    void modelUnsupportedCarriesTheModelValue() {
        assertKey(PerfJmxRefusals.modelUnsupported("LADDER"), "perf.jmx.model_unsupported", "LADDER");
        assertKey(PerfJmxRefusals.modelUnsupported(null), "perf.jmx.model_unsupported", "(blank)");
    }

    @Test
    void stepsEmptyCarriesItsKey() {
        ServiceException refusal = PerfJmxRefusals.stepsEmpty();
        assertKey(refusal, "perf.jmx.steps_empty");
        assertTrue(refusal.getMessage().contains("steps"));
    }

    @Test
    void baseAddressMissingCarriesTheStepUrl() {
        assertKey(PerfJmxRefusals.baseAddressMissing("/v1/orders"),
                "perf.jmx.base_address_missing", "/v1/orders");
    }

    @Test
    void targetUnparsableCarriesTheCandidate() {
        assertKey(PerfJmxRefusals.targetUnparsable("not a url at all"),
                "perf.jmx.target_unparsable", "not a url at all");
    }

    @Test
    void targetIncompleteCarriesTheCandidate() {
        assertKey(PerfJmxRefusals.targetIncomplete("mailto:ops"),
                "perf.jmx.target_incomplete", "mailto:ops");
    }
}
