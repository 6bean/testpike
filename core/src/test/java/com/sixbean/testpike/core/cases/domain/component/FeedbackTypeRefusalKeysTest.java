package com.sixbean.testpike.core.cases.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * An unknown feedback issue type must be refused with the dictionary key plus
 * the submitted value and the accepted label list.
 */
class FeedbackTypeRefusalKeysTest {

    @Test
    void unknownTypeCarriesStableKey() {
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> FeedbackType.from("bogus_type"));

        assertEquals("case.feedback.type_unsupported", refusal.getMessageKey());
        Object[] params = refusal.getParams();
        assertEquals(2, params.length);
        assertEquals("bogus_type", params[0]);
        assertEquals(FeedbackType.labelList(), params[1]);
    }
}
