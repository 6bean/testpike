package com.sixbean.testpike.common.mock;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Contract for the slot-aware mock public base URL default: an uncustomized
 * factory literal follows the install traffic port, a customized value
 * passes through, a blank stays blank, and a broken env value never turns
 * into a dead or invented address.
 */
class MockServingAddressDefaultsTest {

    @Test
    void factoryLiteralFollowsSlotTrafficPort() {
        assertEquals("http://localhost:18386",
                MockServingAddressDefaults.publicBaseUrl(
                        "http://localhost:18086", "18386"),
                "an uncustomized seeded value must resolve to this install's plane");
    }

    @Test
    void customizedValuePassesThroughUntouched() {
        assertEquals("https://mock.example.com/base",
                MockServingAddressDefaults.publicBaseUrl(
                        "https://mock.example.com/base", "18386"),
                "an operator-set reverse-proxy address wins over the env port");
    }

    @Test
    void blankValueStaysBlankNoInventedHost() {
        assertEquals("", MockServingAddressDefaults.publicBaseUrl("", "18386"),
                "the bridge forwards the honest blank — no fabricated host");
        assertEquals("", MockServingAddressDefaults.publicBaseUrl(null, "18386"),
                "null input is normalized to the same honest blank");
    }

    @Test
    void missingOrBrokenEnvKeepsFactoryShippedLiteral() {
        assertEquals("http://localhost:18086",
                MockServingAddressDefaults.publicBaseUrl("http://localhost:18086", null),
                "no install env port = shipped shape (default slot unchanged)");
        assertEquals("http://localhost:18086",
                MockServingAddressDefaults.publicBaseUrl("http://localhost:18086", "abc"),
                "a non-numeric env value must not produce a bogus URL");
        assertEquals("http://localhost:18086",
                MockServingAddressDefaults.publicBaseUrl("http://localhost:18086", "70000"),
                "a port beyond the valid range falls back to the shipped shape");
    }

    @Test
    void envValueSurroundingSpacesAreTolerated() {
        assertEquals("http://localhost:18386",
                MockServingAddressDefaults.publicBaseUrl(
                        "http://localhost:18086", " 18386 "),
                "env values arrive verbatim — trimming belongs here, once");
    }
}
