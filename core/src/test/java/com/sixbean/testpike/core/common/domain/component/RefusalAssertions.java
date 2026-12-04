package com.sixbean.testpike.core.common.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Shared assertions for the key-anchor contract of refusal wording: the refusal
 * carries the expected dictionary key, the positional values arrive in order,
 * and the English fallback sentence still names each of them.
 */
public final class RefusalAssertions {

    private RefusalAssertions() {
    }

    public static void assertKey(ServiceException refusal, String expectedKey, Object... params) {
        assertEquals(expectedKey, refusal.getMessageKey());
        Object[] actual = refusal.getParams() == null ? new Object[0] : refusal.getParams();
        assertEquals(params.length, actual.length);
        for (int i = 0; i < params.length; i++) {
            assertEquals(String.valueOf(params[i]), String.valueOf(actual[i]));
            assertTrue(refusal.getMessage().contains(String.valueOf(params[i])),
                    "fallback sentence must name the offending value: " + params[i]);
        }
    }
}
