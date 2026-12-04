package com.sixbean.testpike.core.cases.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * An unknown review action code must be refused with the dictionary key plus
 * the submitted value.
 */
class ReviewActionRefusalKeysTest {

    @Test
    void unknownActionCarriesStableKey() {
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> ReviewAction.from("bogus_action"));

        assertEquals("case.review.action_unsupported", refusal.getMessageKey());
        Object[] params = refusal.getParams();
        assertEquals(1, params.length);
        assertEquals("bogus_action", params[0]);
    }
}
