package com.sixbean.testpike.core.mock.api.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Path normalization contract of the stub save input.
 *
 * The space route root already exists, so the leading slash is derived — an
 * operator typing "test111" gets rule "/test111" instead of a refusal that asks
 * them to retype a value the system can fix. Regex patterns keep their own
 * anchors, and blank stays blank so the validator can name the missing field.
 */
class MockStubInputPathNormalizationTest {

    private static MockStubInput input(String pathPattern, String matchType) {
        return new MockStubInput("rule", null, "GET", matchType, pathPattern, null, null,
                null, null, null, "manual", null, Boolean.TRUE);
    }

    @Test
    @DisplayName("bare segment gains the space route root")
    void bareSegmentGainsLeadingSlash() {
        assertEquals("/test111", input("test111", "exact").pathPattern());
        assertEquals("/orders/{id}", input("orders/{id}", "template").pathPattern());
    }

    @Test
    @DisplayName("an already rooted path is untouched, surrounding blanks trimmed")
    void rootedPathStaysAsIs() {
        assertEquals("/orders/list", input("/orders/list", "exact").pathPattern());
        assertEquals("/orders/list", input("  /orders/list  ", "exact").pathPattern());
    }

    @Test
    @DisplayName("regex owns its anchors and is never rewritten")
    void regexPatternKeepsItsOwnShape() {
        assertEquals("^/orders/\\d+$", input("^/orders/\\d+$", "regex").pathPattern());
        assertEquals("orders/.*", input("orders/.*", "regex").pathPattern());
    }

    @Test
    @DisplayName("blank and null stay absent so the save gate can name the field")
    void blankStaysBlank() {
        assertEquals("", input("   ", "exact").pathPattern());
        assertNull(input(null, "exact").pathPattern());
    }
}
