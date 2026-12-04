package com.sixbean.testpike.common.util;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * A non-numeric project id token must be refused with the dictionary key plus
 * the offending token.
 */
class IdListRefusalKeysTest {

    @Test
    void nonNumericTokenCarriesStableKeyAndToken() {
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> IdListUtils.parseLongs("12,abc"));

        assertEquals("common.id_list.not_numeric", refusal.getMessageKey());
        Object[] params = refusal.getParams();
        assertEquals(1, params.length);
        assertEquals("abc", params[0]);
    }
}
