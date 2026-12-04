package com.sixbean.testpike.core.apitest.domain.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contract for the message keys carried by the agent-trajectory assertion rows.
 * Every trajectory rejection raised by {@link ApiAssertionFormContract} must
 * attach a stable {@code trajAssert.*} key plus the positional params the UI
 * locale sentences interpolate, while the legacy English fallback message
 * stays byte-identical (zero breaking of the two-field error contract).
 * Non-trajectory families keep a null key (their wording is already the
 * rendered text and is owned by the earlier localization batches).
 */
class AssertionFormMessageKeyContractTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static JsonNode row(String json) {
        try {
            return MAPPER.readTree(json);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void missingToolNameCarriesToolMissingKeyWithoutParams() {
        AssertionFormViolation detail = ApiAssertionFormContract.rowViolationDetail(
                row("{\"type\":\"tool_called\"}"), "http");
        assertNotNull(detail);
        assertEquals("trajAssert.toolMissing", detail.messageKey());
        assertTrue(detail.params() == null || detail.params().length == 0);
    }

    @Test
    void unsupportedOrderModeCarriesKeyAndOffendingValue() {
        AssertionFormViolation detail = ApiAssertionFormContract.rowViolationDetail(
                row("{\"type\":\"call_order\",\"mode\":\"loose\",\"expect\":[\"a\"]}"), "http");
        assertNotNull(detail);
        assertEquals("trajAssert.orderBadMode", detail.messageKey());
        assertArrayEquals(new Object[]{"loose"}, detail.params());
    }

    @Test
    void emptyOrderArrayCarriesKeyWithoutParams() {
        AssertionFormViolation detail = ApiAssertionFormContract.rowViolationDetail(
                row("{\"type\":\"call_order\",\"expect\":[]}"), "http");
        assertNotNull(detail);
        assertEquals("trajAssert.orderEmptyArray", detail.messageKey());
    }

    @Test
    void nonNumericBoundCarriesKeyAndValue() {
        AssertionFormViolation detail = ApiAssertionFormContract.rowViolationDetail(
                row("{\"type\":\"call_count_max\",\"expect\":\"abc\"}"), "http");
        assertNotNull(detail);
        assertEquals("trajAssert.boundNotWhole", detail.messageKey());
        assertArrayEquals(new Object[]{"abc"}, detail.params());
    }

    @Test
    void negativeBoundCarriesKeyAndValue() {
        AssertionFormViolation detail = ApiAssertionFormContract.rowViolationDetail(
                row("{\"type\":\"call_count_max\",\"expect\":-1}"), "http");
        assertNotNull(detail);
        assertEquals("trajAssert.boundNegative", detail.messageKey());
        assertArrayEquals(new Object[]{"-1"}, detail.params());
    }

    @Test
    void legacyFamiliesCarryNoMessageKey() {
        AssertionFormViolation detail = ApiAssertionFormContract.rowViolationDetail(
                row("{\"type\":\"status\",\"expect\":99}"), "http");
        assertNotNull(detail);
        assertNull(detail.messageKey());
        assertEquals(ApiAssertionFormContract.rowViolation(
                row("{\"type\":\"status\",\"expect\":99}"), "http"), detail.message());
    }

    @Test
    void trajectoryFallbackMessageStaysByteIdenticalToLegacyEntry() {
        JsonNode bad = row("{\"type\":\"call_count_max\",\"expect\":\"abc\"}");
        AssertionFormViolation detail = ApiAssertionFormContract.rowViolationDetail(bad, "http");
        assertNotNull(detail);
        // The plain-string entry must keep returning the exact same wording.
        assertEquals(detail.message(), ApiAssertionFormContract.rowViolation(bad, "http"));
        assertTrue(detail.message().contains("call_count_max"));
    }

    @Test
    void legalTrajectoryRowsReturnNullDetail() {
        assertNull(ApiAssertionFormContract.rowViolationDetail(
                row("{\"type\":\"tool_called\",\"expect\":\"query_orders\"}"), "http"));
        assertNull(ApiAssertionFormContract.rowViolationDetail(
                row("{\"type\":\"terminal_closed\"}"), "http"));
        assertNull(ApiAssertionFormContract.rowViolationDetail(
                row("{\"type\":\"call_order\",\"expect\":[\"search\",\"quote\"]}"), "http"));
        assertNull(ApiAssertionFormContract.rowViolationDetail(
                row("{\"type\":\"call_count_max\",\"expect\":5}"), "http"));
    }
}
