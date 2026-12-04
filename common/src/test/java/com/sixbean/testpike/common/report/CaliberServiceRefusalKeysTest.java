package com.sixbean.testpike.common.report;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Caliber lookups and parameter checks refuse requests before running SQL;
 * each refusal carries the stable message key plus the values the
 * reader-language sentence interpolates.
 */
class CaliberServiceRefusalKeysTest {

    @Test
    void unknownCodeCarriesStableKey() {
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> CaliberService.require("not-exist-caliber"));

        assertEquals("report.caliber.notFound", refusal.getMessageKey());
        assertArrayEquals(new Object[]{"not-exist-caliber"}, refusal.getParams());
    }

    @Test
    void undeclaredParamCarriesStableKey() {
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> CaliberService.resolve("pass-rate", Map.of("projectId", 7L, "planId", 1L)));

        assertEquals("report.caliber.undeclaredParam", refusal.getMessageKey());
        Object[] params = refusal.getParams();
        assertEquals("pass-rate", params[0]);
        assertEquals("planId", params[1]);
        assertTrue(String.valueOf(params[2]).contains("projectId"), String.valueOf(params[2]));
    }

    @Test
    void missingParamCarriesStableKey() {
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> CaliberService.resolve("token-cost-month", Map.of()));

        assertEquals("report.caliber.missingParam", refusal.getMessageKey());
        Object[] params = refusal.getParams();
        assertEquals("token-cost-month", params[0]);
        assertEquals("month", params[1]);
        assertTrue(String.valueOf(params[2]).contains("month"), String.valueOf(params[2]));
    }
}
